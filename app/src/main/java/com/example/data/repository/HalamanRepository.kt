package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.core.AndroidHeadlessWebViewProvider
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.core.isFirebaseInitialized
import com.example.core.suspendRunCatching
import com.example.data.ai.AiRecommendationDraft
import com.example.data.ai.GeminiAiService
import com.example.data.ai.GenreNormalizationInput
import com.example.data.backup.BackupImportSummary
import com.example.data.backup.LocalBackupManager
import com.example.data.backup.LocalBackupSnapshot
import com.example.data.local.CachedChapterEntity
import com.example.data.local.CachedChapterPagesEntity
import com.example.data.local.ChapterCacheMetaEntity
import com.example.data.local.HalamanDatabase
import com.example.data.local.LocalResumeEntity
import com.example.data.local.OfflineChapterEntity
import com.example.data.local.OfflineMediaStore
import com.example.data.local.PendingUnlockChapterEntity
import com.example.data.model.AchievementCatalog
import com.example.data.model.AdapterType
import com.example.data.model.AiRecommendation
import com.example.data.model.BookmarkEntry
import com.example.data.model.BookmarkType
import com.example.data.model.BulkGetSummary
import com.example.data.model.CandidateProcessingState
import com.example.data.model.ChapterAccessState
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.ChapterPage
import com.example.data.model.ChapterPagesResult
import com.example.data.model.ChapterSummary
import com.example.data.model.CursorPairKey
import com.example.data.model.DefaultSourcesCatalog
import com.example.data.model.DuplicateCandidate
import com.example.data.model.DuplicateGroup
import com.example.data.model.SourceCandidateRecord
import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.MatchTier
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReadingProgress
import com.example.data.model.ReadingSession
import com.example.data.model.ReadingShelfStatus
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.SmartSearchOutcome
import com.example.data.model.SourceDiagnosticProbeResult
import com.example.data.model.SourceFetchState
import com.example.data.model.SourceStatusSummary
import com.example.data.model.TitleMatchHelper
import com.example.data.model.UserProfile
import com.example.data.model.cleanSynopsisText
import com.example.data.model.curatedBuiltInSources
import com.example.data.model.normalizeTitleKey
import com.example.data.network.ChapterFetchOutcome
import com.example.data.network.DEFAULT_SEARCH_DISPLAY_LIMIT
import com.example.data.network.DEFAULT_SEARCH_MAX_CANDIDATES
import com.example.data.model.WaveFetchProgress
import com.example.data.network.DEFAULT_WAVE_CAPACITY
import com.example.data.network.MangaRouteParser
import com.example.data.network.MultiSourceFetcher
import com.example.data.preferences.ReaderPreferencesRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val PAGE_DELIMITER = "\n<<<HALAMAN_PAGE>>>\n"
private const val CHAPTER_CACHE_TTL_MS = 12L * 60L * 60L * 1000L
private const val PARTIAL_CACHE_TTL_MS = 5L * 60L * 1000L
internal const val CURRENT_CHAPTER_PARSER_VERSION = 3

internal fun shouldAllowCoverOverwrite(
    currentStoredCover: String,
    expectedOldCoverUrl: String?,
    allowReplaceCover: Boolean
): Boolean {
    val stored = currentStoredCover.trim()
    if (stored.isBlank()) return true
    if (com.example.data.network.isValirScanOgCardUrl(stored)) return true
    if (!allowReplaceCover) return false
    if (expectedOldCoverUrl == null) return true
    val expected = expectedOldCoverUrl.trim()
    return expected.isNotBlank() && stored == expected
}

