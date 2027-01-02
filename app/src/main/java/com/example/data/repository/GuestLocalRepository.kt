package com.example.data.repository

import com.example.data.ai.AiRecommendationDraft
import com.example.data.ai.GeminiAiService
import com.example.data.ai.GenreNormalizationInput
import com.example.data.local.GuestBookmarkEntity
import com.example.data.local.GuestDao
import com.example.data.local.GuestManhwaEntity
import com.example.data.local.GuestProfileEntity
import com.example.data.local.GuestRecommendationEntity
import com.example.data.local.GuestSourceEntity
import com.example.data.local.OfflineDao
import com.example.data.model.AchievementCatalog
import com.example.data.model.AdapterType
import com.example.data.model.AiRecommendation
import com.example.data.model.BookmarkEntry
import com.example.data.model.BookmarkType
import com.example.data.model.BulkGetSummary
import com.example.data.model.DefaultSourcesCatalog
import com.example.data.model.DuplicateCandidate
import com.example.data.model.DuplicateGroup
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.MatchTier
import com.example.data.model.ReadingProgress
import com.example.data.model.ReadingShelfStatus
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.SmartSearchOutcome
import com.example.data.model.SourceStatusSummary
import com.example.data.model.TitleMatchHelper
import com.example.data.model.UserProfile
import com.example.data.model.cleanSynopsisText
import com.example.data.model.curatedBuiltInSources
import com.example.data.model.normalizeTitleKey
import com.example.data.network.DEFAULT_SEARCH_DISPLAY_LIMIT
import com.example.data.network.DEFAULT_SEARCH_MAX_CANDIDATES
import com.example.data.model.WaveFetchProgress
import com.example.data.network.DEFAULT_WAVE_CAPACITY
import com.example.data.network.MangaRouteParser
import com.example.data.network.MultiSourceFetcher
import com.example.data.preferences.ReaderPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class GuestLocalRepository(
    private val guestDao: GuestDao,
    private val offlineDao: OfflineDao,
    private val fetcher: MultiSourceFetcher,
    private val aiService: GeminiAiService,
    private val paginationStore: WavePaginationStore = InMemoryWavePaginationStore(),
    private val checkpointStore: PendingPageCheckpointStore? = null
) {
    private val guestValidSearchCache: MutableMap<String, Map<String, List<SmartSearchCandidate>>> =
        java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Map<String, List<SmartSearchCandidate>>>(24, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, List<SmartSearchCandidate>>>?): Boolean =
                    size > 20
            }
        )

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").trim('_').take(100)

    fun observeProfile(): Flow<UserProfile?> = guestDao.observeProfile().map { it?.toDomain() }
    fun observeSources(): Flow<List<ManhwaSource>> =
        guestDao.observeSources().map { list -> curatedBuiltInSources(list.map { it.toDomain() }) }
    fun observeLibrary(): Flow<List<ManhwaItem>> = guestDao.observeLibrary().map { list -> list.map { it.toDomain() } }
    fun observeProgress(): Flow<List<ReadingProgress>> = offlineDao.observeAllResumePositions().map { list -> list.map { it.toDomain() } }
    fun observeBookmarks(): Flow<List<BookmarkEntry>> = guestDao.observeBookmarks().map { list -> list.map { it.toDomain() } }
    fun observeRecommendations(): Flow<List<AiRecommendation>> = guestDao.observeRecommendations().map { list -> list.map { it.toDomain() } }

    suspend fun ensureInitialized(): Result<Unit> = try {
        val existingProfile = guestDao.getProfile()
        if (existingProfile == null) {
            guestDao.upsertProfile(GuestProfileEntity(displayName = "Pembaca LuciHub"))
        } else if (existingProfile.displayName.isBlank() ||
            existingProfile.displayName.equals("Tamu LuciHub", ignoreCase = true) ||
            existingProfile.displayName.equals("Tamu Halaman", ignoreCase = true)
        ) {
            guestDao.upsertProfile(existingProfile.copy(displayName = "Pembaca LuciHub"))
        }
        val existingCount = guestDao.countSources()
        if (existingCount == 0) {
            DefaultSourcesCatalog.ALL.forEach { seed ->
                guestDao.upsertSource(
                    GuestSourceEntity(
                        id = seed.id,
                        name = seed.name,
                        baseUrl = seed.baseUrl,
                        adapterType = seed.adapter.name,
                        enabled = seed.defaultEnabled,
                        lastSyncStatus = if (seed.adapter == AdapterType.MANGADEX) "Nonaktif (perlu VPN/WARP)" else "Siap digunakan"
                    )
                )
            }
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun ensureDefaultSourcesPresent(existing: List<ManhwaSource>) {
        val existingByName = existing.associateBy { it.name.lowercase() }
        val existingById = existing.associateBy { it.id }
        DefaultSourcesCatalog.ALL.forEach { seed ->
            val current = existingById[seed.id] ?: existingByName[seed.name.lowercase()]
            if (current == null) {
                guestDao.upsertSource(
                    GuestSourceEntity(
                        id = seed.id,
                        name = seed.name,
                        baseUrl = seed.baseUrl,
                        adapterType = seed.adapter.name,
                        enabled = seed.defaultEnabled,
                        lastSyncStatus = if (seed.adapter == AdapterType.MANGADEX) "Perlu VPN/WARP" else "Siap digunakan"
                    )
                )
            } else {
                val needsSync = current.adapter() != seed.adapter ||
                    current.baseUrl != seed.baseUrl ||
                    current.name != seed.name
                if (needsSync) {
                    guestDao.upsertSource(
                        GuestSourceEntity(
                            id = current.id,
                            name = seed.name,
                            baseUrl = seed.baseUrl,
                            adapterType = seed.adapter.name,
                            enabled = current.enabled,
                            lastSyncStatus = if (seed.adapter == AdapterType.MANGADEX && !current.enabled) {
                                "Perlu VPN/WARP"
                            } else {
                                "Diperbarui ke ${seed.adapter.label}"
                            }
                        )
                    )
                }
            }
        }
    }

    private fun normalizeLegacySourceInMemory(source: ManhwaSource): ManhwaSource {
        val seed = DefaultSourcesCatalog.seedFor(source) ?: return source
        return source.copy(
            name = seed.name,
            baseUrl = seed.baseUrl,
            adapterType = seed.adapter.name
        )
    }

    suspend fun upsertSource(
        sourceId: String?,
        name: String,
        baseUrl: String,
        adapterType: AdapterType,
        enabled: Boolean
    ): Result<String> = try {
        val id = sanitizeId(sourceId ?: "src_${System.currentTimeMillis()}")
        guestDao.upsertSource(
            GuestSourceEntity(
                id = id,
                name = name.trim().take(80),
                baseUrl = baseUrl.trim().take(300),
                adapterType = adapterType.name,
                enabled = enabled,
                lastSyncStatus = "Siap disinkronkan"
            )
        )
        Result.success(id)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun toggleSourceEnabled(source: ManhwaSource, enabled: Boolean): Result<Unit> = try {
        guestDao.upsertSource(
            GuestSourceEntity(
                id = source.id,
                name = source.name,
                baseUrl = source.baseUrl,
                adapterType = source.adapterType,
                enabled = enabled,
                lastSyncStatus = source.lastSyncStatus
            )
        )
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun setSingleActiveEnabledSource(
        activeSourceId: String,
        allSources: List<ManhwaSource>
    ): Result<Unit> = try {
        curatedBuiltInSources(allSources.map(::normalizeLegacySourceInMemory)).forEach { src ->
            val shouldEnable = src.id == activeSourceId
            if (src.enabled != shouldEnable || allSources.none { it.id == src.id }) {
                guestDao.upsertSource(
                    GuestSourceEntity(
                        id = src.id,
                        name = src.name,
                        baseUrl = src.baseUrl,
                        adapterType = src.adapterType,
                        enabled = shouldEnable,
                        lastSyncStatus = src.lastSyncStatus
                    )
                )
            }
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun deleteSource(sourceId: String): Result<Unit> = try {
        guestDao.deleteSource(sourceId)
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun saveManhwaManual(
        existingId: String?,
        title: String,
        author: String,
        synopsis: String,
        coverUrl: String,
        status: ManhwaStatus,
        rating: Double,
        totalChapters: Long,
        rawTags: List<String>,
        normalizedGenres: List<String>,
        sourceName: String,
        sourceUrl: String
    ): Result<String> = try {
        val cleanTitle = title.trim().take(200)
        if (cleanTitle.isBlank()) return Result.failure(IllegalArgumentException("Judul manhwa wajib diisi."))
        val normKey = normalizeTitleKey(cleanTitle).ifBlank { "manhwa" }.take(200)
        val id = sanitizeId(existingId ?: "mh_${normKey.take(40)}_${System.currentTimeMillis() % 100000}")
        val existing = existingId?.let { guestDao.getManhwa(it) }
        guestDao.upsertManhwa(
            GuestManhwaEntity(
                id = id,
                title = cleanTitle,
                normalizedKey = normKey,
                synopsis = synopsis.trim().take(4000),
                coverUrl = coverUrl.trim().take(600),
                author = author.trim().take(120),
                status = status.name,
                rating = rating.coerceIn(0.0, 10.0),
                totalChapters = totalChapters.coerceIn(0L, 50000L),
                rawTagsCsv = GuestManhwaEntity.encodeList(rawTags.take(40)),
                normalizedGenresCsv = GuestManhwaEntity.encodeList(normalizedGenres.take(20)),
                sourceNamesCsv = existing?.sourceNamesCsv ?: GuestManhwaEntity.encodeList(listOf(sourceName.ifBlank { "Manual" })),
                sourceUrlsCsv = existing?.sourceUrlsCsv ?: GuestManhwaEntity.encodeList(listOfNotNull(sourceUrl.takeIf { it.isNotBlank() })),
                primarySourceId = existing?.primarySourceId ?: "manual",
                externalId = existing?.externalId.orEmpty(),
                favorite = existing?.favorite ?: false,
                manualEntry = existing?.manualEntry ?: true,
                readingStatus = existing?.readingStatus ?: ReadingShelfStatus.NONE.name
            )
        )
        Result.success(id)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun updateDisplayName(rawName: String): Result<String> = try {
        val cleaned = rawName.trim().replace(Regex("""\s+"""), " ").take(40)
        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("Name cannot be empty."))
        }
        val current = guestDao.getProfile() ?: GuestProfileEntity(displayName = cleaned)
        guestDao.upsertProfile(current.copy(displayName = cleaned))
        Result.success(cleaned)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun deleteManhwa(manhwaId: String): Result<Unit> = try {
        guestDao.deleteManhwa(manhwaId)
        offlineDao.deleteCachedChaptersForManhwa(manhwaId)
        offlineDao.deleteCachedChapterPagesForManhwa(manhwaId)
        offlineDao.clearPendingUnlockForManhwa(manhwaId)
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun clearAllReadings(): Result<Unit> = try {
        guestDao.clearAllManhwa()
        guestDao.clearAllBookmarks()
        guestDao.clearRecommendations()
        offlineDao.clearAllOfflineChapters()
        offlineDao.clearAllCachedChapters()
        offlineDao.clearAllCachedChapterPages()
        offlineDao.clearAllResumePositions()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun toggleFavorite(item: ManhwaItem): Result<Unit> = try {
        val existing = guestDao.getManhwa(item.id)
        val newFav = !item.favorite
        if (existing != null) {
            guestDao.upsertManhwa(existing.copy(favorite = newFav, updatedAt = System.currentTimeMillis()))
        }
        val bmId = sanitizeId("title_${item.id}")
        if (newFav) {
            val resolvedReferer = MangaRouteParser.pickBestCoverReferer(
                item.coverUrl, item.coverRefererUrl, item.sourceUrls
            )
            guestDao.upsertBookmark(
                GuestBookmarkEntity(
                    id = bmId,
                    manhwaId = item.id,
                    manhwaTitle = item.title,
                    coverUrl = item.coverUrl,
                    coverRefererUrl = resolvedReferer,
                    bookmarkType = BookmarkType.TITLE.name,
                    chapterId = "",
                    chapterNumber = 0.0,
                    pageNumber = 0L,
                    note = "Favorit"
                )
            )
        } else {
            guestDao.deleteBookmark(bmId)
        }
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun updateReadingStatus(item: ManhwaItem, status: ReadingShelfStatus): Result<Unit> = try {
        val existing = guestDao.getManhwa(item.id)
        if (existing != null) {
            guestDao.upsertManhwa(
                existing.copy(
                    readingStatus = status.name,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun updateManhwaDetailMetadata(
        manhwaId: String,
        synopsis: String? = null,
        totalChapters: Long? = null,
        coverUrl: String? = null,
        coverRefererUrl: String? = null,
        status: ManhwaStatus? = null,
        allowReplaceCover: Boolean = false,
        expectedOldCoverUrl: String? = null
    ): Result<Unit> = try {
        val validNewCover = coverUrl?.trim()?.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }?.take(600)
        val validNewRef = coverRefererUrl?.trim()?.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }?.take(600).orEmpty()

        val existing = guestDao.getManhwa(manhwaId)
        if (existing != null) {
            val nextSyn = synopsis?.trim().takeIf { !it.isNullOrBlank() } ?: existing.synopsis
            val nextCh = totalChapters?.takeIf { it > 0L && it >= existing.totalChapters } ?: existing.totalChapters
            val canReplaceExistingCover = shouldAllowCoverOverwrite(
                currentStoredCover = existing.coverUrl,
                expectedOldCoverUrl = expectedOldCoverUrl,
                allowReplaceCover = allowReplaceCover
            )
            val nextCover = if (validNewCover != null && canReplaceExistingCover && validNewCover != existing.coverUrl) {
                validNewCover
            } else {
                existing.coverUrl
            }
            val nextRef = if (validNewRef.isNotBlank() && (existing.coverRefererUrl.isBlank() || (canReplaceExistingCover && nextCover != existing.coverUrl))) {
                validNewRef
            } else {
                existing.coverRefererUrl
            }
            val existingStatus = ManhwaStatus.fromRaw(existing.status)
            val nextStatus = if (status != null && status != ManhwaStatus.UNKNOWN && existingStatus == ManhwaStatus.UNKNOWN) {
                status.name
            } else {
                existing.status
            }
            if (nextSyn != existing.synopsis ||
                nextCh != existing.totalChapters ||
                nextCover != existing.coverUrl ||
                nextRef != existing.coverRefererUrl ||
                nextStatus != existing.status
            ) {
                guestDao.upsertManhwa(
                    existing.copy(
                        synopsis = nextSyn,
                        totalChapters = nextCh,
                        coverUrl = nextCover,
                        coverRefererUrl = nextRef,
                        status = nextStatus,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
        if (validNewCover != null) {
            val curResume = offlineDao.getResumePosition(manhwaId)
            if (curResume != null &&
                shouldAllowCoverOverwrite(curResume.coverUrl, expectedOldCoverUrl, allowReplaceCover) &&
                validNewCover != curResume.coverUrl
            ) {
                offlineDao.replaceResumeCover(manhwaId, validNewCover, validNewRef)
            }
            val bookmarks = guestDao.getBookmarksForManhwa(manhwaId)
            for (bm in bookmarks) {
                if (shouldAllowCoverOverwrite(bm.coverUrl, expectedOldCoverUrl, allowReplaceCover) &&
                    validNewCover != bm.coverUrl
                ) {
                    guestDao.upsertBookmark(
                        bm.copy(
                            coverUrl = validNewCover,
                            coverRefererUrl = validNewRef.ifBlank { bm.coverRefererUrl },
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun addPageBookmark(
        manhwa: ManhwaItem,
        chapterId: String,
        chapterNumber: Double,
        pageNumber: Int,
        note: String
    ): Result<Unit> = try {
        val id = sanitizeId("pg_${manhwa.id}_${chapterId}_$pageNumber")
        val resolvedReferer = MangaRouteParser.pickBestCoverReferer(
            manhwa.coverUrl, manhwa.coverRefererUrl, manhwa.sourceUrls
        )
        guestDao.upsertBookmark(
            GuestBookmarkEntity(
                id = id,
                manhwaId = manhwa.id,
                manhwaTitle = manhwa.title,
                coverUrl = manhwa.coverUrl,
                coverRefererUrl = resolvedReferer,
                bookmarkType = BookmarkType.PAGE.name,
                chapterId = chapterId,
                chapterNumber = chapterNumber,
                pageNumber = pageNumber.toLong().coerceAtLeast(0L),
                note = note.trim().take(500)
            )
        )
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun deleteBookmark(bookmarkId: String): Result<Unit> = try {
        guestDao.deleteBookmark(bookmarkId)
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun syncSourcesAndMerge(
        sources: List<ManhwaSource>,
        existingLibrary: List<ManhwaItem>,
        query: String,
        preferredLang: String = "en",
        selectedSourceIds: Set<String>? = null,
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        pageBySourceId: Map<String, Int> = emptyMap(),
        validateReadableChapters: Boolean = false,
        onProgress: (WaveFetchProgress) -> Unit = {}
    ): Pair<BulkGetSummary, List<DuplicateGroup>> {
        val port = object : WaveLibraryPort {
            override suspend fun updateSourceSyncStatus(source: ManhwaSource, statusMessage: String) {
                guestDao.upsertSource(
                    GuestSourceEntity(
                        id = source.id,
                        name = source.name,
                        baseUrl = source.baseUrl,
                        adapterType = source.adapterType,
                        enabled = source.enabled,
                        lastSyncStatus = statusMessage.take(300)
                    )
                )
            }

            private suspend fun buildEntityForDraft(
                key: String,
                draft: com.example.data.network.FetchedManhwaDraft,
                existing: ManhwaItem?
            ): GuestManhwaEntity {
                val id = sanitizeId(existing?.id ?: "mh_${draft.sourceName}_${draft.externalId.ifBlank { key }}")
                val current = existing?.let { guestDao.getManhwa(it.id) }
                val resolvedReferer = draft.coverRefererUrl.ifBlank {
                    current?.coverRefererUrl.orEmpty().ifBlank {
                        MangaRouteParser.pickBestCoverReferer(draft.coverUrl, "", listOf(draft.sourceUrl))
                    }
                }
                return GuestManhwaEntity(
                    id = id,
                    title = draft.title.take(200),
                    normalizedKey = key.take(200),
                    synopsis = cleanSynopsisText(draft.synopsis).ifBlank { current?.synopsis.orEmpty() }.take(4000),
                    coverUrl = draft.coverUrl.ifBlank { current?.coverUrl.orEmpty() }.take(600),
                    coverRefererUrl = resolvedReferer.take(600),
                    author = draft.author.ifBlank { current?.author.orEmpty() }.take(120),
                    status = draft.status.name,
                    rating = maxOf(current?.rating ?: 0.0, draft.rating.coerceIn(0.0, 10.0)),
                    totalChapters = maxOf(current?.totalChapters ?: 0L, draft.totalChapters.coerceIn(0L, 50000L)),
                    rawTagsCsv = GuestManhwaEntity.encodeList((current?.toDomain()?.rawTags.orEmpty() + draft.rawTags).take(40)),
                    normalizedGenresCsv = current?.normalizedGenresCsv.orEmpty(),
                    sourceNamesCsv = draft.sourceName,
                    sourceUrlsCsv = draft.sourceUrl,
                    primarySourceId = draft.sourceId,
                    externalId = draft.externalId.ifBlank { current?.externalId.orEmpty() },
                    favorite = current?.favorite ?: false,
                    manualEntry = false,
                    updatedAt = System.currentTimeMillis(),
                    lastUpdatedMillis = draft.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    latestChapterLabel = draft.latestChapterLabel.ifBlank { current?.latestChapterLabel.orEmpty() },
                    recentChaptersSummary = draft.recentChaptersSummary.ifBlank { current?.recentChaptersSummary.orEmpty() },
                    altTitlesCsv = GuestManhwaEntity.encodeList(
                        TitleMatchHelper.mergeAltTitles(
                            draft.title,
                            current?.toDomain()?.altTitles.orEmpty(),
                            draft.altTitles
                        )
                    ),
                    readingStatus = current?.readingStatus ?: ReadingShelfStatus.NONE.name
                )
            }

            override suspend fun persistSingleDraft(
                key: String,
                draft: com.example.data.network.FetchedManhwaDraft,
                existing: ManhwaItem?
            ): ManhwaItem {
                val entity = buildEntityForDraft(key, draft, existing)
                guestDao.upsertManhwa(entity)
                return entity.toDomain()
            }

            override suspend fun persistBatchDrafts(
                items: List<Triple<String, com.example.data.network.FetchedManhwaDraft, ManhwaItem?>>
            ): List<ManhwaItem> {
                if (items.isEmpty()) return emptyList()
                val entities = items.map { (key, draft, existing) ->
                    buildEntityForDraft(key, draft, existing)
                }
                guestDao.upsertManhwaBatch(entities)
                return entities.map { it.toDomain() }
            }
        }
        return WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = paginationStore,
            libraryPort = port,
            sources = sources,
            existingLibrary = existingLibrary,
            query = query,
            preferredLang = preferredLang,
            selectedSourceIds = selectedSourceIds,
            targetGenre = targetGenre,
            maxNewGroups = maxItemsPerSource,
            pageBySourceId = pageBySourceId,
            validateReadableChapters = validateReadableChapters,
            onProgress = onProgress,
            checkpointStore = checkpointStore
        )
    }

    suspend fun reloadExistingReadings(
        items: List<ManhwaItem>,
        preferredLang: String = "en"
    ): Pair<Int, Int> {
        var updated = 0
        var failed = 0
        for (item in items.take(DEFAULT_WAVE_CAPACITY)) {
            val primarySourceUrl = item.sourceUrls.firstOrNull().orEmpty()
            val chapters = runCatching {
                when {
                    item.sourceNames.any { it.contains("MangaDex", ignoreCase = true) } && item.externalId.isNotBlank() ->
                        fetcher.fetchMangaDexChapters(
                            manhwaId = item.id,
                            externalId = item.externalId,
                            sourceName = item.sourceNames.firstOrNull() ?: "MangaDex API",
                            preferredLanguage = preferredLang,
                            seriesCoverUrl = item.coverUrl
                        )
                    primarySourceUrl.startsWith("http", ignoreCase = true) ->
                        fetcher.fetchGenericWebsiteChapters(
                            manhwaId = item.id,
                            seriesUrl = primarySourceUrl,
                            sourceName = item.sourceNames.firstOrNull() ?: "LuciHub",
                            preferredLanguage = preferredLang,
                            seriesCoverUrl = item.coverUrl,
                            externalId = item.externalId,
                            expectedTotalChapters = item.totalChapters
                        )
                    else -> emptyList()
                }
            }.getOrDefault(emptyList())

            if (chapters.isEmpty()) {
                failed++
                continue
            }
            val current = guestDao.getManhwa(item.id) ?: run {
                failed++
                continue
            }
            val latest = chapters.firstOrNull()
            val recentSummary = chapters.take(3).joinToString("||") { ch ->
                "${ch.title}::${ch.publishedAtMillis}"
            }
            guestDao.upsertManhwa(
                current.copy(
                    totalChapters = maxOf(current.totalChapters, chapters.size.toLong()),
                    latestChapterLabel = (latest?.title ?: current.latestChapterLabel).take(80),
                    recentChaptersSummary = recentSummary.ifBlank { current.recentChaptersSummary }.take(400),
                    lastUpdatedMillis = latest?.publishedAtMillis?.takeIf { it > 0L }
                        ?: current.lastUpdatedMillis.takeIf { it > 0L }
                        ?: System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            )
            updated++
        }
        return updated to failed
    }

    fun searchAcrossAllDefaultSourcesProgressive(
        sources: List<ManhwaSource>,
        query: String,
        preferredLang: String = "en",
        generationId: Long = 0L
    ): kotlinx.coroutines.flow.Flow<SmartSearchOutcome> {
        val searchTargets = curatedBuiltInSources(sources.map(::normalizeLegacySourceInMemory))
        return com.example.data.network.SmartSearchCoordinator.searchProgressive(
            fetcher = fetcher,
            searchTargets = searchTargets,
            query = query,
            preferredLang = preferredLang,
            cacheMap = guestValidSearchCache,
            expandQuery = { q -> aiService.expandManhwaSearchQuery(q).getOrNull() },
            generationId = generationId
        )
    }

    fun detachSmartSearchCalls(generationId: Long): List<okhttp3.Call> =
        fetcher.detachSmartSearchCalls(generationId)

    fun cancelSmartSearchCalls() {
        fetcher.cancelSmartSearchCalls()
    }

    suspend fun searchAcrossAllDefaultSources(
        sources: List<ManhwaSource>,
        query: String,
        preferredLang: String = "en"
    ): SmartSearchOutcome {
        var lastOutcome = SmartSearchOutcome(emptyList(), emptyList())
        searchAcrossAllDefaultSourcesProgressive(sources, query, preferredLang).collect {
            lastOutcome = it
        }
        return lastOutcome
    }

    suspend fun saveSingleSmartMatch(candidate: SmartSearchCandidate): Result<String> = try {
        val targetId = sanitizeId("mh_${candidate.sourceName}_${candidate.externalId.ifBlank { candidate.normalizedKey }}")
        val existing = guestDao.getManhwa(targetId)
        val mergedAlts = TitleMatchHelper.mergeAltTitles(
            candidate.title,
            existing?.toDomain()?.altTitles.orEmpty(),
            candidate.altTitles
        )
        guestDao.upsertManhwa(
            GuestManhwaEntity(
                id = targetId,
                title = candidate.title.take(200),
                normalizedKey = candidate.normalizedKey.take(200),
                synopsis = cleanSynopsisText(candidate.synopsis).ifBlank { existing?.synopsis.orEmpty() }.take(4000),
                coverUrl = candidate.coverUrl.ifBlank { existing?.coverUrl.orEmpty() }.take(600),
                coverRefererUrl = candidate.coverRefererUrl.ifBlank {
                    existing?.coverRefererUrl.orEmpty().ifBlank {
                        MangaRouteParser.pickBestCoverReferer(candidate.coverUrl, "", listOf(candidate.sourceUrl))
                    }
                }.take(600),
                author = candidate.author.ifBlank { existing?.author.orEmpty() }.take(120),
                status = candidate.status.name,
                rating = maxOf(existing?.rating ?: 0.0, candidate.rating.coerceIn(0.0, 10.0)),
                totalChapters = maxOf(existing?.totalChapters ?: 0L, candidate.totalChapters.coerceIn(0L, 50000L)),
                rawTagsCsv = GuestManhwaEntity.encodeList((existing?.toDomain()?.rawTags.orEmpty() + candidate.rawTags).take(40)),
                normalizedGenresCsv = existing?.normalizedGenresCsv.orEmpty(),
                sourceNamesCsv = candidate.sourceName,
                sourceUrlsCsv = candidate.sourceUrl,
                primarySourceId = candidate.sourceId,
                externalId = candidate.externalId,
                favorite = existing?.favorite ?: false,
                manualEntry = false,
                updatedAt = System.currentTimeMillis(),
                lastUpdatedMillis = candidate.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                latestChapterLabel = candidate.latestChapterLabel,
                recentChaptersSummary = candidate.recentChaptersSummary,
                altTitlesCsv = GuestManhwaEntity.encodeList(mergedAlts),
                readingStatus = existing?.readingStatus ?: ReadingShelfStatus.NONE.name
            )
        )
        Result.success(targetId)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun saveSelectedDuplicateCandidate(candidate: DuplicateCandidate): Result<Unit> = try {
        val targetId = sanitizeId(
            candidate.existingManhwaId ?: "mh_${candidate.sourceName}_${candidate.externalId.ifBlank { candidate.normalizedKey }}"
        )
        val prev = candidate.existingManhwaId?.let { guestDao.getManhwa(it) }
        guestDao.upsertManhwa(
            GuestManhwaEntity(
                id = targetId,
                title = candidate.title.take(200),
                normalizedKey = candidate.normalizedKey.take(200),
                synopsis = cleanSynopsisText(candidate.synopsis).take(4000),
                coverUrl = candidate.coverUrl.take(600),
                coverRefererUrl = candidate.coverRefererUrl.ifBlank {
                    prev?.coverRefererUrl.orEmpty().ifBlank {
                        MangaRouteParser.pickBestCoverReferer(candidate.coverUrl, "", listOf(candidate.sourceUrl))
                    }
                }.take(600),
                author = candidate.author.take(120),
                status = candidate.status.name,
                rating = candidate.rating.coerceIn(0.0, 10.0),
                totalChapters = candidate.totalChapters.coerceIn(0L, 50000L),
                rawTagsCsv = GuestManhwaEntity.encodeList(candidate.rawTags.take(40)),
                normalizedGenresCsv = prev?.normalizedGenresCsv.orEmpty(),
                sourceNamesCsv = candidate.sourceName,
                sourceUrlsCsv = candidate.sourceUrl,
                primarySourceId = candidate.sourceId,
                externalId = candidate.externalId,
                favorite = prev?.favorite ?: false,
                manualEntry = false,
                updatedAt = System.currentTimeMillis(),
                lastUpdatedMillis = candidate.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                latestChapterLabel = candidate.latestChapterLabel,
                recentChaptersSummary = candidate.recentChaptersSummary,
                readingStatus = prev?.readingStatus ?: ReadingShelfStatus.NONE.name
            )
        )
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun runAiGenreNormalization(library: List<ManhwaItem>): Result<Int> {
        val targets = library.take(25).map {
            GenreNormalizationInput(it.id, it.title, it.synopsis, it.rawTags)
        }
        if (targets.isEmpty()) {
            return Result.failure(IllegalStateException("Catalog is still empty. Sync sources or add a manhwa first."))
        }
        val mapped = aiService.normalizeGenres(targets).getOrElse { return Result.failure(it) }
        var updated = 0
        for (res in mapped) {
            val entity = guestDao.getManhwa(res.manhwaId) ?: continue
            guestDao.upsertManhwa(
                entity.copy(
                    normalizedGenresCsv = GuestManhwaEntity.encodeList(res.normalizedGenres),
                    updatedAt = System.currentTimeMillis()
                )
            )
            updated++
        }
        grantBadge("genre_master", 200)
        return Result.success(updated)
    }

    suspend fun runAiRecommendations(
        library: List<ManhwaItem>,
        progressList: List<ReadingProgress>
    ): Result<List<AiRecommendationDraft>> {
        val favs = library.filter { it.favorite }.map { it.title }
        val drafts = aiService.generateRecommendations(library, progressList, favs)
            .getOrElse { return Result.failure(it) }
        val libById = library.associateBy { it.id }
        guestDao.clearRecommendations()
        guestDao.upsertRecommendations(
            drafts.mapIndexed { idx, draft ->
                val matchedItem = libById[draft.manhwaId]
                val resolvedReferer = matchedItem?.let {
                    MangaRouteParser.pickBestCoverReferer(draft.coverUrl, it.coverRefererUrl, it.sourceUrls)
                }.orEmpty()
                GuestRecommendationEntity(
                    id = sanitizeId("rec_${idx}_${draft.manhwaId}"),
                    manhwaId = draft.manhwaId,
                    title = draft.title,
                    coverUrl = draft.coverUrl,
                    coverRefererUrl = resolvedReferer,
                    matchScore = draft.matchScore.toLong(),
                    reason = draft.reason,
                    suggestedGenresCsv = GuestManhwaEntity.encodeList(draft.suggestedGenres)
                )
            }
        )
        return Result.success(drafts)
    }

    suspend fun updateTelemetry(
        deltaSeconds: Long,
        chaptersIncrement: Long,
        bookmarkCount: Int,
        activeSourceCount: Int,
        offlineCount: Int
    ) {
        val current = guestDao.getProfile() ?: GuestProfileEntity()
        val newSeconds = current.totalReadingSeconds + deltaSeconds.coerceAtLeast(0L)
        val newChapters = current.chaptersRead + chaptersIncrement.coerceAtLeast(0L)
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val today = fmt.format(Date())
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterday = fmt.format(cal.time)
        val newStreak = when (current.lastReadDate) {
            today -> current.streakDays.coerceAtLeast(1L)
            yesterday -> current.streakDays + 1L
            else -> 1L
        }
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val isNight = hour >= 19 || hour < 5
        val existingSet = current.unlockedBadgesCsv.split("|||").filter { it.isNotBlank() }.toSet()
        val badges = AchievementCatalog.evaluateUnlocked(
            existing = existingSet,
            chaptersRead = newChapters,
            totalSeconds = newSeconds,
            bookmarkCount = bookmarkCount,
            activeSourceCount = activeSourceCount,
            offlineChapterCount = offlineCount,
            streakDays = newStreak,
            aiNormalizedUsed = "genre_master" in existingSet,
            readAtNight = isNight
        )
        val bonusXp = badges.filter { it !in existingSet }
            .sumOf { id -> AchievementCatalog.ALL.firstOrNull { it.id == id }?.xpReward ?: 0 }
        val readXp = (deltaSeconds / 30L) * 2L + (chaptersIncrement * 35L) + bonusXp
        guestDao.upsertProfile(
            current.copy(
                totalReadingSeconds = newSeconds,
                chaptersRead = newChapters,
                streakDays = newStreak,
                xpPoints = current.xpPoints + readXp,
                unlockedBadgesCsv = badges.joinToString("|||"),
                lastReadDate = today
            )
        )
    }

    suspend fun grantBadge(badgeId: String, bonusXp: Int) {
        val current = guestDao.getProfile() ?: GuestProfileEntity()
        val existingSet = current.unlockedBadgesCsv.split("|||").filter { it.isNotBlank() }.toSet()
        if (badgeId in existingSet) return
        val updated = existingSet + badgeId
        guestDao.upsertProfile(
            current.copy(
                xpPoints = current.xpPoints + bonusXp,
                unlockedBadgesCsv = updated.joinToString("|||")
            )
        )
    }

    suspend fun importBackupEntries(
        library: List<ManhwaItem>,
        bookmarks: List<BookmarkEntry>
    ): Pair<Int, Int> {
        var importedLib = 0
        for (item in library) {
            val safeId = sanitizeId(item.id)
            if (safeId.isBlank() || item.title.isBlank()) continue
            guestDao.upsertManhwa(
                GuestManhwaEntity(
                    id = safeId,
                    title = item.title.take(200),
                    normalizedKey = item.normalizedKey.ifBlank { normalizeTitleKey(item.title) }.take(200),
                    synopsis = item.synopsis.take(4000),
                    coverUrl = item.coverUrl.take(600),
                    coverRefererUrl = item.coverRefererUrl.take(600),
                    author = item.author.take(120),
                    status = item.statusEnum().name,
                    rating = item.rating.coerceIn(0.0, 10.0),
                    totalChapters = item.totalChapters.coerceIn(0L, 50000L),
                    rawTagsCsv = GuestManhwaEntity.encodeList(item.rawTags.take(40)),
                    normalizedGenresCsv = GuestManhwaEntity.encodeList(item.normalizedGenres.take(20)),
                    sourceNamesCsv = GuestManhwaEntity.encodeList(item.sourceNames.take(10)),
                    sourceUrlsCsv = GuestManhwaEntity.encodeList(item.sourceUrls.take(10)),
                    primarySourceId = item.primarySourceId.take(100),
                    externalId = item.externalId.take(200),
                    favorite = item.favorite,
                    manualEntry = item.manualEntry,
                    updatedAt = System.currentTimeMillis(),
                    lastUpdatedMillis = item.effectiveUpdatedMillis().takeIf { it > 0L } ?: System.currentTimeMillis(),
                    latestChapterLabel = item.latestChapterLabel.take(100),
                    recentChaptersSummary = item.recentChaptersSummary.take(500),
                    altTitlesCsv = GuestManhwaEntity.encodeList(item.altTitles.take(20)),
                    readingStatus = item.readingShelfStatus().name
                )
            )
            importedLib++
        }
        var importedBm = 0
        for (bm in bookmarks) {
            val safeId = sanitizeId(bm.id)
            val safeManhwaId = sanitizeId(bm.manhwaId)
            if (safeId.isBlank() || safeManhwaId.isBlank()) continue
            guestDao.upsertBookmark(
                GuestBookmarkEntity(
                    id = safeId,
                    manhwaId = safeManhwaId,
                    manhwaTitle = bm.manhwaTitle.take(200),
                    coverUrl = bm.coverUrl.take(600),
                    coverRefererUrl = bm.coverRefererUrl.take(600),
                    bookmarkType = bm.typeEnum().name,
                    chapterId = bm.chapterId.take(200),
                    chapterNumber = bm.chapterNumber.coerceAtLeast(0.0),
                    pageNumber = bm.pageNumber.coerceAtLeast(0L),
                    note = bm.note.take(500)
                )
            )
            importedBm++
        }
        return importedLib to importedBm
    }
}
