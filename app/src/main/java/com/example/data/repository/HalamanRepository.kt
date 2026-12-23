package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.data.ai.AiRecommendationDraft
import com.example.data.ai.GeminiAiService
import com.example.data.ai.GenreNormalizationInput
import com.example.data.local.HalamanDatabase
import com.example.data.local.LocalResumeEntity
import com.example.data.local.OfflineChapterEntity
import com.example.data.model.AchievementCatalog
import com.example.data.model.AdapterType
import com.example.data.model.AiRecommendation
import com.example.data.model.BookmarkEntry
import com.example.data.model.BookmarkType
import com.example.data.model.ChapterPage
import com.example.data.model.ChapterSummary
import com.example.data.model.LeaderboardEntry
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.ReadingProgress
import com.example.data.model.ReadingSession
import com.example.data.model.UserProfile
import com.example.data.model.normalizeTitleKey
import com.example.data.network.FetchedManhwaDraft
import com.example.data.network.MultiSourceFetcher
import com.example.data.network.SourceFetchResult
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val PAGE_DELIMITER = "\n<<<HALAMAN_PAGE>>>\n"

class HalamanRepository(
    private val db: FirebaseFirestore,
    private val offlineDb: HalamanDatabase,
    val fetcher: MultiSourceFetcher = MultiSourceFetcher(),
    val aiService: GeminiAiService = GeminiAiService()
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        offlineDb = HalamanDatabase.getInstance(context.applicationContext)
    )

    private val auth get() = Firebase.auth
    private val offlineDao get() = offlineDb.offlineDao()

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

    fun observeProfile(uid: String): Flow<UserProfile?> = flow {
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

    fun observeLeaderboard(): Flow<List<LeaderboardEntry>> =
        safeSnapshotFlow(
            "leaderboard",
            db.collection("leaderboard")
                .orderBy("xpPoints", Query.Direction.DESCENDING)
                .limit(25)
                .snapshots()
                .map { it.toObjects(LeaderboardEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        )

    fun observeSources(uid: String): Flow<List<ManhwaSource>> =
        safeSnapshotFlow(
            "users/$uid/sources",
            db.collection("users").document(uid).collection("sources")
                .snapshots()
                .map { it.toObjects(ManhwaSource::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        )

    fun observeLibrary(uid: String): Flow<List<ManhwaItem>> =
        safeSnapshotFlow(
            "users/$uid/library",
            db.collection("users").document(uid).collection("library")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(ManhwaItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        )

    fun observeProgress(uid: String): Flow<List<ReadingProgress>> =
        safeSnapshotFlow(
            "users/$uid/progress",
            db.collection("users").document(uid).collection("progress")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(ReadingProgress::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        )

    fun observeBookmarks(uid: String): Flow<List<BookmarkEntry>> =
        safeSnapshotFlow(
            "users/$uid/bookmarks",
            db.collection("users").document(uid).collection("bookmarks")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(BookmarkEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        )

    fun observeRecommendations(uid: String): Flow<List<AiRecommendation>> =
        safeSnapshotFlow(
            "users/$uid/recommendations",
            db.collection("users").document(uid).collection("recommendations")
                .orderBy("matchScore", Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(AiRecommendation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
        )

    fun observeSessions(uid: String): Flow<List<ReadingSession>> =
        safeSnapshotFlow(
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
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Belum login."))
        val user = auth.currentUser!!
        val profileRef = db.collection("users").document(uid)
        return try {
            val snap = profileRef.get().await()
            val displayName = (user.displayName?.takeIf { it.isNotBlank() } ?: "Pembaca Halaman").take(80)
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

                val lbPayload = mapOf(
                    "userId" to uid,
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "xpPoints" to 0L,
                    "chaptersRead" to 0L,
                    "totalReadingSeconds" to 0L,
                    "streakDays" to 0L,
                    "badgeCount" to 0L,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                db.collection("leaderboard").document(uid).set(lbPayload).await()
            }

            // Seed real default connectors if the user has no sources yet
            val sourcesSnap = db.collection("users").document(uid).collection("sources").limit(1).get().await()
            if (sourcesSnap.isEmpty) {
                upsertSource(
                    sourceId = "src_mangadex",
                    name = "MangaDex API",
                    baseUrl = "https://api.mangadex.org",
                    adapterType = AdapterType.MANGADEX,
                    enabled = true,
                    existingCreatedAtPresent = false
                )
                upsertSource(
                    sourceId = "src_luacomic",
                    name = "Lua Comic",
                    baseUrl = "https://luacomic.org",
                    adapterType = AdapterType.HEAN_CMS,
                    enabled = true,
                    existingCreatedAtPresent = false
                )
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
            return Result.failure(IllegalArgumentException("Nama dan URL sumber tidak boleh kosong."))
        }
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
                    "lastSyncStatus" to "Siap disinkronkan",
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

    suspend fun deleteSource(sourceId: String): Result<Unit> {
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
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val normKey = normalizeTitleKey(cleanTitle).ifBlank { "manhwa" }.take(200)
        val docId = sanitizeDocId(existingId ?: "mh_${normKey.take(40)}_${System.currentTimeMillis() % 100000}")
        val ref = db.collection("users").document(uid).collection("library").document(docId)
        val cleanTags = rawTags.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(40)
        val cleanGenres = normalizedGenres.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(20)
        val cleanSourceNames = listOf(sourceName.trim().ifBlank { "Manual" })
        val cleanSourceUrls = listOfNotNull(sourceUrl.trim().takeIf { it.isNotBlank() })
        return try {
            if (existingId != null) {
                ref.update(
                    mapOf(
                        "title" to cleanTitle,
                        "normalizedKey" to normKey,
                        "synopsis" to synopsis.trim().take(4000),
                        "coverUrl" to coverUrl.trim().take(600),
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

    suspend fun deleteManhwa(manhwaId: String): Result<Unit> {
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val ref = db.collection("users").document(uid).collection("library").document(manhwaId)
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

    suspend fun toggleFavorite(item: ManhwaItem): Result<Unit> {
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
                    bmRef.set(
                        mapOf(
                            "manhwaId" to item.id,
                            "manhwaTitle" to item.title.take(200),
                            "coverUrl" to item.coverUrl.take(600),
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

    suspend fun syncSourcesAndMerge(
        sources: List<ManhwaSource>,
        existingLibrary: List<ManhwaItem>,
        query: String = ""
    ): Pair<List<SourceFetchResult>, Int> {
        val uid = requireUserId()
        val activeSources = sources.filter { it.enabled && it.adapter() != AdapterType.MANUAL }
        val fetchResults = mutableListOf<SourceFetchResult>()
        val allDrafts = mutableListOf<FetchedManhwaDraft>()

        for (src in activeSources) {
            val result = fetcher.fetchFromSource(src, query)
            fetchResults.add(result)
            updateSourceSyncStatus(uid, src.id, result.statusMessage)
            if (result.success) allDrafts.addAll(result.items)
        }

        val existingByKey = existingLibrary.associateBy { it.normalizedKey }.toMutableMap()
        var mergedCount = 0

        for (draft in allDrafts) {
            val key = draft.normalizedKey.ifBlank { normalizeTitleKey(draft.title) }
            if (key.isBlank()) continue
            val existing = existingByKey[key]
            try {
                if (existing != null) {
                    val mergedTags = (existing.rawTags + draft.rawTags).distinct().take(40)
                    val mergedSources = (existing.sourceNames + draft.sourceName).distinct().take(15)
                    val mergedUrls = (existing.sourceUrls + draft.sourceUrl).filter { it.isNotBlank() }.distinct().take(15)
                    val bestCover = existing.coverUrl.ifBlank { draft.coverUrl }
                    val bestSynopsis = if (existing.synopsis.length >= draft.synopsis.length) existing.synopsis else draft.synopsis
                    val bestChapters = maxOf(existing.totalChapters, draft.totalChapters)
                    db.collection("users").document(uid).collection("library").document(existing.id)
                        .update(
                            mapOf(
                                "synopsis" to bestSynopsis.take(4000),
                                "coverUrl" to bestCover.take(600),
                                "totalChapters" to bestChapters,
                                "rawTags" to mergedTags,
                                "sourceNames" to mergedSources,
                                "sourceUrls" to mergedUrls,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    mergedCount++
                } else {
                    val docId = sanitizeDocId("mh_${draft.sourceName}_${draft.externalId.ifBlank { key }}")
                    val ref = db.collection("users").document(uid).collection("library").document(docId)
                    val snap = ref.get().await()
                    if (!snap.exists()) {
                        val payload = mapOf(
                            "title" to draft.title.take(200),
                            "normalizedKey" to key.take(200),
                            "synopsis" to draft.synopsis.take(4000),
                            "coverUrl" to draft.coverUrl.take(600),
                            "author" to draft.author.take(120),
                            "status" to draft.status.name,
                            "rating" to draft.rating.coerceIn(0.0, 10.0),
                            "totalChapters" to draft.totalChapters.coerceIn(0L, 50000L),
                            "rawTags" to draft.rawTags.distinct().take(40),
                            "normalizedGenres" to emptyList<String>(),
                            "sourceNames" to listOf(draft.sourceName).take(15),
                            "sourceUrls" to listOf(draft.sourceUrl).filter { it.isNotBlank() }.take(15),
                            "primarySourceId" to draft.sourceId.take(128),
                            "externalId" to draft.externalId.take(200),
                            "favorite" to false,
                            "manualEntry" to false,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        ref.set(payload).await()
                        existingByKey[key] = ManhwaItem(
                            id = docId,
                            title = draft.title,
                            normalizedKey = key,
                            synopsis = draft.synopsis,
                            coverUrl = draft.coverUrl,
                            rawTags = draft.rawTags,
                            sourceNames = listOf(draft.sourceName),
                            sourceUrls = listOf(draft.sourceUrl)
                        )
                        mergedCount++
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, "users/$uid/library")
            }
        }
        return fetchResults to mergedCount
    }

    // --- AI Genre Normalization & Recommendations ---

    suspend fun runAiGenreNormalization(library: List<ManhwaItem>): Result<Int> {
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
            return Result.failure(IllegalStateException("Katalog masih kosong. Sinkronkan sumber atau tambah manhwa dulu."))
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
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val favs = library.filter { it.favorite }.map { it.title }
        val aiResult = aiService.generateRecommendations(library, progressList, favs)
        val drafts = aiResult.getOrElse { return Result.failure(it) }
        try {
            val col = db.collection("users").document(uid).collection("recommendations")
            val oldDocs = col.get().await()
            for (d in oldDocs.documents) d.reference.delete().await()
            drafts.forEachIndexed { idx, draft ->
                val recId = sanitizeDocId("rec_${idx}_${draft.manhwaId}")
                col.document(recId).set(
                    mapOf(
                        "manhwaId" to draft.manhwaId.take(128),
                        "title" to draft.title.take(200),
                        "coverUrl" to draft.coverUrl.take(600),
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
        val uid = try { requireUserId() } catch (e: Exception) { return Result.failure(e) }
        val docId = sanitizeDocId("pg_${manhwa.id}_${chapterId}_$pageNumber")
        val ref = db.collection("users").document(uid).collection("bookmarks").document(docId)
        return try {
            ref.set(
                mapOf(
                    "manhwaId" to manhwa.id.take(128),
                    "manhwaTitle" to manhwa.title.take(200),
                    "coverUrl" to manhwa.coverUrl.take(600),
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

    suspend fun loadChaptersForManhwa(manhwa: ManhwaItem): List<ChapterSummary> {
        val offlineKeys = mutableSetOf<String>()
        val offlineList = try {
            val flowSnapshot = mutableListOf<OfflineChapterEntity>()
            offlineDao.observeOfflineForManhwa(manhwa.id).collect {
                flowSnapshot.addAll(it)
                throw StopCollectSentinel()
            }
            flowSnapshot
        } catch (_: StopCollectSentinel) {
            emptyList()
        }
        offlineList.forEach { offlineKeys.add(it.chapterId) }

        val liveChapters = if (manhwa.sourceNames.any { it.contains("MangaDex", ignoreCase = true) } && manhwa.externalId.isNotBlank()) {
            fetcher.fetchMangaDexChapters(manhwa.id, manhwa.externalId, "MangaDex")
        } else {
            emptyList()
        }

        if (liveChapters.isNotEmpty()) {
            return liveChapters.map { it.copy(offlineSaved = it.id in offlineKeys) }
        }

        val count = manhwa.totalChapters.toInt().coerceIn(1, 30)
        val sourceLabel = manhwa.sourceNames.firstOrNull() ?: "Halaman"
        return (1..count).map { num ->
            val chId = "ch_${manhwa.id}_$num"
            ChapterSummary(
                id = chId,
                manhwaId = manhwa.id,
                number = num.toDouble(),
                title = "Bab $num",
                sourceName = sourceLabel,
                pageCount = 6,
                offlineSaved = chId in offlineKeys
            )
        }.reversed()
    }

    private class StopCollectSentinel : Exception()

    suspend fun loadChapterPages(manhwa: ManhwaItem, chapter: ChapterSummary): List<ChapterPage> {
        val key = "${manhwa.id}__${chapter.id}"
        val cached = offlineDao.getChapterByKey(key)
        if (cached != null && cached.pagesPayload.isNotBlank()) {
            val parts = cached.pagesPayload.split(PAGE_DELIMITER).filter { it.isNotBlank() }
            return parts.mapIndexed { idx, value ->
                if (value.startsWith("http")) ChapterPage(idx, imageUrl = value)
                else ChapterPage(idx, textParagraph = value)
            }
        }

        if (chapter.externalUrl.contains("mangadex.org")) {
            val livePages = fetcher.fetchMangaDexChapterPages(chapter.id)
            if (livePages.isNotEmpty()) return livePages
        }

        // Readable synopsis/editorial chapter pages for manual or non-image sources
        val baseSynopsis = manhwa.synopsis.ifBlank {
            "Catatan bacaan untuk ${manhwa.title} (${chapter.title}). Anda dapat mengatur ukuran font, mengganti latar krem/sepia/gelap, atau menandai halaman penting ini dengan bookmark."
        }
        val sentences = baseSynopsis.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
        val blocks = mutableListOf<String>()
        blocks.add("${chapter.title} — ${manhwa.title}\n\nSumber: ${chapter.sourceName}\nGenre: ${manhwa.effectiveGenres().joinToString(", ").ifBlank { "Umum" }}")
        sentences.chunked(2).forEach { chunk ->
            blocks.add(chunk.joinToString(" "))
        }
        if (blocks.size < 4) {
            blocks.add("Catatan Pembaca: Gunakan kontrol floating yang tersembunyi otomatis saat menggulir untuk menjaga fokus. Ketuk tengah layar kapan saja untuk mengubah ukuran huruf, berpindah mode siang/malam, atau menyimpan halaman ini.")
            blocks.add("Akhir ${chapter.title}. Posisi bacaan Anda disimpan otomatis secara lokal dan disinkronkan ke cloud agar Anda langsung kembali ke halaman ini saat membuka kembali ${manhwa.title}.")
        }
        return blocks.mapIndexed { idx, text -> ChapterPage(idx, textParagraph = text) }
    }

    suspend fun downloadChapterOffline(manhwa: ManhwaItem, chapter: ChapterSummary): Result<Unit> {
        return try {
            val pages = loadChapterPages(manhwa, chapter)
            val payload = pages.mapNotNull { it.imageUrl ?: it.textParagraph }.joinToString(PAGE_DELIMITER)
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
                    pagesPayload = payload
                )
            )
            auth.currentUser?.uid?.let { uid ->
                grantBadgeAndXp(uid, badgeId = "offline_ready", bonusXp = 100)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteOfflineChapter(chapterKey: String) {
        offlineDao.deleteChapterByKey(chapterKey)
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
                readingSeconds = accumulatedSeconds
            )
        )

        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val progressRef = db.collection("users").document(uid).collection("progress").document(manhwa.id)
        return try {
            progressRef.set(
                mapOf(
                    "manhwaId" to manhwa.id.take(128),
                    "manhwaTitle" to manhwa.title.take(200),
                    "coverUrl" to manhwa.coverUrl.take(600),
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
                val sessId = "s_${System.currentTimeMillis()}"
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

        val lbPayload = mapOf(
            "userId" to uid,
            "displayName" to profile.displayName.take(80),
            "photoUrl" to profile.photoUrl?.take(500),
            "xpPoints" to newXp,
            "chaptersRead" to newChapters,
            "totalReadingSeconds" to newSeconds,
            "streakDays" to newStreak,
            "badgeCount" to badges.size.toLong(),
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }
        db.collection("leaderboard").document(uid).set(lbPayload).await()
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
            db.collection("leaderboard").document(uid).set(
                mapOf(
                    "userId" to uid,
                    "displayName" to profile.displayName.take(80),
                    "photoUrl" to profile.photoUrl?.take(500),
                    "xpPoints" to newXp,
                    "chaptersRead" to profile.chaptersRead,
                    "totalReadingSeconds" to profile.totalReadingSeconds,
                    "streakDays" to profile.streakDays,
                    "badgeCount" to updatedBadges.size.toLong(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
            ).await()
        } catch (_: Exception) {
            // Non-critical badge update
        }
    }
}