class HalamanRepository(
    private val firestoreInstance: FirebaseFirestore? = null,
    private val offlineDb: HalamanDatabase,
    private val isGuest: Boolean = false,
    val fetcher: MultiSourceFetcher = MultiSourceFetcher(),
    val aiService: GeminiAiService = GeminiAiService(),
    private val dbProvider: (() -> FirebaseFirestore)? = null,
    val paginationStore: WavePaginationStore = InMemoryWavePaginationStore(),
    private val offlineMediaStore: OfflineMediaStore? = null
) {
    constructor(
        context: Context,
        isGuest: Boolean = false,
        paginationStore: WavePaginationStore = ReaderPreferencesRepository(context.applicationContext)
    ) : this(
        firestoreInstance = if (isGuest || !isFirebaseInitialized(context.applicationContext)) {
            null
        } else {
            FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id)
            )
        },
        offlineDb = HalamanDatabase.getInstance(context.applicationContext),
        isGuest = isGuest,
        fetcher = MultiSourceFetcher(
            webViewSnapshotProvider = AndroidHeadlessWebViewProvider(
                context = context.applicationContext,
                isLowPerformanceEnabled = { lowPerformanceModeEnabled }
            )
        ),
        dbProvider = {
            FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id)
            )
        },
        paginationStore = paginationStore,
        offlineMediaStore = OfflineMediaStore(
            context = context.applicationContext,
            httpClient = com.example.core.NetworkImageLoader.buildSharedOkHttpClient()
        )
    )

    companion object {
        @Volatile
        var lowPerformanceModeEnabled: Boolean = false
    }

    private val db: FirebaseFirestore by lazy {
        firestoreInstance ?: dbProvider?.invoke()
            ?: throw IllegalStateException("Firestore belum dikonfigurasi pada build ini.")
    }

    private val auth get() = Firebase.auth
    private val offlineDao get() = offlineDb.offlineDao()
    val checkpointStore: PendingPageCheckpointStore =
        RoomPendingPageCheckpointStore(offlineDb.waveStagingDao())
    private val guestLocal = GuestLocalRepository(
        offlineDb.guestDao(),
        offlineDb.offlineDao(),
        fetcher,
        aiService,
        paginationStore,
        checkpointStore
    )

    suspend fun deletePendingCheckpoint(
        sourceId: String,
        targetGenre: String,
        resetRejectedCandidates: Boolean = false
    ) {
        checkpointStore.deleteCheckpoint(sourceId, targetGenre)
        if (resetRejectedCandidates) {
            checkpointStore.deleteRejectedCandidateStates(sourceId, targetGenre)
        }
    }

    suspend fun clearAllPendingCheckpoints() {
        checkpointStore.clearAllCheckpoints()
    }
    private val validSearchCache: MutableMap<String, Map<String, List<SmartSearchCandidate>>> =
        java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Map<String, List<SmartSearchCandidate>>>(24, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, List<SmartSearchCandidate>>>?): Boolean =
                    size > 20
            }
        )
    private val candidateEnrichmentCache: MutableMap<String, com.example.data.network.SeriesMetadataEnrichment> =
        java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, com.example.data.network.SeriesMetadataEnrichment>(48, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, com.example.data.network.SeriesMetadataEnrichment>?): Boolean =
                    size > 80
            }
        )

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Pengguna harus masuk dengan Google terlebih dahulu.")
        }
        return uid
    }

    private fun sanitizeDocId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .trim('_')
            .take(100)
            .ifBlank { UUID.randomUUID().toString().replace("-", "").take(24) }

    private fun <T> safeSnapshotFlow(
        path: String,
        source: Flow<List<T>>
    ): Flow<List<T>> = flow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            source.catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == uid) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                }
                throw error
            }
        )
    }

    // --- Observers (Real-Time Firestore + Room Offline) ---

    fun observeProfile(uid: String): Flow<UserProfile?> =
        if (isGuest) guestLocal.observeProfile()
        else flow {
            if (uid.isBlank()) {
                emit(null)
                return@flow
            }
            val path = "users/$uid"
            emitAll(
                db.collection("users").document(uid)
                    .snapshots()
                    .map { snap ->
                        if (!snap.exists()) null
                        else snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(firestoreError ?: error, OperationType.GET, path)
                        }
                        throw error
                    }
            )
        }

    fun observeSources(uid: String): Flow<List<ManhwaSource>> =
        if (isGuest) guestLocal.observeSources()
        else safeSnapshotFlow(
            "users/$uid/sources",
            db.collection("users").document(uid).collection("sources")
                .snapshots()
                .map { snap ->
                    curatedBuiltInSources(
                        snap.toObjects(ManhwaSource::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    )
                }
        )

    fun observeLibrary(uid: String): Flow<List<ManhwaItem>> =
        if (isGuest) guestLocal.observeLibrary()
        else safeSnapshotFlow(
            "users/$uid/library",
            db.collection("users").document(uid).collection("library")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(ManhwaItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        )

    fun observeProgress(uid: String): Flow<List<ReadingProgress>> =
        if (isGuest) guestLocal.observeProgress()
        else safeSnapshotFlow(
            "users/$uid/progress",
            db.collection("users").document(uid).collection("progress")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(ReadingProgress::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        )

    fun observeBookmarks(uid: String): Flow<List<BookmarkEntry>> =
        if (isGuest) guestLocal.observeBookmarks()
        else safeSnapshotFlow(
            "users/$uid/bookmarks",
            db.collection("users").document(uid).collection("bookmarks")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(BookmarkEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        )

    fun observeRecommendations(uid: String): Flow<List<AiRecommendation>> =
        if (isGuest) guestLocal.observeRecommendations()
        else safeSnapshotFlow(
            "users/$uid/recommendations",
            db.collection("users").document(uid).collection("recommendations")
                .orderBy("matchScore", Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(AiRecommendation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        )

    fun observeSessions(uid: String): Flow<List<ReadingSession>> =
        if (isGuest) flow { emit(emptyList()) }
        else safeSnapshotFlow(
            "users/$uid/sessions",
            db.collection("users").document(uid).collection("sessions")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(30)
                .snapshots()
                .map { it.toObjects(ReadingSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        )

    fun observeOfflineChapters(): Flow<List<OfflineChapterEntity>> =
        offlineDao.observeAllOfflineChapters()

    fun observeOfflineForManhwa(manhwaId: String): Flow<List<OfflineChapterEntity>> =
        offlineDao.observeOfflineForManhwa(manhwaId)

    fun observeOfflineCount(): Flow<Int> = offlineDao.observeOfflineCount()

    // --- Initial Profile & Default Sources Provisioning ---

    suspend fun ensureUserInitialized(): Result<Unit> {
        if (isGuest) return guestLocal.ensureInitialized()
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
        val uid = user.uid
        val profileRef = db.collection("users").document(uid)
        return try {
            val snap = profileRef.get().await()
            val displayName = (user.displayName?.takeIf { it.isNotBlank() } ?: "Pembaca LuciHub").take(80)
            val photoUrl = user.photoUrl?.toString()?.take(500)
            if (!snap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "totalReadingSeconds" to 0L,
                    "chaptersRead" to 0L,
                    "booksCompleted" to 0L,
                    "streakDays" to 0L,
                    "xpPoints" to 0L,
                    "unlockedBadges" to emptyList<String>(),
                    "lastReadDate" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                profileRef.set(payload).await()
            }

            // Seed all 6 default scanlation connectors if user has no sources yet
            val sourcesSnap = db.collection("users").document(uid).collection("sources").limit(1).get().await()
            if (sourcesSnap.isEmpty) {
                DefaultSourcesCatalog.ALL.forEach { seed ->
                    upsertSource(
                        sourceId = seed.id,
                        name = seed.name,
                        baseUrl = seed.baseUrl,
                        adapterType = seed.adapter,
                        enabled = seed.defaultEnabled,
                        existingCreatedAtPresent = false
                    )
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, profileRef.path)
            Result.failure(e)
        }
    }

    // --- Sources CRUD ---

    suspend fun upsertSource(
        sourceId: String?,
        name: String,
        baseUrl: String,
        adapterType: AdapterType,
        enabled: Boolean,
        existingCreatedAtPresent: Boolean = sourceId != null
    ): Result<String> {
        val cleanName = name.trim().take(80)
        val cleanUrl = baseUrl.trim().take(300)
        if (cleanName.isBlank() || cleanUrl.isBlank()) {
            return Result.failure(IllegalArgumentException("Source name and URL cannot be empty."))
        }
        if (isGuest) return guestLocal.upsertSource(sourceId, cleanName, cleanUrl, adapterType, enabled)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val docId = sanitizeDocId(sourceId ?: "src_${System.currentTimeMillis()}")
        val ref = db.collection("users").document(uid).collection("sources").document(docId)
        return try {
            if (existingCreatedAtPresent) {
                val updates = mapOf(
                    "name" to cleanName,
                    "baseUrl" to cleanUrl,
                    "adapterType" to adapterType.name,
                    "enabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.update(updates).await()
            } else {
                val payload = mapOf(
                    "name" to cleanName,
                    "baseUrl" to cleanUrl,
                    "adapterType" to adapterType.name,
                    "enabled" to enabled,
                    "lastSyncStatus" to if (adapterType == AdapterType.MANGADEX && !enabled) "Nonaktif (perlu VPN/WARP)" else "Siap digunakan",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(payload).await()
            }
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (existingCreatedAtPresent) OperationType.UPDATE else OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun toggleSourceEnabled(source: ManhwaSource, enabled: Boolean): Result<Unit> {
        if (isGuest) return guestLocal.toggleSourceEnabled(source, enabled)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("users").document(uid).collection("sources").document(source.id)
        return try {
            ref.update(
                mapOf("enabled" to enabled, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun setSingleActiveEnabledSource(
        activeSourceId: String,
        allSources: List<ManhwaSource>
    ): Result<Unit> {
        if (isGuest) return guestLocal.setSingleActiveEnabledSource(activeSourceId, allSources)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        return try {
            val curated = curatedBuiltInSources(allSources.map(::normalizeLegacySourceInMemory))
            curated.forEach { src ->
                val shouldEnable = src.id == activeSourceId
                if (src.enabled != shouldEnable) {
                    db.collection("users").document(uid).collection("sources").document(src.id)
                        .update(
                            mapOf("enabled" to shouldEnable, "updatedAt" to FieldValue.serverTimestamp())
                        ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteSource(sourceId: String): Result<Unit> {
        if (isGuest) return guestLocal.deleteSource(sourceId)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("users").document(uid).collection("sources").document(sourceId)
        return try {
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, ref.path)
            Result.failure(e)
        }
    }

    private suspend fun updateSourceSyncStatus(uid: String, sourceId: String, status: String) {
        try {
            db.collection("users").document(uid).collection("sources").document(sourceId)
                .update(
                    mapOf(
                        "lastSyncStatus" to status.take(300),
                        "lastSyncedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid/sources/$sourceId")
        }
    }

    // --- Manhwa Library CRUD + Cross-Source Merge ---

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
        sourceName: String = "Manual",
        sourceUrl: String = ""
    ): Result<String> {
        val cleanTitle = title.trim().take(200)
        if (cleanTitle.isBlank()) return Result.failure(IllegalArgumentException("Judul manhwa wajib diisi."))
        if (isGuest) {
            return guestLocal.saveManhwaManual(
                existingId, cleanTitle, author, synopsis, coverUrl, status, rating,
                totalChapters, rawTags, normalizedGenres, sourceName, sourceUrl
            )
        }
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val normKey = normalizeTitleKey(cleanTitle).ifBlank { "manhwa" }.take(200)
        val docId = sanitizeDocId(existingId ?: "mh_${normKey.take(40)}_${System.currentTimeMillis() % 100000}")
        val ref = db.collection("users").document(uid).collection("library").document(docId)
        val cleanTags = rawTags.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(40)
        val cleanGenres = normalizedGenres.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(20)
        val cleanSourceNames = listOf(sourceName.trim().ifBlank { "Manual" })
        val cleanSourceUrls = listOfNotNull(sourceUrl.trim().takeIf { it.isNotBlank() })
        val resolvedReferer = MangaRouteParser.pickBestCoverReferer(
            coverUrl.trim(), "", cleanSourceUrls
        )
        return try {
            if (existingId != null) {
                ref.update(
                    mapOf(
                        "title" to cleanTitle,
                        "normalizedKey" to normKey,
                        "synopsis" to synopsis.trim().take(4000),
                        "coverUrl" to coverUrl.trim().take(600),
                        "coverRefererUrl" to resolvedReferer.take(600),
                        "author" to author.trim().take(120),
                        "status" to status.name,
                        "rating" to rating.coerceIn(0.0, 10.0),
                        "totalChapters" to totalChapters.coerceIn(0L, 50000L),
                        "rawTags" to cleanTags,
                        "normalizedGenres" to cleanGenres,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val payload = mapOf(
                    "title" to cleanTitle,
                    "normalizedKey" to normKey,
                    "synopsis" to synopsis.trim().take(4000),
                    "coverUrl" to coverUrl.trim().take(600),
                    "coverRefererUrl" to resolvedReferer.take(600),
                    "author" to author.trim().take(120),
                    "status" to status.name,
                    "rating" to rating.coerceIn(0.0, 10.0),
                    "totalChapters" to totalChapters.coerceIn(0L, 50000L),
                    "rawTags" to cleanTags,
                    "normalizedGenres" to cleanGenres,
                    "sourceNames" to cleanSourceNames,
                    "sourceUrls" to cleanSourceUrls,
                    "primarySourceId" to "manual",
                    "externalId" to "",
                    "favorite" to false,
                    "manualEntry" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(payload).await()
            }
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (existingId != null) OperationType.UPDATE else OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun updateDisplayName(newName: String): Result<String> {
        if (isGuest) return guestLocal.updateDisplayName(newName)
        return guestLocal.updateDisplayName(newName)
    }

    suspend fun deleteManhwa(manhwaId: String): Result<Unit> {
        if (isGuest) return guestLocal.deleteManhwa(manhwaId)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("users").document(uid).collection("library").document(manhwaId)
        return try {
            ref.delete().await()
            offlineDao.deleteCachedChaptersForManhwa(manhwaId)
            offlineDao.deleteCachedChapterPagesForManhwa(manhwaId)
            offlineDao.clearPendingUnlockForManhwa(manhwaId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun clearAllReadings(): Result<Unit> {
        if (isGuest) return guestLocal.clearAllReadings()
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val userDoc = db.collection("users").document(uid)
        return try {
            val collections = listOf("library", "bookmarks", "progress", "recommendations")
            for (colName in collections) {
                val snap = userDoc.collection(colName).get().await()
                val chunks = snap.documents.chunked(400)
                for (chunk in chunks) {
                    val batch = db.batch()
                    chunk.forEach { doc -> batch.delete(doc.reference) }
                    batch.commit().await()
                }
            }
            offlineDao.clearAllOfflineChapters()
            offlineMediaStore?.deleteAllFiles()
            offlineDao.clearAllCachedChapters()
            offlineDao.clearAllCachedChapterPages()
            offlineDao.clearAllResumePositions()
            HalamanDatabase.checkpointWalTruncate(offlineDb)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "${userDoc.path}/library")
            Result.failure(e)
        }
    }

    suspend fun toggleFavorite(item: ManhwaItem): Result<Unit> {
        if (isGuest) return guestLocal.toggleFavorite(item)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val newFav = !item.favorite
        val ref = db.collection("users").document(uid).collection("library").document(item.id)
        return try {
            ref.update(
                mapOf("favorite" to newFav, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            val bmId = sanitizeDocId("title_${item.id}")
            val bmRef = db.collection("users").document(uid).collection("bookmarks").document(bmId)
            if (newFav) {
                val bmSnap = bmRef.get().await()
                if (!bmSnap.exists()) {
                    val resolvedReferer = MangaRouteParser.pickBestCoverReferer(
                        item.coverUrl, item.coverRefererUrl, item.sourceUrls
                    )
                    bmRef.set(
                        mapOf(
                            "manhwaId" to item.id,
                            "manhwaTitle" to item.title.take(200),
                            "coverUrl" to item.coverUrl.take(600),
                            "coverRefererUrl" to resolvedReferer.take(600),
                            "bookmarkType" to BookmarkType.TITLE.name,
                            "chapterId" to "",
                            "chapterNumber" to 0.0,
                            "pageNumber" to 0L,
                            "note" to "Favorit",
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            } else {
                bmRef.delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun updateReadingStatus(item: ManhwaItem, status: ReadingShelfStatus): Result<Unit> {
        if (isGuest) return guestLocal.updateReadingStatus(item, status)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("users").document(uid).collection("library").document(item.id)
        return try {
            ref.update(
                mapOf(
                    "readingStatus" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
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
    ): Result<Unit> {
        if (isGuest) {
            return guestLocal.updateManhwaDetailMetadata(
                manhwaId = manhwaId,
                synopsis = synopsis,
                totalChapters = totalChapters,
                coverUrl = coverUrl,
                coverRefererUrl = coverRefererUrl,
                status = status,
                allowReplaceCover = allowReplaceCover,
                expectedOldCoverUrl = expectedOldCoverUrl
            )
        }
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val userRef = db.collection("users").document(uid)
        val ref = userRef.collection("library").document(manhwaId)
        val cleanSyn = synopsis?.trim().takeIf { !it.isNullOrBlank() }?.take(1600)
        val cleanCover = coverUrl?.trim()?.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }?.take(600)
        val cleanRef = coverRefererUrl?.trim()?.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }?.take(600).orEmpty()

        return try {
            db.runTransaction { tx ->
                val snap = tx.get(ref)
                if (!snap.exists()) return@runTransaction
                val updates = mutableMapOf<String, Any>()
                val serverSyn = snap.getString("synopsis").orEmpty()
                if (cleanSyn != null && serverSyn.isBlank()) {
                    updates["synopsis"] = cleanSyn
                }
                val serverChapters = snap.getLong("totalChapters") ?: 0L
                if (totalChapters != null && totalChapters > serverChapters) {
                    updates["totalChapters"] = totalChapters
                }
                val serverCover = snap.getString("coverUrl").orEmpty()
                val serverRef = snap.getString("coverRefererUrl").orEmpty()
                val canReplaceServerCover = shouldAllowCoverOverwrite(
                    currentStoredCover = serverCover,
                    expectedOldCoverUrl = expectedOldCoverUrl,
                    allowReplaceCover = allowReplaceCover
                )
                if (cleanCover != null && canReplaceServerCover && cleanCover != serverCover) {
                    updates["coverUrl"] = cleanCover
                    if (cleanRef.isNotBlank() && (serverRef.isBlank() || allowReplaceCover)) {
                        updates["coverRefererUrl"] = cleanRef
                    }
                }
                val serverStatus = ManhwaStatus.fromRaw(snap.getString("status").orEmpty())
                if (status != null && status != ManhwaStatus.UNKNOWN && serverStatus == ManhwaStatus.UNKNOWN) {
                    updates["status"] = status.name
                }
                if (updates.isNotEmpty()) {
                    updates["updatedAt"] = FieldValue.serverTimestamp()
                    tx.update(ref, updates)
                }
            }.await()

            if (cleanCover != null) {
                // Propagate non-destructively to local resume positions
                suspendRunCatching {
                    val curResume = offlineDao.getResumePosition(manhwaId)
                    if (curResume != null &&
                        shouldAllowCoverOverwrite(curResume.coverUrl, expectedOldCoverUrl, allowReplaceCover) &&
                        cleanCover != curResume.coverUrl
                    ) {
                        offlineDao.replaceResumeCover(manhwaId, cleanCover, cleanRef)
                    }
                }
                // Propagate non-destructively to Firestore progress & bookmarks
                val targetCollections = listOf("progress", "bookmarks")
                for (colName in targetCollections) {
                    suspendRunCatching {
                        val docs = userRef.collection(colName)
                            .whereEqualTo("manhwaId", manhwaId)
                            .get()
                            .await()
                        for (doc in docs.documents) {
                            val curCover = doc.getString("coverUrl").orEmpty()
                            val curRef = doc.getString("coverRefererUrl").orEmpty()
                            val canReplaceDoc = shouldAllowCoverOverwrite(
                                currentStoredCover = curCover,
                                expectedOldCoverUrl = expectedOldCoverUrl,
                                allowReplaceCover = allowReplaceCover
                            )
                            if (canReplaceDoc && cleanCover != curCover) {
                                val patch = mutableMapOf<String, Any>("coverUrl" to cleanCover)
                                if (cleanRef.isNotBlank() && (curRef.isBlank() || allowReplaceCover)) {
                                    patch["coverRefererUrl"] = cleanRef
                                }
                                doc.reference.update(patch).await()
                            }
                        }
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    /**
     * Strictly fetches metadata from the exact same source and canonical series URL.
     * Skips MangaDex to honor official API / challenge policy.
     */
    suspend fun backfillManhwaSeriesMetadata(
        manhwa: ManhwaItem,
        sources: List<ManhwaSource>
    ): com.example.data.network.SeriesMetadataEnrichment? {
        val rawUrl = manhwa.sourceUrls.firstOrNull { it.startsWith("http", ignoreCase = true) }
            ?: return null
        val canonicalUrl = MangaRouteParser.parse(rawUrl).canonicalSeriesUrl.ifBlank { rawUrl.trim() }
        val sourceId = manhwa.primarySourceId.ifBlank {
            sources.firstOrNull { s ->
                manhwa.sourceNames.any { it.equals(s.name, ignoreCase = true) }
            }?.id.orEmpty()
        }
        if (sourceId.equals("src_mangadex", ignoreCase = true) || canonicalUrl.contains("mangadex.org", ignoreCase = true)) {
            return null
        }
        val source = sources.firstOrNull { it.id == sourceId }
            ?: DefaultSourcesCatalog.ALL.firstOrNull { it.id == sourceId }?.let { seed ->
                ManhwaSource(
                    id = seed.id,
                    name = seed.name,
                    baseUrl = seed.baseUrl,
                    adapterType = seed.adapter.name,
                    enabled = true
                )
            }
            ?: ManhwaSource(
                id = sourceId.ifBlank { "src_auto" },
                name = manhwa.sourceNames.firstOrNull().orEmpty(),
                baseUrl = canonicalUrl,
                adapterType = AdapterType.AUTO_GENERAL.name,
                enabled = true
            )
        return suspendRunCatching {
            fetcher.enrichSeriesMetadata(source, canonicalUrl)
        }.getOrNull()
    }

    suspend fun fetchSynopsisForManhwa(manhwa: ManhwaItem, sources: List<ManhwaSource>): String {
        val candidateUrl = manhwa.sourceUrls.firstOrNull { it.startsWith("http", ignoreCase = true) }
            ?: if (manhwa.externalId.isNotBlank() && manhwa.primarySourceId.contains("mangadex", true)) {
                "https://mangadex.org/title/${manhwa.externalId}"
            } else ""
        if (candidateUrl.isBlank()) return ""
        val result = suspendRunCatching {
            fetcher.fetchSeriesDraftByUrl(candidateUrl, sources).getOrNull()
        }.getOrNull()
        return cleanSynopsisText(result?.synopsis.orEmpty())
    }

    suspend fun ensureDefaultSourcesPresent(existing: List<ManhwaSource>) {
        if (isGuest) {
            guestLocal.ensureDefaultSourcesPresent(existing)
            return
        }
        val existingByName = existing.associateBy { it.name.lowercase() }
        val existingById = existing.associateBy { it.id }
        DefaultSourcesCatalog.ALL.forEach { seed ->
            val current = existingById[seed.id] ?: existingByName[seed.name.lowercase()]
            if (current == null) {
                upsertSource(
                    sourceId = seed.id,
                    name = seed.name,
                    baseUrl = seed.baseUrl,
                    adapterType = seed.adapter,
                    enabled = seed.defaultEnabled,
                    existingCreatedAtPresent = false
                )
            } else {
                val needsSync = current.adapter() != seed.adapter ||
                    current.baseUrl != seed.baseUrl ||
                    current.name != seed.name
                if (needsSync) {
                    upsertSource(
                        sourceId = current.id,
                        name = seed.name,
                        baseUrl = seed.baseUrl,
                        adapterType = seed.adapter,
                        enabled = current.enabled,
                        existingCreatedAtPresent = true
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

    suspend fun syncSourcesAndMerge(
        sources: List<ManhwaSource>,
        existingLibrary: List<ManhwaItem>,
        query: String = "",
        preferredLang: String = "en",
        selectedSourceIds: Set<String>? = null,
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        pageBySourceId: Map<String, Int> = emptyMap(),
        validateReadableChapters: Boolean = false,
        onProgress: (WaveFetchProgress) -> Unit = {}
    ): Pair<BulkGetSummary, List<DuplicateGroup>> {
        if (isGuest) return guestLocal.syncSourcesAndMerge(
            sources = sources,
            existingLibrary = existingLibrary,
            query = query,
            preferredLang = preferredLang,
            selectedSourceIds = selectedSourceIds,
            targetGenre = targetGenre,
            maxItemsPerSource = maxItemsPerSource,
            pageBySourceId = pageBySourceId,
            validateReadableChapters = validateReadableChapters,
            onProgress = onProgress
        )
        val uid = requireUserId()
        val cloudPort = object : WaveLibraryPort {
            override suspend fun updateSourceSyncStatus(source: ManhwaSource, statusMessage: String) {
                this@HalamanRepository.updateSourceSyncStatus(uid, source.id, statusMessage)
            }

            override suspend fun persistSingleDraft(
                key: String,
                draft: com.example.data.network.FetchedManhwaDraft,
                existing: ManhwaItem?
            ): ManhwaItem {
                val docId = sanitizeDocId(existing?.id ?: "mh_${draft.sourceName}_${draft.externalId.ifBlank { key }}")
                val ref = db.collection("users").document(uid).collection("library").document(docId)
                val resolvedReferer = draft.coverRefererUrl.ifBlank {
                    existing?.coverRefererUrl.orEmpty().ifBlank {
                        MangaRouteParser.pickBestCoverReferer(draft.coverUrl, "", listOf(draft.sourceUrl))
                    }
                }
                val cleanSyn = cleanSynopsisText(draft.synopsis).ifBlank { existing?.synopsis.orEmpty() }.take(4000)
                val cleanCover = draft.coverUrl.ifBlank { existing?.coverUrl.orEmpty() }.take(600)
                val cleanTags = (existing?.rawTags.orEmpty() + draft.rawTags).distinct().take(40)
                val cleanAlts = TitleMatchHelper.mergeAltTitles(draft.title, existing?.altTitles.orEmpty(), draft.altTitles)
                val effUpdated = draft.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
                val effTotalCh = maxOf(existing?.totalChapters ?: 0L, draft.totalChapters.coerceIn(0L, 50000L))
                val effLatest = draft.latestChapterLabel.ifBlank { existing?.latestChapterLabel.orEmpty() }.take(80)
                val effRecent = draft.recentChaptersSummary.ifBlank { existing?.recentChaptersSummary.orEmpty() }.take(400)

                try {
                    if (existing != null) {
                        ref.update(
                            mapOf(
                                "synopsis" to cleanSyn,
                                "coverUrl" to cleanCover,
                                "coverRefererUrl" to resolvedReferer.take(600),
                                "totalChapters" to effTotalCh,
                                "rawTags" to cleanTags,
                                "altTitles" to cleanAlts,
                                "lastUpdatedMillis" to effUpdated,
                                "latestChapterLabel" to effLatest,
                                "recentChaptersSummary" to effRecent,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    } else {
                        val payload = mapOf(
                            "title" to draft.title.take(200),
                            "normalizedKey" to key.take(200),
                            "synopsis" to cleanSyn,
                            "coverUrl" to cleanCover,
                            "coverRefererUrl" to resolvedReferer.take(600),
                            "author" to draft.author.take(120),
                            "status" to draft.status.name,
                            "rating" to draft.rating.coerceIn(0.0, 10.0),
                            "totalChapters" to effTotalCh,
                            "rawTags" to cleanTags,
                            "normalizedGenres" to emptyList<String>(),
                            "altTitles" to cleanAlts,
                            "sourceNames" to listOf(draft.sourceName).take(15),
                            "sourceUrls" to listOf(draft.sourceUrl).filter { it.isNotBlank() }.take(15),
                            "primarySourceId" to draft.sourceId.take(128),
                            "externalId" to draft.externalId.take(200),
                            "favorite" to false,
                            "manualEntry" to false,
                            "lastUpdatedMillis" to effUpdated,
                            "latestChapterLabel" to effLatest,
                            "recentChaptersSummary" to effRecent,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        ref.set(payload).await()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.WRITE, "users/$uid/library")
                    throw e
                }

                return (existing ?: ManhwaItem(id = docId)).copy(
                    id = docId,
                    title = draft.title.take(200),
                    normalizedKey = key.take(200),
                    synopsis = cleanSyn,
                    coverUrl = cleanCover,
                    coverRefererUrl = resolvedReferer.take(600),
                    author = draft.author.ifBlank { existing?.author.orEmpty() }.take(120),
                    status = draft.status.name,
                    rating = maxOf(existing?.rating ?: 0.0, draft.rating.coerceIn(0.0, 10.0)),
                    totalChapters = effTotalCh,
                    rawTags = cleanTags,
                    altTitles = cleanAlts,
                    sourceNames = existing?.sourceNames?.ifEmpty { listOf(draft.sourceName) } ?: listOf(draft.sourceName),
                    sourceUrls = existing?.sourceUrls?.ifEmpty { listOf(draft.sourceUrl).filter { it.isNotBlank() } }
                        ?: listOf(draft.sourceUrl).filter { it.isNotBlank() },
                    primarySourceId = draft.sourceId.take(128),
                    externalId = draft.externalId.ifBlank { existing?.externalId.orEmpty() },
                    lastUpdatedMillis = effUpdated,
                    latestChapterLabel = effLatest,
                    recentChaptersSummary = effRecent
                )
            }

            override suspend fun persistBatchDrafts(
                items: List<Triple<String, com.example.data.network.FetchedManhwaDraft, ManhwaItem?>>
            ): List<ManhwaItem> {
                if (items.isEmpty()) return emptyList()
                val batch = db.batch()
                val resultingItems = ArrayList<ManhwaItem>(items.size)
                items.forEach { (key, draft, existing) ->
                    val docId = sanitizeDocId(existing?.id ?: "mh_${draft.sourceName}_${draft.externalId.ifBlank { key }}")
                    val ref = db.collection("users").document(uid).collection("library").document(docId)
                    val resolvedReferer = draft.coverRefererUrl.ifBlank {
                        existing?.coverRefererUrl.orEmpty().ifBlank {
                            MangaRouteParser.pickBestCoverReferer(draft.coverUrl, "", listOf(draft.sourceUrl))
                        }
                    }
                    val cleanSyn = cleanSynopsisText(draft.synopsis).ifBlank { existing?.synopsis.orEmpty() }.take(4000)
                    val cleanCover = draft.coverUrl.ifBlank { existing?.coverUrl.orEmpty() }.take(600)
                    val cleanTags = (existing?.rawTags.orEmpty() + draft.rawTags).distinct().take(40)
                    val cleanAlts = TitleMatchHelper.mergeAltTitles(draft.title, existing?.altTitles.orEmpty(), draft.altTitles)
                    val effUpdated = draft.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
                    val effTotalCh = maxOf(existing?.totalChapters ?: 0L, draft.totalChapters.coerceIn(0L, 50000L))
                    val effLatest = draft.latestChapterLabel.ifBlank { existing?.latestChapterLabel.orEmpty() }.take(80)
                    val effRecent = draft.recentChaptersSummary.ifBlank { existing?.recentChaptersSummary.orEmpty() }.take(400)

                    if (existing != null) {
                        batch.update(
                            ref,
                            mapOf(
                                "synopsis" to cleanSyn,
                                "coverUrl" to cleanCover,
                                "coverRefererUrl" to resolvedReferer.take(600),
                                "totalChapters" to effTotalCh,
                                "rawTags" to cleanTags,
                                "altTitles" to cleanAlts,
                                "lastUpdatedMillis" to effUpdated,
                                "latestChapterLabel" to effLatest,
                                "recentChaptersSummary" to effRecent,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    } else {
                        val payload = mapOf(
                            "title" to draft.title.take(200),
                            "normalizedKey" to key.take(200),
                            "synopsis" to cleanSyn,
                            "coverUrl" to cleanCover,
                            "coverRefererUrl" to resolvedReferer.take(600),
                            "author" to draft.author.take(120),
                            "status" to draft.status.name,
                            "rating" to draft.rating.coerceIn(0.0, 10.0),
                            "totalChapters" to effTotalCh,
                            "rawTags" to cleanTags,
                            "normalizedGenres" to emptyList<String>(),
                            "altTitles" to cleanAlts,
                            "sourceNames" to listOf(draft.sourceName).take(15),
                            "sourceUrls" to listOf(draft.sourceUrl).filter { it.isNotBlank() }.take(15),
                            "primarySourceId" to draft.sourceId.take(128),
                            "externalId" to draft.externalId.take(200),
                            "favorite" to false,
                            "manualEntry" to false,
                            "lastUpdatedMillis" to effUpdated,
                            "latestChapterLabel" to effLatest,
                            "recentChaptersSummary" to effRecent,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        batch.set(ref, payload)
                    }
                    resultingItems.add(
                        (existing ?: ManhwaItem(id = docId)).copy(
                            id = docId,
                            title = draft.title.take(200),
                            normalizedKey = key.take(200),
                            synopsis = cleanSyn,
                            coverUrl = cleanCover,
                            coverRefererUrl = resolvedReferer.take(600),
                            author = draft.author.ifBlank { existing?.author.orEmpty() }.take(120),
                            status = draft.status.name,
                            rating = maxOf(existing?.rating ?: 0.0, draft.rating.coerceIn(0.0, 10.0)),
                            totalChapters = effTotalCh,
                            rawTags = cleanTags,
                            altTitles = cleanAlts,
                            sourceNames = existing?.sourceNames?.ifEmpty { listOf(draft.sourceName) } ?: listOf(draft.sourceName),
                            sourceUrls = existing?.sourceUrls?.ifEmpty { listOf(draft.sourceUrl).filter { it.isNotBlank() } }
                                ?: listOf(draft.sourceUrl).filter { it.isNotBlank() },
                            primarySourceId = draft.sourceId.take(128),
                            externalId = draft.externalId.ifBlank { existing?.externalId.orEmpty() },
                            lastUpdatedMillis = effUpdated,
                            latestChapterLabel = effLatest,
                            recentChaptersSummary = effRecent
                        )
                    )
                }
                try {
                    batch.commit().await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.WRITE, "users/$uid/library")
                    throw e
                }
                return resultingItems
            }
        }
        return WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = paginationStore,
            libraryPort = cloudPort,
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

    /**
     * Reloads chapter metadata only for already-saved titles matching the chosen scope.
     * Returns pairOf(updatedCount, failedOrEmptyCount).
     */
    suspend fun reloadExistingReadings(
        items: List<ManhwaItem>,
        preferredLang: String = "en"
    ): Pair<Int, Int> {
        if (isGuest) return guestLocal.reloadExistingReadings(items, preferredLang)
        val uid = requireUserId()
        var updated = 0
        var failed = 0
        for (item in items.take(DEFAULT_WAVE_CAPACITY)) {
            val primarySourceUrl = item.sourceUrls.firstOrNull().orEmpty()
            val chapters = suspendRunCatching {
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
            val latest = chapters.firstOrNull()
            val recentSummary = chapters.take(3).joinToString("||") { ch ->
                "${ch.title}::${ch.publishedAtMillis}"
            }
            suspendRunCatching {
                db.collection("users").document(uid).collection("library").document(item.id).update(
                    mapOf(
                        "totalChapters" to maxOf(item.totalChapters, chapters.size.toLong()),
                        "latestChapterLabel" to (latest?.title ?: item.latestChapterLabel).take(80),
                        "recentChaptersSummary" to recentSummary.ifBlank { item.recentChaptersSummary }.take(400),
                        "lastUpdatedMillis" to (latest?.publishedAtMillis?.takeIf { it > 0L } ?: item.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                updated++
            }.onFailure {
                failed++
            }
        }
        return updated to failed
    }

    fun searchAcrossAllDefaultSourcesProgressive(
        sources: List<ManhwaSource>,
        query: String,
        preferredLang: String = "en",
        generationId: Long = 0L
    ): Flow<SmartSearchOutcome> {
        if (isGuest) return guestLocal.searchAcrossAllDefaultSourcesProgressive(sources, query, preferredLang, generationId)
        val searchTargets = curatedBuiltInSources(sources.map(::normalizeLegacySourceInMemory))
        return com.example.data.network.SmartSearchCoordinator.searchProgressive(
            fetcher = fetcher,
            searchTargets = searchTargets,
            query = query,
            preferredLang = preferredLang,
            cacheMap = validSearchCache,
            expandQuery = { q -> aiService.expandManhwaSearchQuery(q).getOrNull() },
            generationId = generationId
        )
    }

    fun detachSmartSearchCalls(generationId: Long): List<okhttp3.Call> =
        if (isGuest) guestLocal.detachSmartSearchCalls(generationId)
        else fetcher.detachSmartSearchCalls(generationId)

    fun cancelSmartSearchCalls() {
        if (isGuest) guestLocal.cancelSmartSearchCalls()
        else fetcher.cancelSmartSearchCalls()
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

    suspend fun enrichSmartSearchCandidate(
        candidate: SmartSearchCandidate,
        sources: List<ManhwaSource>
    ): SmartSearchCandidate {
        val canonicalUrl = com.example.data.network.MangaRouteParser.parse(candidate.sourceUrl)
            .canonicalSeriesUrl.ifBlank { candidate.sourceUrl.trim() }
        val cacheKey = "${candidate.sourceId}|${canonicalUrl.lowercase()}"
        val source = sources.firstOrNull { it.id == candidate.sourceId }
            ?: DefaultSourcesCatalog.ALL.firstOrNull { it.id == candidate.sourceId }?.let { seed ->
                ManhwaSource(
                    id = seed.id,
                    name = seed.name,
                    baseUrl = seed.baseUrl,
                    adapterType = seed.adapter.name,
                    enabled = true
                )
            }
            ?: ManhwaSource(
                id = candidate.sourceId,
                name = candidate.sourceName,
                baseUrl = canonicalUrl,
                adapterType = AdapterType.AUTO_GENERAL.name,
                enabled = true
            )
        val enriched = candidateEnrichmentCache[cacheKey]
            ?: fetcher.enrichSeriesMetadata(source, canonicalUrl).also { result ->
                if (result.coverUrl != null || result.status != null || result.totalChapters != null || result.synopsis != null) {
                    candidateEnrichmentCache[cacheKey] = result
                }
            }
        // Only fill missing/unknown fields from the exact same source + canonical URL
        val nextCover = candidate.coverUrl.ifBlank { enriched.coverUrl.orEmpty() }
        val nextReferer = candidate.coverRefererUrl.ifBlank { enriched.coverRefererUrl.orEmpty() }
        val nextSynopsis = candidate.synopsis.ifBlank { enriched.synopsis.orEmpty() }
        val nextAuthor = candidate.author.ifBlank { enriched.author.orEmpty() }
        val nextStatus = if (candidate.status != ManhwaStatus.UNKNOWN) candidate.status else (enriched.status ?: ManhwaStatus.UNKNOWN)
        val nextTotal = if (candidate.totalChapters > 0L) candidate.totalChapters else (enriched.totalChapters ?: 0L)
        val nextKind = if (candidate.totalChapters > 0L) {
            candidate.chapterCountKind
        } else {
            enriched.chapterCountKind ?: if (nextTotal > 0L) com.example.data.model.ChapterCountKind.REPORTED else com.example.data.model.ChapterCountKind.UNKNOWN
        }
        val nextTags = candidate.rawTags.ifEmpty { enriched.rawTags.orEmpty() }
        val nextAlts = candidate.altTitles.ifEmpty { enriched.altTitles.orEmpty() }
        return candidate.copy(
            coverUrl = nextCover,
            coverRefererUrl = nextReferer,
            synopsis = nextSynopsis,
            author = nextAuthor,
            status = nextStatus,
            totalChapters = nextTotal,
            chapterCountKind = nextKind,
            rawTags = nextTags,
            altTitles = nextAlts,
            isEnriching = false
        )
    }

    suspend fun saveSingleSmartMatch(candidate: SmartSearchCandidate): Result<String> {
        if (isGuest) return guestLocal.saveSingleSmartMatch(candidate)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val docId = sanitizeDocId("mh_${candidate.sourceName}_${candidate.externalId.ifBlank { candidate.normalizedKey }}")
        val ref = db.collection("users").document(uid).collection("library").document(docId)
        return try {
            val existingSnap = ref.get().await()
            val existingItem = if (existingSnap.exists()) {
                existingSnap.toObject(ManhwaItem::class.java)
            } else null
            val mergedAlts = TitleMatchHelper.mergeAltTitles(
                candidate.title,
                existingItem?.altTitles.orEmpty(),
                candidate.altTitles
            )
            val resolvedReferer = candidate.coverRefererUrl.ifBlank {
                existingItem?.coverRefererUrl.orEmpty().ifBlank {
                    MangaRouteParser.pickBestCoverReferer(candidate.coverUrl, "", listOf(candidate.sourceUrl))
                }
            }
            if (existingItem != null) {
                ref.update(
                    mapOf(
                        "title" to candidate.title.take(200),
                        "normalizedKey" to candidate.normalizedKey.take(200),
                        "synopsis" to cleanSynopsisText(candidate.synopsis).ifBlank { existingItem.synopsis }.take(4000),
                        "coverUrl" to candidate.coverUrl.ifBlank { existingItem.coverUrl }.take(600),
                        "coverRefererUrl" to resolvedReferer.take(600),
                        "author" to candidate.author.ifBlank { existingItem.author }.take(120),
                        "status" to candidate.status.name,
                        "rating" to maxOf(existingItem.rating, candidate.rating.coerceIn(0.0, 10.0)),
                        "totalChapters" to maxOf(existingItem.totalChapters, candidate.totalChapters.coerceIn(0L, 50000L)),
                        "rawTags" to (existingItem.rawTags + candidate.rawTags).distinct().take(40),
                        "altTitles" to mergedAlts,
                        "lastUpdatedMillis" to (candidate.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()),
                        "latestChapterLabel" to candidate.latestChapterLabel.ifBlank { existingItem.latestChapterLabel }.take(80),
                        "recentChaptersSummary" to candidate.recentChaptersSummary.ifBlank { existingItem.recentChaptersSummary }.take(400),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val payload = mapOf(
                    "title" to candidate.title.take(200),
                    "normalizedKey" to candidate.normalizedKey.take(200),
                    "synopsis" to cleanSynopsisText(candidate.synopsis).take(4000),
                    "coverUrl" to candidate.coverUrl.take(600),
                    "coverRefererUrl" to resolvedReferer.take(600),
                    "author" to candidate.author.take(120),
                    "status" to candidate.status.name,
                    "rating" to candidate.rating.coerceIn(0.0, 10.0),
                    "totalChapters" to candidate.totalChapters.coerceIn(0L, 50000L),
                    "rawTags" to candidate.rawTags.distinct().take(40),
                    "normalizedGenres" to emptyList<String>(),
                    "altTitles" to mergedAlts,
                    "sourceNames" to listOf(candidate.sourceName).take(15),
                    "sourceUrls" to listOf(candidate.sourceUrl).filter { it.isNotBlank() }.take(15),
                    "primarySourceId" to candidate.sourceId.take(128),
                    "externalId" to candidate.externalId.take(200),
                    "favorite" to false,
                    "manualEntry" to false,
                    "lastUpdatedMillis" to (candidate.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()),
                    "latestChapterLabel" to candidate.latestChapterLabel.take(80),
                    "recentChaptersSummary" to candidate.recentChaptersSummary.take(400),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(payload).await()
            }
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, ref.path)
            Result.failure(e)
        }
    }

    fun createBrowseHandlerRegistry(): com.example.data.browse.SiteBrowseHandlerRegistry =
        com.example.data.browse.SiteBrowseHandlerRegistry(fetcher)

    suspend fun saveBrowseVariant(
        title: String,
        variant: com.example.data.browse.CatalogSourceVariant
    ): Result<String> {
        val normKey = normalizeTitleKey(title).ifBlank { variant.externalId.ifBlank { variant.sourceId } }
        val candidate = SmartSearchCandidate(
            candidateId = "${variant.sourceId}_${variant.externalId.ifBlank { normKey }}",
            title = title.trim().ifBlank { normKey },
            normalizedKey = normKey,
            synopsis = variant.synopsis,
            coverUrl = variant.coverUrl,
            author = variant.author,
            status = variant.status,
            rating = variant.rating,
            totalChapters = variant.totalChapters,
            rawTags = variant.rawTags,
            sourceId = variant.sourceId,
            sourceName = variant.sourceName,
            sourceUrl = variant.canonicalUrl,
            externalId = variant.externalId,
            lastUpdatedMillis = if (variant.hasReliableTimestamp) variant.updatedAtMillis else 0L,
            latestChapterLabel = variant.latestChapter,
            altTitles = variant.altTitles,
            matchScore = 1.0,
            matchKind = MatchKind.EXACT,
            matchLabel = "Jelajah Katalog",
            matchTier = MatchTier.DIRECT,
            coverRefererUrl = variant.coverRefererUrl.ifBlank {
                MangaRouteParser.pickBestCoverReferer(variant.coverUrl, "", listOf(variant.canonicalUrl))
            }
        )
        return saveSingleSmartMatch(candidate)
    }

    suspend fun saveSelectedDuplicateCandidate(candidate: DuplicateCandidate): Result<Unit> {
        if (isGuest) return guestLocal.saveSelectedDuplicateCandidate(candidate)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val docId = sanitizeDocId(
            candidate.existingManhwaId ?: "mh_${candidate.sourceName}_${candidate.externalId.ifBlank { candidate.normalizedKey }}"
        )
        val ref = db.collection("users").document(uid).collection("library").document(docId)
        val resolvedReferer = candidate.coverRefererUrl.ifBlank {
            MangaRouteParser.pickBestCoverReferer(candidate.coverUrl, "", listOf(candidate.sourceUrl))
        }
        return try {
            val payload = mapOf(
                "title" to candidate.title.take(200),
                "normalizedKey" to candidate.normalizedKey.take(200),
                "synopsis" to cleanSynopsisText(candidate.synopsis).take(4000),
                "coverUrl" to candidate.coverUrl.take(600),
                "coverRefererUrl" to resolvedReferer.take(600),
                "author" to candidate.author.take(120),
                "status" to candidate.status.name,
                "rating" to candidate.rating.coerceIn(0.0, 10.0),
                "totalChapters" to candidate.totalChapters.coerceIn(0L, 50000L),
                "rawTags" to candidate.rawTags.distinct().take(40),
                "normalizedGenres" to emptyList<String>(),
                "sourceNames" to listOf(candidate.sourceName).take(15),
                "sourceUrls" to listOf(candidate.sourceUrl).filter { it.isNotBlank() }.take(15),
                "primarySourceId" to candidate.sourceId.take(128),
                "externalId" to candidate.externalId.take(200),
                "favorite" to false,
                "manualEntry" to false,
                "lastUpdatedMillis" to (candidate.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()),
                "latestChapterLabel" to candidate.latestChapterLabel.take(80),
                "recentChaptersSummary" to candidate.recentChaptersSummary.take(400),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (candidate.existingManhwaId != null) {
                ref.update(payload - "createdAt" - "favorite" - "normalizedGenres").await()
            } else {
                ref.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun markDuplicateCandidatesResolution(
        selectedByGroup: Map<String, DuplicateCandidate>,
        allGroups: List<DuplicateGroup>,
        markRejectedOnDismiss: Boolean,
        targetGenre: String = ""
    ) {
        val genreNorm = CursorPairKey.normalizeGenre(targetGenre)
        val records = mutableListOf<SourceCandidateRecord>()
        allGroups.forEach { group ->
            val picked = selectedByGroup[group.normalizedKey]
            group.candidates.forEach { cand ->
                if (cand.existingManhwaId != null) return@forEach
                val pairKey = CursorPairKey.encode(cand.sourceId, targetGenre)
                val candIdentity = cand.externalId.ifBlank { cand.sourceUrl.ifBlank { cand.normalizedKey } }
                val candKey = "${pairKey}::${candIdentity.lowercase()}"
                val nextState = when {
                    picked != null && picked.candidateId == cand.candidateId -> CandidateProcessingState.ACCEPTED
                    picked != null -> CandidateProcessingState.REJECTED
                    markRejectedOnDismiss -> CandidateProcessingState.REJECTED
                    else -> CandidateProcessingState.PENDING_REVIEW
                }
                records.add(
                    SourceCandidateRecord(
                        candidateKey = candKey,
                        sourceId = cand.sourceId,
                        genreKey = genreNorm,
                        normalizedTitleKey = cand.normalizedKey,
                        state = nextState
                    )
                )
            }
        }
        if (records.isNotEmpty()) {
            paginationStore.upsertCandidateStates(records)
        }
    }

    suspend fun updateChapterAccessState(
        manhwaId: String,
        chapter: ChapterSummary,
        accessState: ChapterAccessState,
        coinPrice: Int = chapter.coinPrice,
        unlockAtMillis: Long = chapter.unlockAtMillis,
        lockReason: String = chapter.lockReason
    ) {
        val effectiveLocked = accessState == ChapterAccessState.PAID || accessState == ChapterAccessState.UPCOMING
        suspendRunCatching {
            offlineDao.updateChapterAccessState(
                manhwaId = manhwaId,
                chapterId = chapter.id,
                sourceId = "",
                accessState = accessState.name,
                isLocked = effectiveLocked,
                coinPrice = if (accessState == ChapterAccessState.FREE) 0 else coinPrice,
                unlockAtMillis = if (accessState == ChapterAccessState.FREE) 0L else unlockAtMillis,
                lockReason = if (accessState == ChapterAccessState.FREE) "" else lockReason
            )
        }
    }

    // --- AI Genre Normalization & Recommendations ---

    suspend fun runAiGenreNormalization(library: List<ManhwaItem>, isEn: Boolean = true): Result<Int> {
        if (isGuest) return guestLocal.runAiGenreNormalization(library)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val targets = library.take(25).map {
            GenreNormalizationInput(
                manhwaId = it.id,
                title = it.title,
                synopsis = it.synopsis,
                rawTags = it.rawTags
            )
        }
        if (targets.isEmpty()) {
            return Result.failure(
                IllegalStateException(
                    if (isEn) "Catalog is still empty. Sync sources or add a manhwa first."
                    else "Katalog masih kosong. Sinkronkan sumber atau tambah manhwa dulu."
                )
            )
        }
        val aiResult = aiService.normalizeGenres(targets)
        val mapped = aiResult.getOrElse { return Result.failure(it) }
        var updated = 0
        for (res in mapped) {
            try {
                db.collection("users").document(uid).collection("library").document(res.manhwaId)
                    .update(
                        mapOf(
                            "normalizedGenres" to res.normalizedGenres.take(20),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                updated++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, "users/$uid/library/${res.manhwaId}")
            }
        }
        grantBadgeAndXp(uid, badgeId = "genre_master", bonusXp = 200)
        return Result.success(updated)
    }

    suspend fun runAiRecommendations(
        library: List<ManhwaItem>,
        progressList: List<ReadingProgress>
    ): Result<List<AiRecommendationDraft>> {
        if (isGuest) return guestLocal.runAiRecommendations(library, progressList)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val favs = library.filter { it.favorite }.map { it.title }
        val aiResult = aiService.generateRecommendations(library, progressList, favs)
        val drafts = aiResult.getOrElse { return Result.failure(it) }
        try {
            val col = db.collection("users").document(uid).collection("recommendations")
            val oldDocs = col.get().await()
            for (d in oldDocs.documents) d.reference.delete().await()
            val libById = library.associateBy { it.id }
            drafts.forEachIndexed { idx, draft ->
                val recId = sanitizeDocId("rec_${idx}_${draft.manhwaId}")
                val matched = libById[draft.manhwaId]
                val resolvedReferer = matched?.let {
                    MangaRouteParser.pickBestCoverReferer(draft.coverUrl, it.coverRefererUrl, it.sourceUrls)
                }.orEmpty()
                col.document(recId).set(
                    mapOf(
                        "manhwaId" to draft.manhwaId.take(128),
                        "title" to draft.title.take(200),
                        "coverUrl" to draft.coverUrl.take(600),
                        "coverRefererUrl" to resolvedReferer.take(600),
                        "matchScore" to draft.matchScore.toLong().coerceIn(0L, 100L),
                        "reason" to draft.reason.take(400),
                        "suggestedGenres" to draft.suggestedGenres.take(10),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/$uid/recommendations")
            return Result.failure(e)
        }
        return Result.success(drafts)
    }

    // --- Bookmarks CRUD (Page & Title) ---

    suspend fun addPageBookmark(
        manhwa: ManhwaItem,
        chapterId: String,
        chapterNumber: Double,
        pageNumber: Int,
        note: String
    ): Result<Unit> {
        if (isGuest) return guestLocal.addPageBookmark(manhwa, chapterId, chapterNumber, pageNumber, note)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val docId = sanitizeDocId("pg_${manhwa.id}_${chapterId}_$pageNumber")
        val ref = db.collection("users").document(uid).collection("bookmarks").document(docId)
        val resolvedReferer = MangaRouteParser.pickBestCoverReferer(
            manhwa.coverUrl, manhwa.coverRefererUrl, manhwa.sourceUrls
        )
        return try {
            ref.set(
                mapOf(
                    "manhwaId" to manhwa.id.take(128),
                    "manhwaTitle" to manhwa.title.take(200),
                    "coverUrl" to manhwa.coverUrl.take(600),
                    "coverRefererUrl" to resolvedReferer.take(600),
                    "bookmarkType" to BookmarkType.PAGE.name,
                    "chapterId" to chapterId.take(200),
                    "chapterNumber" to chapterNumber.coerceAtLeast(0.0),
                    "pageNumber" to pageNumber.toLong().coerceAtLeast(0L),
                    "note" to note.trim().take(500),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun deleteBookmark(bookmarkId: String): Result<Unit> {
        if (isGuest) return guestLocal.deleteBookmark(bookmarkId)
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("users").document(uid).collection("bookmarks").document(bookmarkId)
        return try {
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, ref.path)
            Result.failure(e)
        }
    }

    // --- Chapters, Offline Caching & Auto-Resume ---

    data class CachedChapterSnapshot(
        val chapters: List<ChapterSummary>,
        val cachedAtMillis: Long,
        val meta: ChapterCacheMetaEntity? = null
    )

    private fun resolveSourceIdentity(manhwa: ManhwaItem): Pair<String, String> {
        val primaryUrl = manhwa.sourceUrls.firstOrNull { it.startsWith("http", ignoreCase = true) }.orEmpty()
        val canonicalSeriesUrl = if (primaryUrl.isNotBlank()) {
            MangaRouteParser.parse(primaryUrl).canonicalSeriesUrl.ifBlank { primaryUrl.trimEnd('/') }
        } else ""
        val sourceId = manhwa.primarySourceId.trim().ifBlank {
            manhwa.sourceNames.firstOrNull()?.trim().orEmpty()
        }
        return sourceId to canonicalSeriesUrl
    }

    internal fun shouldRefreshCachedChapters(
        meta: ChapterCacheMetaEntity?,
        cachedRows: List<CachedChapterEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (cachedRows.isEmpty()) return true
        if (meta == null) return true
        if (meta.parserVersion < CURRENT_CHAPTER_PARSER_VERSION) return true
        if (meta.lastFetchState == SourceFetchState.PARTIAL.name || meta.lastRefreshFailed || meta.needsWebViewFallback) {
            val refTs = meta.lastSuccessAtMillis ?: (cachedRows.maxOfOrNull { it.cachedAtMillis } ?: 0L)
            return (nowMs - refTs) > PARTIAL_CACHE_TTL_MS
        }
        val lastOk = meta.lastSuccessAtMillis ?: return true
        return (nowMs - lastOk) > CHAPTER_CACHE_TTL_MS
    }

    suspend fun getCachedChaptersSnapshot(manhwa: ManhwaItem): CachedChapterSnapshot {
        val offlineKeys = suspendRunCatching {
            offlineDao.observeOfflineForManhwa(manhwa.id).first().map { it.chapterId }.toSet()
        }.getOrDefault(emptySet())
        val (sourceId, canonicalSeriesUrl) = resolveSourceIdentity(manhwa)
        val scopedRows = suspendRunCatching {
            offlineDao.getCachedChaptersForSource(manhwa.id, sourceId, canonicalSeriesUrl)
        }.getOrDefault(emptyList())
        val cachedRows = scopedRows.ifEmpty {
            suspendRunCatching { offlineDao.getCachedChaptersForManhwa(manhwa.id) }.getOrDefault(emptyList())
        }
        val meta = suspendRunCatching {
            offlineDao.getChapterCacheMeta(manhwa.id, sourceId, canonicalSeriesUrl)
        }.getOrNull()
        if (cachedRows.isEmpty()) return CachedChapterSnapshot(emptyList(), 0L, meta)
        val latestCachedAt = meta?.lastSuccessAtMillis
            ?: cachedRows.maxOfOrNull { it.cachedAtMillis }
            ?: 0L
        return CachedChapterSnapshot(
            chapters = cachedRows.map { it.toDomain(offlineSaved = it.chapterId in offlineKeys) },
            cachedAtMillis = latestCachedAt,
            meta = meta
        )
    }

    suspend fun isCachedChaptersFresh(manhwa: ManhwaItem): Boolean {
        val (sourceId, canonicalSeriesUrl) = resolveSourceIdentity(manhwa)
        val scopedRows = suspendRunCatching {
            offlineDao.getCachedChaptersForSource(manhwa.id, sourceId, canonicalSeriesUrl)
        }.getOrDefault(emptyList())
        val cachedRows = scopedRows.ifEmpty {
            suspendRunCatching { offlineDao.getCachedChaptersForManhwa(manhwa.id) }.getOrDefault(emptyList())
        }
        val meta = suspendRunCatching {
            offlineDao.getChapterCacheMeta(manhwa.id, sourceId, canonicalSeriesUrl)
        }.getOrNull()
        return !shouldRefreshCachedChapters(meta, cachedRows)
    }

    suspend fun getCachedChaptersForManhwa(manhwaId: String): Pair<List<ChapterSummary>, Long> {
        val offlineKeys = suspendRunCatching {
            offlineDao.observeOfflineForManhwa(manhwaId).first().map { it.chapterId }.toSet()
        }.getOrDefault(emptySet())
        val cachedRows = suspendRunCatching {
            offlineDao.getCachedChaptersForManhwa(manhwaId)
        }.getOrDefault(emptyList())
        if (cachedRows.isEmpty()) return emptyList<ChapterSummary>() to 0L
        val latestCachedAt = cachedRows.maxOfOrNull { it.cachedAtMillis } ?: 0L
        return cachedRows.map { it.toDomain(offlineSaved = it.chapterId in offlineKeys) } to latestCachedAt
    }

    suspend fun loadChaptersForManhwa(
        manhwa: ManhwaItem,
        preferredLanguage: String = "en",
        forceRefresh: Boolean = false
    ): List<ChapterSummary> =
        loadChaptersForManhwaDetailed(
            manhwa = manhwa,
            preferredLanguage = preferredLanguage,
            forceRefresh = forceRefresh
        ).chapters

    suspend fun loadChaptersForManhwaDetailed(
        manhwa: ManhwaItem,
        preferredLanguage: String = "en",
        forceRefresh: Boolean = false
    ): ChapterFetchOutcome {
        val isEn = !preferredLanguage.equals("id", ignoreCase = true)
        val nowMs = System.currentTimeMillis()
        val offlineKeys = suspendRunCatching {
            offlineDao.observeOfflineForManhwa(manhwa.id).first().map { it.chapterId }.toSet()
        }.getOrDefault(emptySet())

        val (sourceId, canonicalSeriesUrl) = resolveSourceIdentity(manhwa)
        val scopedCachedRows = suspendRunCatching {
            offlineDao.getCachedChaptersForSource(manhwa.id, sourceId, canonicalSeriesUrl)
        }.getOrDefault(emptyList())
        val existingCachedRows = scopedCachedRows.ifEmpty {
            suspendRunCatching { offlineDao.getCachedChaptersForManhwa(manhwa.id) }.getOrDefault(emptyList())
        }
        val existingMeta = suspendRunCatching {
            offlineDao.getChapterCacheMeta(manhwa.id, sourceId, canonicalSeriesUrl)
        }.getOrNull()

        if (!forceRefresh && existingCachedRows.isNotEmpty() &&
            !shouldRefreshCachedChapters(existingMeta, existingCachedRows, nowMs)
        ) {
            return ChapterFetchOutcome(
                chapters = existingCachedRows.map { it.toDomain(offlineSaved = it.chapterId in offlineKeys) },
                fetchState = SourceFetchState.SUCCESS,
                knownTotalChapters = existingMeta?.knownTotalChapters,
                isConfirmedComplete = existingMeta?.isConfirmedComplete ?: true,
                canonicalSeriesUrl = canonicalSeriesUrl
            )
        }

        val primarySourceUrl = manhwa.sourceUrls.firstOrNull().orEmpty()
        val liveOutcome = when {
            manhwa.sourceNames.any { it.contains("MangaDex", ignoreCase = true) } && manhwa.externalId.isNotBlank() -> {
                val mdChapters = fetcher.fetchMangaDexChapters(
                    manhwaId = manhwa.id,
                    externalId = manhwa.externalId,
                    sourceName = manhwa.sourceNames.firstOrNull() ?: "MangaDex API",
                    preferredLanguage = preferredLanguage,
                    seriesCoverUrl = manhwa.coverUrl
                )
                ChapterFetchOutcome(
                    chapters = mdChapters,
                    fetchState = if (mdChapters.isNotEmpty()) SourceFetchState.SUCCESS else SourceFetchState.EMPTY,
                    knownTotalChapters = mdChapters.size.toLong().takeIf { it > 0 },
                    isConfirmedComplete = mdChapters.isNotEmpty(),
                    canonicalSeriesUrl = canonicalSeriesUrl,
                    errorMessage = if (mdChapters.isEmpty()) {
                        if (isEn) "MangaDex chapter list not found." else "Daftar bab MangaDex tidak ditemukan."
                    } else ""
                )
            }
            primarySourceUrl.startsWith("http", ignoreCase = true) ->
                fetcher.fetchGenericWebsiteChaptersDetailed(
                    manhwaId = manhwa.id,
                    seriesUrl = primarySourceUrl,
                    sourceName = manhwa.sourceNames.firstOrNull() ?: "LuciHub",
                    preferredLanguage = preferredLanguage,
                    seriesCoverUrl = manhwa.coverUrl,
                    externalId = manhwa.externalId,
                    expectedTotalChapters = manhwa.totalChapters
                )
            else -> ChapterFetchOutcome(
                chapters = emptyList(),
                fetchState = SourceFetchState.EMPTY,
                canonicalSeriesUrl = canonicalSeriesUrl
            )
        }

        val resolvedCanonicalUrl = liveOutcome.canonicalSeriesUrl.ifBlank { canonicalSeriesUrl }
        val liveChapters = liveOutcome.chapters

        if (liveChapters.isNotEmpty()) {
            val (lockedChapters, freeChapters) = liveChapters.partition { it.isLocked }
            val visibleMap = linkedMapOf<Double, ChapterSummary>()
            freeChapters.forEach { visibleMap[it.number] = it }
            lockedChapters.forEach { locked ->
                if (!visibleMap.containsKey(locked.number)) {
                    visibleMap[locked.number] = locked
                }
            }

            // Track paid/early-access chapters in pending_unlock_chapters so we re-verify and flip
            // them from "Berbayar" -> "Gratis" once the site unlocks them (still kept visible!).
            val pendingToSave = lockedChapters.map { ch ->
                val chNumStr = if (ch.number % 1.0 == 0.0) ch.number.toInt().toString() else ch.number.toString()
                PendingUnlockChapterEntity(
                    chapterKey = "${manhwa.id}__${chNumStr}",
                    manhwaId = manhwa.id,
                    chapterNumber = ch.number,
                    externalUrl = ch.externalUrl,
                    sourceName = ch.sourceName,
                    unlockAtMillis = ch.unlockAtMillis,
                    lastCheckedAtMillis = nowMs
                )
            }
            if (pendingToSave.isNotEmpty()) {
                suspendRunCatching { offlineDao.upsertPendingUnlockChapters(pendingToSave) }
            }

            // Re-verify any previously paid chapters that are now free on the source or due for unlock
            val storedPending = suspendRunCatching { offlineDao.getPendingUnlockChapters(manhwa.id) }.getOrDefault(emptyList())
            for (pending in storedPending) {
                val alreadyListedFree = freeChapters.any { kotlin.math.abs(it.number - pending.chapterNumber) < 0.001 }
                if (alreadyListedFree) {
                    suspendRunCatching { offlineDao.deletePendingUnlockChapter(pending.chapterKey) }
                    continue
                }
                val isDueBySchedule = pending.unlockAtMillis > 0L && nowMs >= pending.unlockAtMillis
                val isStillLockedThisFetch = lockedChapters.any { kotlin.math.abs(it.number - pending.chapterNumber) < 0.001 }
                if (!isStillLockedThisFetch || isDueBySchedule) {
                    val verifyUrl = pending.externalUrl.takeIf { it.startsWith("http", ignoreCase = true) }
                    if (verifyUrl != null) {
                        val verifyRes = suspendRunCatching {
                            fetcher.fetchGenericChapterPagesDetailed(verifyUrl, seriesCoverUrl = manhwa.coverUrl)
                        }.getOrNull()
                        if (verifyRes != null && verifyRes.status == ChapterAccessStatus.OK && verifyRes.pages.isNotEmpty()) {
                            suspendRunCatching { offlineDao.deletePendingUnlockChapter(pending.chapterKey) }
                            val chNumStr = if (pending.chapterNumber % 1.0 == 0.0) {
                                pending.chapterNumber.toInt().toString()
                            } else {
                                pending.chapterNumber.toString()
                            }
                            val existing = visibleMap[pending.chapterNumber]
                            visibleMap[pending.chapterNumber] = existing?.copy(
                                pageCount = verifyRes.pages.size,
                                isLocked = false,
                                coinPrice = 0,
                                unlockAtMillis = 0L,
                                lockReason = "",
                                accessState = ChapterAccessState.FREE
                            ) ?: ChapterSummary(
                                id = "unlocked_${manhwa.id}_$chNumStr".replace(".", "_"),
                                manhwaId = manhwa.id,
                                number = pending.chapterNumber,
                                title = if (preferredLanguage == "en") "Chapter $chNumStr" else "Bab $chNumStr",
                                sourceName = pending.sourceName,
                                externalUrl = verifyUrl,
                                pageCount = verifyRes.pages.size,
                                languageCode = preferredLanguage,
                                publishedAtMillis = nowMs,
                                thumbnailUrl = manhwa.coverUrl,
                                isLocked = false,
                                accessState = ChapterAccessState.FREE
                            )
                        } else {
                            suspendRunCatching {
                                offlineDao.upsertPendingUnlockChapters(
                                    listOf(pending.copy(lastCheckedAtMillis = nowMs))
                                )
                            }
                        }
                    }
                }
            }

            val resolved = visibleMap.values
                .sortedByDescending { it.number }
                .map { it.copy(offlineSaved = it.id in offlineKeys) }

            val preserveRicherExisting = liveOutcome.fetchState == SourceFetchState.PARTIAL &&
                existingCachedRows.size > resolved.size

            suspendRunCatching {
                if (!preserveRicherExisting) {
                    if (scopedCachedRows.isEmpty()) {
                        offlineDao.deleteCachedChaptersForSource(manhwa.id, "", "")
                    }
                    offlineDao.deleteCachedChaptersForSource(manhwa.id, sourceId, resolvedCanonicalUrl)
                    offlineDao.upsertCachedChapters(
                        resolved.map {
                            CachedChapterEntity.fromDomain(
                                ch = it,
                                cachedAtMillis = nowMs,
                                sourceId = sourceId,
                                canonicalSeriesUrl = resolvedCanonicalUrl
                            )
                        }
                    )
                }
                val isValidatedHealthy = liveOutcome.fetchState == SourceFetchState.SUCCESS
                offlineDao.upsertChapterCacheMeta(
                    ChapterCacheMetaEntity(
                        manhwaId = manhwa.id,
                        sourceId = sourceId,
                        canonicalSeriesUrl = resolvedCanonicalUrl,
                        lastSuccessAtMillis = if (isValidatedHealthy) nowMs else existingMeta?.lastSuccessAtMillis,
                        knownTotalChapters = liveOutcome.knownTotalChapters ?: existingMeta?.knownTotalChapters,
                        isConfirmedComplete = if (preserveRicherExisting) {
                            existingMeta?.isConfirmedComplete ?: false
                        } else {
                            liveOutcome.isConfirmedComplete
                        },
                        lastFetchState = liveOutcome.fetchState.name,
                        needsWebViewFallback = liveOutcome.needsWebViewFallback,
                        lastRefreshFailed = false,
                        parserVersion = if (!preserveRicherExisting && isValidatedHealthy) {
                            CURRENT_CHAPTER_PARSER_VERSION
                        } else {
                            existingMeta?.parserVersion ?: 0
                        }
                    )
                )
            }

            val displayed = if (preserveRicherExisting) {
                existingCachedRows.map { it.toDomain(offlineSaved = it.chapterId in offlineKeys) }
            } else {
                resolved
            }
            return liveOutcome.copy(
                chapters = displayed,
                canonicalSeriesUrl = resolvedCanonicalUrl
            )
        }

        // Record failure/empty metadata WITHOUT overwriting healthy cached chapters or bumping lastSuccessAtMillis
        suspendRunCatching {
            offlineDao.upsertChapterCacheMeta(
                ChapterCacheMetaEntity(
                    manhwaId = manhwa.id,
                    sourceId = sourceId,
                    canonicalSeriesUrl = resolvedCanonicalUrl,
                    lastSuccessAtMillis = existingMeta?.lastSuccessAtMillis,
                    knownTotalChapters = liveOutcome.knownTotalChapters ?: existingMeta?.knownTotalChapters,
                    isConfirmedComplete = existingMeta?.isConfirmedComplete ?: false,
                    lastFetchState = liveOutcome.fetchState.name,
                    needsWebViewFallback = liveOutcome.needsWebViewFallback,
                    lastRefreshFailed = liveOutcome.fetchState != SourceFetchState.EMPTY,
                    parserVersion = existingMeta?.parserVersion ?: 0
                )
            )
        }

        // Preserve previously cached real chapters if a refresh returned empty/failed.
        if (existingCachedRows.isNotEmpty()) {
            return liveOutcome.copy(
                chapters = existingCachedRows.map { it.toDomain(offlineSaved = it.chapterId in offlineKeys) },
                canonicalSeriesUrl = resolvedCanonicalUrl
            )
        }

        // Only synthesize fallback chapter placeholders for manual offline-only entries with no HTTP URL.
        if (!primarySourceUrl.startsWith("http", ignoreCase = true) && manhwa.manualEntry && manhwa.totalChapters > 0) {
            val count = manhwa.totalChapters.toInt().coerceIn(1, 100)
            val sourceLabel = manhwa.sourceNames.firstOrNull() ?: "LuciHub"
            val baseTs = manhwa.effectiveUpdatedMillis().takeIf { it > 0L } ?: System.currentTimeMillis()
            val manualChapters = (1..count).map { num ->
                val chId = "ch_${manhwa.id}_$num"
                ChapterSummary(
                    id = chId,
                    manhwaId = manhwa.id,
                    number = num.toDouble(),
                    title = if (preferredLanguage == "en") "Chapter $num" else "Bab $num",
                    sourceName = sourceLabel,
                    externalUrl = primarySourceUrl,
                    pageCount = 0,
                    offlineSaved = chId in offlineKeys,
                    languageCode = preferredLanguage,
                    publishedAtMillis = baseTs - ((count - num) * 86_400_000L * 2L),
                    thumbnailUrl = manhwa.coverUrl
                )
            }.reversed()
            return liveOutcome.copy(chapters = manualChapters, fetchState = SourceFetchState.SUCCESS)
        }

        return liveOutcome.copy(chapters = emptyList(), canonicalSeriesUrl = resolvedCanonicalUrl)
    }

    suspend fun loadChapterPages(
        manhwa: ManhwaItem,
        chapter: ChapterSummary,
        forceRefresh: Boolean = false,
        preferredLang: String = "en"
    ): List<ChapterPage> =
        loadChapterPagesDetailed(manhwa, chapter, forceRefresh = forceRefresh, preferredLang = preferredLang).pages

    suspend fun loadChapterPagesDetailed(
        manhwa: ManhwaItem,
        chapter: ChapterSummary,
        forceRefresh: Boolean = false,
        preferredLang: String = "en"
    ): ChapterPagesResult {
        val isEn = !preferredLang.equals("id", ignoreCase = true)
        val key = "${manhwa.id}__${chapter.id}"
        val offlineSaved = offlineDao.getChapterByKey(key)
        if (offlineSaved != null && offlineSaved.pagesPayload.isNotBlank()) {
            val parts = offlineSaved.pagesPayload.split(PAGE_DELIMITER).filter { it.isNotBlank() }
            val pages = parts.mapIndexed { idx, value ->
                if (value.startsWith("http") || value.startsWith("file://")) ChapterPage(idx, imageUrl = value)
                else ChapterPage(idx, textParagraph = value)
            }
            if (OfflineMediaStore.allLocalFilesPresent(pages)) {
                return ChapterPagesResult(pages = pages, status = ChapterAccessStatus.OK)
            } else {
                // Local media files were missing (e.g. after Auto Backup restore without offline_chapters/).
                // Reconcile the stale DB record cleanly and ask the user to re-download.
                suspendRunCatching { offlineDao.deleteChapterByKey(key) }
                return ChapterPagesResult(
                    pages = emptyList(),
                    status = ChapterAccessStatus.EMPTY,
                    message = if (isEn) {
                        "Offline images are missing on this device. Please download this chapter again."
                    } else {
                        "Gambar offline tidak ditemukan di perangkat ini. Silakan unduh ulang bab ini."
                    }
                )
            }
        }

        val sourceId = manhwa.primarySourceId.trim().ifBlank {
            chapter.sourceName.trim().ifBlank { manhwa.sourceNames.firstOrNull()?.trim().orEmpty() }
        }
        val canonicalChapterUrl = if (chapter.externalUrl.startsWith("http", ignoreCase = true)) {
            MangaRouteParser.parse(chapter.externalUrl).canonicalChapterUrl
                .ifBlank { chapter.externalUrl.trimEnd('/') }
        } else ""

        if (!forceRefresh) {
            val manifest = suspendRunCatching {
                offlineDao.getCachedChapterPages(manhwa.id, sourceId, canonicalChapterUrl, chapter.id)
                    ?: offlineDao.getLegacyCachedChapterPages(manhwa.id, chapter.id)?.takeIf {
                        it.canonicalChapterUrl.isBlank() || it.canonicalChapterUrl == canonicalChapterUrl
                    }
            }.getOrNull()
            if (manifest != null && manifest.pagesPayload.isNotBlank()) {
                val parts = manifest.pagesPayload.split(PAGE_DELIMITER).filter { it.isNotBlank() }
                if (parts.isNotEmpty()) {
                    val pages = parts.mapIndexed { idx, value ->
                        if (value.startsWith("http")) ChapterPage(idx, imageUrl = value)
                        else ChapterPage(idx, textParagraph = value)
                    }
                    return ChapterPagesResult(pages = pages, status = ChapterAccessStatus.OK)
                }
            }
        }

        val isMangaDexExternalRedirect =
            chapter.accessState == ChapterAccessState.EXTERNAL || (
                chapter.sourceName.contains("MangaDex", ignoreCase = true) &&
                    chapter.externalUrl.startsWith("http", ignoreCase = true) &&
                    !chapter.externalUrl.contains("mangadex.org", ignoreCase = true) &&
                    chapter.coinPrice <= 0 &&
                    chapter.unlockAtMillis <= System.currentTimeMillis()
                )

        if (isMangaDexExternalRedirect) {
            return ChapterPagesResult(
                pages = emptyList(),
                status = ChapterAccessStatus.EMPTY,
                message = if (isEn) {
                    "This chapter redirects to an external official site. Use WebView Mode to read."
                } else {
                    "Bab ini dialihkan ke situs resmi eksternal. Gunakan Mode WebView untuk membaca."
                }
            )
        }

        if (chapter.isLocked) {
            return ChapterPagesResult(
                pages = emptyList(),
                status = ChapterAccessStatus.PAYWALLED,
                coinPrice = chapter.coinPrice,
                unlockAtMillis = chapter.unlockAtMillis,
                message = chapter.lockReason.ifBlank {
                    if (isEn) "This chapter is paid or locked on the source site."
                    else "Bab ini berbayar atau terkunci di situs sumber."
                }
            )
        }

        val liveResult = if (chapter.externalUrl.contains("mangadex.org", ignoreCase = true)) {
            val livePages = fetcher.fetchMangaDexChapterPages(chapter.id)
            if (livePages.isNotEmpty()) {
                ChapterPagesResult(pages = livePages, status = ChapterAccessStatus.OK)
            } else {
                ChapterPagesResult(
                    pages = emptyList(),
                    status = ChapterAccessStatus.EMPTY,
                    message = if (isEn) {
                        "MangaDex panels unavailable. Try WebView Mode or pick another scanlation group."
                    } else {
                        "Panel MangaDex tidak tersedia. Coba Mode WebView atau pilih grup rilis lain."
                    }
                )
            }
        } else if (chapter.sourceName.contains("MangaDex", ignoreCase = true) &&
            chapter.externalUrl.startsWith("http", ignoreCase = true)
        ) {
            ChapterPagesResult(
                pages = emptyList(),
                status = ChapterAccessStatus.EMPTY,
                message = if (isEn) {
                    "This chapter redirects to an external official site. Use WebView Mode to read."
                } else {
                    "Bab ini dialihkan ke situs resmi eksternal. Gunakan Mode WebView untuk membaca."
                }
            )
        } else if (chapter.externalUrl.startsWith("http", ignoreCase = true)) {
            fetcher.fetchGenericChapterPagesDetailed(
                chapterUrl = chapter.externalUrl,
                seriesCoverUrl = manhwa.coverUrl
            )
        } else {
            // Do NOT generate fake novel paragraphs for manhwa titles; return empty so ReaderScreen
            // displays an honest comic-image unavailable state with a direct "Open in Browser" button.
            ChapterPagesResult(
                pages = emptyList(),
                status = ChapterAccessStatus.EMPTY,
                message = if (isEn) "Chapter image panels unavailable." else "Panel gambar bab tidak tersedia."
            )
        }

        if (liveResult.status == ChapterAccessStatus.OK && liveResult.pages.isNotEmpty()) {
            val payload = liveResult.pages
                .mapNotNull { it.imageUrl ?: it.textParagraph }
                .filter { it.isNotBlank() }
                .joinToString(PAGE_DELIMITER)
            if (payload.isNotBlank()) {
                suspendRunCatching {
                    offlineDao.upsertCachedChapterPages(
                        CachedChapterPagesEntity(
                            manhwaId = manhwa.id,
                            sourceId = sourceId,
                            canonicalChapterUrl = canonicalChapterUrl,
                            chapterId = chapter.id,
                            pagesPayload = payload,
                            cachedAtMillis = System.currentTimeMillis()
                        )
                    )
                    offlineDao.pruneOldCachedChapterPages(keepCount = 80)
                }
            }
        }

        return liveResult
    }

    /**
     * Runs a live 3-stage front-end diagnostic probe (Catalog -> Chapters -> Chapter Panels)
     * for any of the configured scanlation sources so users can verify source health directly.
     */
    suspend fun runLiveSourceDiagnostic(
        source: ManhwaSource,
        preferredLang: String = "en"
    ): SourceDiagnosticProbeResult {
        val isEn = !preferredLang.equals("id", ignoreCase = true)
        val catRes = fetcher.fetchFromSource(
            source = source,
            query = "",
            preferredLang = preferredLang,
            maxItemsPerSource = 5
        )
        val firstDraft = catRes.items.firstOrNull()
        val catalogOk = catRes.success && firstDraft != null
        val catalogNote = when {
            catalogOk -> if (isEn) "${catRes.items.size} valid titles found." else "${catRes.items.size} judul valid ditemukan."
            catRes.httpCode == 403 || catRes.httpCode == 503 || catRes.statusMessage.contains("cloudflare", true) ->
                if (isEn) "WebView / Cloudflare verification required." else "Perlu verifikasi WebView / Cloudflare."
            !catRes.success -> catRes.statusMessage.ifBlank {
                if (isEn) "Failed to fetch catalog." else "Gagal mengambil katalog."
            }
            else -> if (isEn) "Catalog is empty." else "Katalog kosong."
        }
        val traceParts = mutableListOf<String>()
        if (catRes.httpCode > 0) traceParts.add(if (isEn) "Catalog HTTP ${catRes.httpCode}" else "Katalog HTTP ${catRes.httpCode}")
        if (catRes.endpointUrl.isNotBlank()) traceParts.add(catRes.endpointUrl.take(64))

        if (firstDraft == null) {
            return SourceDiagnosticProbeResult(
                sourceId = source.id,
                sourceName = source.name,
                inProgress = false,
                catalogOk = false,
                catalogCount = catRes.items.size,
                catalogNote = catalogNote,
                chaptersOk = false,
                chaptersNote = if (isEn) "Skipped because catalog is unavailable." else "Dilewati karena katalog belum tersedia.",
                pagesOk = false,
                accessStatus = if (catRes.httpCode == 403 || catRes.httpCode == 503) {
                    ChapterAccessStatus.BLOCKED
                } else {
                    ChapterAccessStatus.EMPTY
                },
                testedChapterUrl = source.baseUrl,
                pagesNote = if (isEn) "Complete source verification first." else "Selesaikan verifikasi sumber terlebih dahulu.",
                technicalTrace = traceParts.joinToString(" · ")
            )
        }

        val probeId = "probe_${firstDraft.normalizedKey.ifBlank { firstDraft.title.lowercase().replace(' ', '_') }.take(24)}"
        val chapters = when {
            source.adapterType == AdapterType.MANGADEX.name ||
                source.name.contains("MangaDex", ignoreCase = true) ->
                fetcher.fetchMangaDexChapters(
                    manhwaId = probeId,
                    externalId = firstDraft.externalId,
                    sourceName = source.name,
                    preferredLanguage = preferredLang,
                    seriesCoverUrl = firstDraft.coverUrl
                )
            firstDraft.sourceUrl.startsWith("http", ignoreCase = true) ->
                fetcher.fetchGenericWebsiteChapters(
                    manhwaId = probeId,
                    seriesUrl = firstDraft.sourceUrl,
                    sourceName = source.name,
                    preferredLanguage = preferredLang,
                    seriesCoverUrl = firstDraft.coverUrl,
                    externalId = firstDraft.externalId,
                    expectedTotalChapters = firstDraft.totalChapters
                )
            else -> emptyList()
        }
        val freeChaptersList = chapters.filter { !it.isLocked }
        val hiddenPaidCount = chapters.size - freeChaptersList.size
        val chaptersOk = freeChaptersList.isNotEmpty()
        val chaptersNote = when {
            chaptersOk && hiddenPaidCount > 0 ->
                if (isEn) "${freeChaptersList.size} free chapters loaded for ${firstDraft.title} ($hiddenPaidCount paid chapters hidden)."
                else "${freeChaptersList.size} bab gratis terbaca untuk ${firstDraft.title} ($hiddenPaidCount bab berbayar disembunyikan sementara)."
            chaptersOk ->
                if (isEn) "${freeChaptersList.size} chapters loaded for ${firstDraft.title}."
                else "${freeChaptersList.size} bab terbaca untuk ${firstDraft.title}."
            else ->
                if (isEn) "Chapter list not readable yet for ${firstDraft.title}."
                else "Daftar bab belum terbaca untuk ${firstDraft.title}."
        }

        val nonLockedPreferred = chapters.filter {
            !it.isLocked &&
                !(source.name.contains("MangaDex", true) && !it.externalUrl.contains("mangadex.org", true))
        }.ifEmpty { chapters.filter { !it.isLocked } }

        val candidateChapters = if (nonLockedPreferred.isNotEmpty()) {
            val picked = linkedMapOf<String, ChapterSummary>()
            val indices = buildList {
                add(0)
                if (nonLockedPreferred.size > 1) add(1)
                if (nonLockedPreferred.size > 2) add(2)
                if (nonLockedPreferred.size > 5) add(nonLockedPreferred.size / 4)
                if (nonLockedPreferred.size > 8) add(nonLockedPreferred.size / 2)
            }
            indices.forEach { idx ->
                val ch = nonLockedPreferred.getOrNull(idx) ?: return@forEach
                picked.putIfAbsent(ch.id, ch)
            }
            picked.values.take(5)
        } else {
            chapters.take(2)
        }

        if (candidateChapters.isEmpty()) {
            return SourceDiagnosticProbeResult(
                sourceId = source.id,
                sourceName = source.name,
                inProgress = false,
                catalogOk = catalogOk,
                catalogCount = catRes.items.size,
                catalogNote = catalogNote,
                chaptersOk = false,
                chapterCount = 0,
                testedTitle = firstDraft.title,
                chaptersNote = chaptersNote,
                pagesOk = false,
                accessStatus = ChapterAccessStatus.EMPTY,
                testedChapterUrl = firstDraft.sourceUrl,
                pagesNote = if (isEn) "No readable chapter available for this title." else "Tidak ada bab yang bisa dibuka untuk judul ini.",
                technicalTrace = traceParts.joinToString(" · ")
            )
        }

        suspend fun fetchChapterPagesForProbe(ch: ChapterSummary): ChapterPagesResult = when {
            ch.isLocked -> ChapterPagesResult(
                pages = emptyList(),
                status = ChapterAccessStatus.PAYWALLED,
                coinPrice = ch.coinPrice,
                unlockAtMillis = ch.unlockAtMillis,
                message = ch.lockReason.ifBlank { if (isEn) "Test chapter is locked/paid." else "Bab uji terkunci/berbayar." }
            )
            ch.externalUrl.contains("mangadex.org", ignoreCase = true) -> {
                val mdPages = fetcher.fetchMangaDexChapterPages(ch.id)
                if (mdPages.isNotEmpty()) {
                    ChapterPagesResult(pages = mdPages, status = ChapterAccessStatus.OK)
                } else {
                    ChapterPagesResult(
                        pages = emptyList(),
                        status = ChapterAccessStatus.EMPTY,
                        message = if (isEn) "MangaDex comic pages unavailable." else "Halaman komik MangaDex tidak tersedia."
                    )
                }
            }
            source.name.contains("MangaDex", ignoreCase = true) -> ChapterPagesResult(
                pages = emptyList(),
                status = ChapterAccessStatus.EMPTY,
                message = if (isEn) "Chapter redirects to external official site." else "Bab dialihkan ke situs resmi eksternal."
            )
            ch.externalUrl.startsWith("http", ignoreCase = true) ->
                fetcher.fetchGenericChapterPagesDetailed(
                    chapterUrl = ch.externalUrl,
                    seriesCoverUrl = firstDraft.coverUrl
                )
            else -> ChapterPagesResult(
                pages = emptyList(),
                status = ChapterAccessStatus.EMPTY,
                message = if (isEn) "Invalid chapter link." else "Tautan bab tidak valid."
            )
        }

        var skippedPaywalledCount = chapters.count { it.isLocked && chapters.indexOf(it) < 3 }
        var targetChapter = candidateChapters.first()
        var pageResult = ChapterPagesResult(status = ChapterAccessStatus.EMPTY)
        for (candidate in candidateChapters) {
            targetChapter = candidate
            pageResult = fetchChapterPagesForProbe(candidate)
            if (pageResult.status == ChapterAccessStatus.OK && pageResult.pages.isNotEmpty()) {
                break
            }
            if (pageResult.status == ChapterAccessStatus.PAYWALLED) {
                skippedPaywalledCount++
                continue
            }
            if (pageResult.status == ChapterAccessStatus.BLOCKED) {
                break
            }
        }

        val pagesOk = pageResult.status == ChapterAccessStatus.OK && pageResult.pages.isNotEmpty()
        val noiseNote = if (pageResult.filteredNoiseCount > 0) {
            if (isEn) " (${pageResult.filteredNoiseCount} non-comic/ad images filtered)"
            else " (${pageResult.filteredNoiseCount} gambar luar komik/iklan disaring)"
        } else ""
        val testedChapterLabel = targetChapter.title.ifBlank {
            val numStr = if (targetChapter.number % 1.0 == 0.0) targetChapter.number.toInt().toString() else targetChapter.number.toString()
            if (isEn) "Chapter $numStr" else "Bab $numStr"
        }
        val skippedPaywallNote = if (skippedPaywalledCount > 0) {
            if (isEn) " (latest chapter is early-access locked, automatically tested free $testedChapterLabel)"
            else " (bab terbaru terkunci akses awal, otomatis menguji $testedChapterLabel gratis)"
        } else ""
        val pagesNote = when {
            pagesOk ->
                if (isEn) "${pageResult.pages.size} comic pages loaded$skippedPaywallNote$noiseNote."
                else "${pageResult.pages.size} halaman komik berhasil dimuat$skippedPaywallNote$noiseNote."
            pageResult.status == ChapterAccessStatus.PAYWALLED ->
                if (isEn) "Latest chapters are early-access/paid ($skippedPaywalledCount checked). Try WebView Mode."
                else "Bab terbaru sedang akses awal/berbayar ($skippedPaywalledCount bab dicek). Coba buka Mode WebView."
            pageResult.status == ChapterAccessStatus.BLOCKED ->
                if (isEn) "Site restricts automated access$noiseNote — tap Verify WebView."
                else "Situs membatasi akses otomatis$noiseNote — ketuk Verifikasi WebView."
            else ->
                (pageResult.message.ifBlank {
                    if (isEn) "Chapter content pages not found yet." else "Halaman isi komik belum ditemukan."
                }) + noiseNote
        }
        traceParts.add(if (isEn) "Pages: ${pageResult.status.name}" else "Halaman: ${pageResult.status.name}")
        if (skippedPaywalledCount > 0) {
            traceParts.add(if (isEn) "Paid chapters skipped: $skippedPaywalledCount" else "Bab berbayar dilewati: $skippedPaywalledCount")
        }
        if (pageResult.filteredNoiseCount > 0) {
            traceParts.add(if (isEn) "Filtered: ${pageResult.filteredNoiseCount}" else "Disaring: ${pageResult.filteredNoiseCount}")
        }
        if (targetChapter.externalUrl.isNotBlank()) traceParts.add(targetChapter.externalUrl.take(64))

        return SourceDiagnosticProbeResult(
            sourceId = source.id,
            sourceName = source.name,
            inProgress = false,
            catalogOk = catalogOk,
            catalogCount = catRes.items.size,
            catalogNote = catalogNote,
            chaptersOk = chaptersOk,
            chapterCount = chapters.size,
            testedTitle = firstDraft.title,
            chaptersNote = chaptersNote,
            pagesOk = pagesOk,
            pageCount = pageResult.pages.size,
            filteredNoiseCount = pageResult.filteredNoiseCount,
            accessStatus = pageResult.status,
            testedChapterTitle = targetChapter.title,
            testedChapterUrl = targetChapter.externalUrl,
            pagesNote = pagesNote,
            technicalTrace = traceParts.joinToString(" · ")
        )
    }

    suspend fun downloadChapterOffline(
        manhwa: ManhwaItem,
        chapter: ChapterSummary,
        preferredLang: String = "en"
    ): Result<Unit> {
        val isEn = !preferredLang.equals("id", ignoreCase = true)
        if (chapter.accessState == ChapterAccessState.EXTERNAL) {
            return Result.failure(
                IllegalStateException(
                    if (isEn) "External chapters can only be opened on the official site."
                    else "Bab eksternal hanya dapat dibuka di situs resmi."
                )
            )
        }
        if (chapter.accessState == ChapterAccessState.UPCOMING) {
            return Result.failure(
                IllegalStateException(
                    if (isEn) "Upcoming chapters are not available for offline download yet."
                    else "Bab mendatang belum tersedia untuk diunduh offline."
                )
            )
        }
        if (chapter.isLocked || chapter.accessState == ChapterAccessState.PAID) {
            return Result.failure(
                IllegalStateException(
                    if (isEn) "Paid/locked chapters cannot be downloaded offline."
                    else "Bab berbayar/terkunci tidak dapat diunduh offline."
                )
            )
        }
        return try {
            val result = loadChapterPagesDetailed(manhwa, chapter, preferredLang = preferredLang)
            if (result.status == ChapterAccessStatus.PAYWALLED) {
                return Result.failure(
                    IllegalStateException(
                        result.message.ifBlank {
                            if (isEn) "Paid/locked chapters cannot be downloaded offline."
                            else "Bab berbayar/terkunci tidak dapat diunduh offline."
                        }
                    )
                )
            }
            val pages = result.pages
            if (pages.isEmpty()) {
                return Result.failure(
                    IllegalStateException(
                        result.message.ifBlank {
                            if (isEn) "No image panels available to download."
                            else "Tidak ada panel gambar yang dapat diunduh."
                        }
                    )
                )
            }
            val resolvedReferer = MangaRouteParser.pickBestCoverReferer(
                manhwa.coverUrl, manhwa.coverRefererUrl, manhwa.sourceUrls
            )
            val persistedPages = if (offlineMediaStore != null && pages.any { !it.imageUrl.isNullOrBlank() }) {
                val chapterReferer = chapter.externalUrl.takeIf { it.startsWith("http", ignoreCase = true) }
                    ?: resolvedReferer
                offlineMediaStore.downloadChapterPanelsAtomic(
                    manhwaId = manhwa.id,
                    chapterId = chapter.id,
                    pages = pages,
                    referer = chapterReferer,
                    cookieUrl = chapter.externalUrl
                )
            } else {
                pages
            }
            val payload = persistedPages.mapNotNull { it.imageUrl ?: it.textParagraph }.joinToString(PAGE_DELIMITER)
            if (payload.isBlank()) {
                return Result.failure(
                    IllegalStateException(
                        if (isEn) "No image panels available to download."
                        else "Tidak ada panel gambar yang dapat diunduh."
                    )
                )
            }
            offlineDao.insertChapter(
                OfflineChapterEntity(
                    chapterKey = "${manhwa.id}__${chapter.id}",
                    manhwaId = manhwa.id,
                    manhwaTitle = manhwa.title,
                    chapterId = chapter.id,
                    chapterNumber = chapter.number,
                    chapterTitle = chapter.title,
                    sourceName = chapter.sourceName,
                    coverUrl = manhwa.coverUrl,
                    pagesPayload = payload,
                    coverRefererUrl = resolvedReferer
                )
            )
            HalamanDatabase.checkpointWalTruncate(offlineDb)
            if (isGuest) {
                guestLocal.grantBadge("offline_ready", 100)
            } else {
                auth.currentUser?.uid?.let { uid ->
                    grantBadgeAndXp(uid, badgeId = "offline_ready", bonusXp = 100)
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteOfflineChapter(chapterKey: String) {
        val existing = offlineDao.getChapterByKey(chapterKey)
        offlineDao.deleteChapterByKey(chapterKey)
        if (existing != null) {
            offlineMediaStore?.deleteChapterFiles(existing.manhwaId, existing.chapterId)
        } else if (chapterKey.contains("__")) {
            val manhwaId = chapterKey.substringBefore("__")
            val chapterId = chapterKey.substringAfter("__")
            offlineMediaStore?.deleteChapterFiles(manhwaId, chapterId)
        }
    }

    suspend fun getLocalResumePosition(manhwaId: String): LocalResumeEntity? =
        offlineDao.getResumePosition(manhwaId)

    suspend fun saveReadingProgress(
        manhwa: ManhwaItem,
        chapter: ChapterSummary,
        pageIndex: Int,
        totalPages: Int,
        scrollOffset: Int,
        sessionDeltaSeconds: Long,
        chapterCompleted: Boolean,
        bookmarkCount: Int,
        activeSourceCount: Int,
        offlineCount: Int
    ): Result<Unit> {
        val safeTotal = totalPages.coerceAtLeast(1)
        val clampedPage = pageIndex.coerceIn(0, safeTotal - 1)
        val percent = (((clampedPage + 1).toDouble() / safeTotal.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        val resolvedReferer = MangaRouteParser.pickBestCoverReferer(
            manhwa.coverUrl, manhwa.coverRefererUrl, manhwa.sourceUrls
        )

        // 1. Always save instantly to Room for offline auto-resume
        val prevLocal = offlineDao.getResumePosition(manhwa.id)
        val accumulatedSeconds = (prevLocal?.readingSeconds ?: 0L) + sessionDeltaSeconds.coerceAtLeast(0L)
        offlineDao.upsertResumePosition(
            LocalResumeEntity(
                manhwaId = manhwa.id,
                chapterId = chapter.id,
                chapterNumber = chapter.number,
                chapterTitle = chapter.title,
                lastPageIndex = clampedPage,
                totalPages = safeTotal,
                scrollOffset = scrollOffset.coerceAtLeast(0),
                readingSeconds = accumulatedSeconds,
                manhwaTitle = manhwa.title,
                coverUrl = manhwa.coverUrl,
                completed = chapterCompleted,
                genresCsv = manhwa.effectiveGenres().joinToString("|||"),
                coverRefererUrl = resolvedReferer
            )
        )

        if (isGuest) {
            if (sessionDeltaSeconds >= 5L || chapterCompleted) {
                guestLocal.updateTelemetry(
                    deltaSeconds = sessionDeltaSeconds.coerceAtLeast(0L),
                    chaptersIncrement = if (chapterCompleted) 1L else 0L,
                    bookmarkCount = bookmarkCount,
                    activeSourceCount = activeSourceCount,
                    offlineCount = offlineCount
                )
            }
            return Result.success(Unit)
        }

        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val safeProgressId = sanitizeDocId(manhwa.id)
        val progressRef = db.collection("users").document(uid).collection("progress").document(safeProgressId)
        return try {
            progressRef.set(
                mapOf(
                    "manhwaId" to manhwa.id.take(128),
                    "manhwaTitle" to manhwa.title.take(200),
                    "coverUrl" to manhwa.coverUrl.take(600),
                    "coverRefererUrl" to resolvedReferer.take(600),
                    "chapterId" to chapter.id.take(200),
                    "chapterNumber" to chapter.number.coerceAtLeast(0.0),
                    "chapterTitle" to chapter.title.take(200),
                    "lastPageIndex" to clampedPage.toLong(),
                    "totalPages" to safeTotal.toLong(),
                    "scrollOffset" to scrollOffset.toLong().coerceAtLeast(0L),
                    "percentComplete" to percent,
                    "readingSeconds" to accumulatedSeconds,
                    "completed" to chapterCompleted,
                    "genres" to manhwa.effectiveGenres().take(20),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            if (sessionDeltaSeconds >= 5L || chapterCompleted) {
                val sessId = "s_${System.currentTimeMillis()}_${UUID.randomUUID().toString().replace("-", "").take(6)}"
                db.collection("users").document(uid).collection("sessions").document(sessId)
                    .set(
                        mapOf(
                            "manhwaId" to manhwa.id.take(128),
                            "manhwaTitle" to manhwa.title.take(200),
                            "genres" to manhwa.effectiveGenres().take(20),
                            "durationSeconds" to sessionDeltaSeconds.coerceIn(0L, 86400L),
                            "chaptersIncrement" to if (chapterCompleted) 1L else 0L,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()

                updateUserTelemetryAndLeaderboard(
                    uid = uid,
                    deltaSeconds = sessionDeltaSeconds.coerceAtLeast(0L),
                    chaptersIncrement = if (chapterCompleted) 1L else 0L,
                    bookmarkCount = bookmarkCount,
                    activeSourceCount = activeSourceCount,
                    offlineCount = offlineCount
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, progressRef.path)
            Result.failure(e)
        }
    }

    private suspend fun updateUserTelemetryAndLeaderboard(
        uid: String,
        deltaSeconds: Long,
        chaptersIncrement: Long,
        bookmarkCount: Int,
        activeSourceCount: Int,
        offlineCount: Int
    ) {
        val profileRef = db.collection("users").document(uid)
        val snap = profileRef.get().await()
        val profile = snap.toObject(UserProfile::class.java) ?: return
        val newSeconds = profile.totalReadingSeconds + deltaSeconds
        val newChapters = profile.chaptersRead + chaptersIncrement
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val today = dateFmt.format(Date())
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterday = dateFmt.format(cal.time)
        val newStreak = when (profile.lastReadDate) {
            today -> profile.streakDays.coerceAtLeast(1L)
            yesterday -> profile.streakDays + 1L
            else -> 1L
        }
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val isNight = hour >= 19 || hour < 5
        val badges = AchievementCatalog.evaluateUnlocked(
            existing = profile.unlockedBadges.toSet(),
            chaptersRead = newChapters,
            totalSeconds = newSeconds,
            bookmarkCount = bookmarkCount,
            activeSourceCount = activeSourceCount,
            offlineChapterCount = offlineCount,
            streakDays = newStreak,
            aiNormalizedUsed = "genre_master" in profile.unlockedBadges,
            readAtNight = isNight
        )
        val newBadgeXp = badges.filter { it !in profile.unlockedBadges }
            .sumOf { id -> AchievementCatalog.ALL.firstOrNull { it.id == id }?.xpReward ?: 0 }
        val readXp = (deltaSeconds / 30L) * 2L + (chaptersIncrement * 35L) + newBadgeXp
        val newXp = profile.xpPoints + readXp

        profileRef.update(
            mapOf(
                "totalReadingSeconds" to newSeconds,
                "chaptersRead" to newChapters,
                "streakDays" to newStreak,
                "xpPoints" to newXp,
                "unlockedBadges" to badges.toList().take(40),
                "lastReadDate" to today,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    private suspend fun grantBadgeAndXp(uid: String, badgeId: String, bonusXp: Int) {
        try {
            val profileRef = db.collection("users").document(uid)
            val snap = profileRef.get().await()
            val profile = snap.toObject(UserProfile::class.java) ?: return
            if (badgeId in profile.unlockedBadges) return
            val updatedBadges = (profile.unlockedBadges + badgeId).distinct().take(40)
            val newXp = profile.xpPoints + bonusXp
            profileRef.update(
                mapOf(
                    "unlockedBadges" to updatedBadges,
                    "xpPoints" to newXp,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Non-critical badge update
        }
    }

    // --- Local JSON Backup (Zero-Permission SAF) & Manual Cloud Sync ---

    suspend fun exportLocalBackupJson(
        preferences: ReaderPreferences,
        currentLibrary: List<ManhwaItem>,
        currentProgress: List<ReadingProgress>,
        currentBookmarks: List<BookmarkEntry>
    ): Result<String> = suspendRunCatching {
        val localResumes = offlineDao.observeAllResumePositions().first().map { it.toDomain() }
        val mergedProgress = (currentProgress + localResumes)
            .associateBy { it.manhwaId }
            .values
            .toList()
        val effectiveLibrary = if (isGuest && currentLibrary.isEmpty()) {
            guestLocal.observeLibrary().first()
        } else {
            currentLibrary
        }
        val effectiveBookmarks = if (isGuest && currentBookmarks.isEmpty()) {
            guestLocal.observeBookmarks().first()
        } else {
            currentBookmarks
        }
        LocalBackupManager.encodeBackupJson(
            LocalBackupSnapshot(
                preferences = preferences,
                library = effectiveLibrary,
                progress = mergedProgress,
                bookmarks = effectiveBookmarks
            )
        )
    }

    suspend fun importLocalBackupJson(
        rawJson: String,
        onApplyPreferences: suspend (ReaderPreferences) -> Unit
    ): Result<BackupImportSummary> {
        val snapshot = LocalBackupManager.decodeBackupJson(rawJson)
            .getOrElse { return Result.failure(it) }
        return try {
            var importedProgress = 0
            for (prog in snapshot.progress) {
                if (prog.manhwaId.isBlank()) continue
                val safeTotal = prog.totalPages.toInt().coerceAtLeast(1)
                val safePage = prog.lastPageIndex.toInt().coerceIn(0, safeTotal - 1)
                offlineDao.upsertResumePosition(
                    LocalResumeEntity(
                        manhwaId = prog.manhwaId,
                        chapterId = prog.chapterId,
                        chapterNumber = prog.chapterNumber.coerceAtLeast(0.0),
                        chapterTitle = prog.chapterTitle,
                        lastPageIndex = safePage,
                        totalPages = safeTotal,
                        scrollOffset = prog.scrollOffset.toInt().coerceAtLeast(0),
                        readingSeconds = prog.readingSeconds.coerceAtLeast(0L),
                        manhwaTitle = prog.manhwaTitle,
                        coverUrl = prog.coverUrl,
                        completed = prog.completed,
                        genresCsv = prog.genres.joinToString("|||"),
                        coverRefererUrl = prog.coverRefererUrl
                    )
                )
                importedProgress++
            }

            val (importedLib, importedBm) = if (isGuest) {
                guestLocal.importBackupEntries(snapshot.library, snapshot.bookmarks)
            } else {
                val uid = auth.currentUser?.uid
                if (uid.isNullOrBlank()) {
                    0 to 0
                } else {
                    var libOk = 0
                    var bmOk = 0
                    val userRef = db.collection("users").document(uid)
                    for (item in snapshot.library.take(500)) {
                        val safeId = sanitizeDocId(item.id)
                        userRef.collection("library").document(safeId).set(
                            mapOf(
                                "title" to item.title.take(200),
                                "normalizedKey" to item.normalizedKey.ifBlank { normalizeTitleKey(item.title) }.take(200),
                                "synopsis" to item.synopsis.take(4000),
                                "coverUrl" to item.coverUrl.take(600),
                                "coverRefererUrl" to item.coverRefererUrl.take(600),
                                "author" to item.author.take(120),
                                "status" to item.statusEnum().name,
                                "rating" to item.rating.coerceIn(0.0, 10.0),
                                "totalChapters" to item.totalChapters.coerceIn(0L, 50000L),
                                "rawTags" to item.rawTags.take(40),
                                "normalizedGenres" to item.normalizedGenres.take(20),
                                "altTitles" to item.altTitles.take(20),
                                "sourceNames" to item.sourceNames.take(10),
                                "sourceUrls" to item.sourceUrls.take(10),
                                "primarySourceId" to item.primarySourceId.take(100),
                                "externalId" to item.externalId.take(200),
                                "favorite" to item.favorite,
                                "readingStatus" to item.readingShelfStatus().name,
                                "manualEntry" to item.manualEntry,
                                "lastUpdatedMillis" to item.effectiveUpdatedMillis(),
                                "latestChapterLabel" to item.latestChapterLabel.take(100),
                                "recentChaptersSummary" to item.recentChaptersSummary.take(500),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                        libOk++
                    }
                    for (prog in snapshot.progress.take(500)) {
                        val safeId = sanitizeDocId(prog.manhwaId)
                        val safeTotal = prog.totalPages.coerceAtLeast(1L)
                        val safePage = prog.lastPageIndex.coerceIn(0L, safeTotal - 1L)
                        userRef.collection("progress").document(safeId).set(
                            mapOf(
                                "manhwaId" to prog.manhwaId.take(128),
                                "manhwaTitle" to prog.manhwaTitle.take(200),
                                "coverUrl" to prog.coverUrl.take(600),
                                "coverRefererUrl" to prog.coverRefererUrl.take(600),
                                "chapterId" to prog.chapterId.take(200),
                                "chapterNumber" to prog.chapterNumber.coerceAtLeast(0.0),
                                "chapterTitle" to prog.chapterTitle.take(200),
                                "lastPageIndex" to safePage,
                                "totalPages" to safeTotal,
                                "scrollOffset" to prog.scrollOffset.coerceAtLeast(0L),
                                "percentComplete" to prog.percentComplete.coerceIn(0.0, 100.0),
                                "readingSeconds" to prog.readingSeconds.coerceAtLeast(0L),
                                "completed" to prog.completed,
                                "genres" to prog.genres.take(20),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                    for (bm in snapshot.bookmarks.take(500)) {
                        val safeId = sanitizeDocId(bm.id)
                        userRef.collection("bookmarks").document(safeId).set(
                            mapOf(
                                "manhwaId" to bm.manhwaId.take(128),
                                "manhwaTitle" to bm.manhwaTitle.take(200),
                                "coverUrl" to bm.coverUrl.take(600),
                                "coverRefererUrl" to bm.coverRefererUrl.take(600),
                                "bookmarkType" to bm.typeEnum().name,
                                "chapterId" to bm.chapterId.take(200),
                                "chapterNumber" to bm.chapterNumber.coerceAtLeast(0.0),
                                "pageNumber" to bm.pageNumber.coerceAtLeast(0L),
                                "note" to bm.note.take(500),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                        bmOk++
                    }
                    libOk to bmOk
                }
            }

            val prefsApplied = snapshot.preferences != null
            if (snapshot.preferences != null) {
                onApplyPreferences(snapshot.preferences)
            }

            Result.success(
                BackupImportSummary(
                    libraryCount = importedLib,
                    progressCount = importedProgress,
                    bookmarkCount = importedBm,
                    preferencesApplied = prefsApplied
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun syncLocalProgressToCloud(): Result<Int> {
        if (isGuest) {
            return Result.failure(IllegalStateException("Penyimpanan lokal aktif. Gunakan Ekspor/Impor JSON untuk backup data."))
        }
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in."))
        return try {
            ensureUserInitialized()
            val localResumes = offlineDao.observeAllResumePositions().first()
            val userRef = db.collection("users").document(uid)
            var pushed = 0
            for (pos in localResumes.take(200)) {
                val safeId = sanitizeDocId(pos.manhwaId)
                val safeTotal = pos.totalPages.coerceAtLeast(1)
                val safePage = pos.lastPageIndex.coerceIn(0, safeTotal - 1)
                val percent = (((safePage + 1).toDouble() / safeTotal.toDouble()) * 100.0).coerceIn(0.0, 100.0)
                userRef.collection("progress").document(safeId).set(
                    mapOf(
                        "manhwaId" to pos.manhwaId.take(128),
                        "manhwaTitle" to pos.manhwaTitle.ifBlank { pos.chapterTitle }.take(200),
                        "coverUrl" to pos.coverUrl.take(600),
                        "coverRefererUrl" to pos.coverRefererUrl.take(600),
                        "chapterId" to pos.chapterId.take(200),
                        "chapterNumber" to pos.chapterNumber.coerceAtLeast(0.0),
                        "chapterTitle" to pos.chapterTitle.take(200),
                        "lastPageIndex" to safePage.toLong(),
                        "totalPages" to safeTotal.toLong(),
                        "scrollOffset" to pos.scrollOffset.coerceAtLeast(0).toLong(),
                        "percentComplete" to percent,
                        "readingSeconds" to pos.readingSeconds.coerceAtLeast(0L),
                        "completed" to pos.completed,
                        "genres" to pos.genresCsv.split("|||").filter { it.isNotBlank() }.take(20),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                pushed++
            }
            Result.success(pushed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/$uid/progress")
            Result.failure(e)
        }
    }
}
