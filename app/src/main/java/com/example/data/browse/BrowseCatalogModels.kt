package com.example.data.browse

import com.example.data.model.FetchCursor
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.network.FetchedManhwaDraft

enum class BrowseCategory(val labelId: String, val labelEn: String) {
    RECENTLY_UPDATED("Baru Diperbarui", "Recently Updated"),
    NEWEST("Terbaru Ditambahkan", "Newest"),
    MOST_VIEWED("Paling Banyak Dilihat", "Most Viewed"),
    MOST_BOOKMARKED("Paling Banyak Disimpan", "Most Bookmarked"),
    TRENDING("Trending", "Trending"),
    TOP_RATED("Rating Tertinggi", "Top Rated");

    fun isPopularityMetric(): Boolean =
        this == MOST_VIEWED || this == MOST_BOOKMARKED || this == TRENDING || this == TOP_RATED
}

enum class GenreFilterMode {
    REMOTE,
    LOCAL,
    UNSUPPORTED
}

enum class BrowseSourceStatus {
    IDLE,
    LOADING,
    SUCCESS,
    EMPTY_CONFIRMED,
    EXHAUSTED,
    HTTP_ERROR,
    PARSER_FAILURE,
    TIMEOUT,
    RATE_LIMITED,
    CLOUDFLARE_BLOCKED,
    UNSUPPORTED
}

data class SourceBrowseCapabilities(
    val categories: Set<BrowseCategory>,
    val genreMode: GenreFilterMode,
    val supportsSearch: Boolean,
    val supportsStatusFilter: Boolean,
    val supportsPagination: Boolean,
    val providesReliableUpdatedAt: Boolean,
    val providesStableSourceOrdering: Boolean
)

data class CatalogBrowseFilter(
    /** Null means all capable sources. Empty set means user explicitly deselected all sources. */
    val selectedSourceIds: Set<String>? = null,
    val genres: Set<String> = emptySet(),
    val status: ManhwaStatus? = null,
    val category: BrowseCategory = BrowseCategory.RECENTLY_UPDATED,
    val query: String = ""
)

data class CatalogBrowseRequest(
    val source: ManhwaSource,
    val category: BrowseCategory,
    val genres: Set<String>,
    val status: ManhwaStatus?,
    val query: String,
    val cursor: FetchCursor?,
    val pageSize: Int,
    val sessionId: String
)

data class CatalogBrowsePage(
    val sourceId: String,
    val items: List<FetchedManhwaDraft>,
    val nextCursor: FetchCursor?,
    val hasReliableOrdering: Boolean,
    val status: BrowseSourceStatus,
    val httpCode: Int = 0,
    val errorMessage: String = ""
)

data class CatalogSourceVariant(
    val sourceId: String,
    val sourceName: String,
    val externalId: String,
    val canonicalUrl: String,
    val latestChapter: String,
    val updatedAtMillis: Long,
    val coverUrl: String = "",
    val coverRefererUrl: String = "",
    val synopsis: String = "",
    val author: String = "",
    val status: ManhwaStatus = ManhwaStatus.UNKNOWN,
    val rating: Double = 0.0,
    val totalChapters: Long = 0L,
    val rawTags: List<String> = emptyList(),
    val altTitles: List<String> = emptyList(),
    val hasReliableTimestamp: Boolean = false
)

data class CatalogWorkGroup(
    val groupKey: String,
    val title: String,
    val coverUrl: String,
    val coverRefererUrl: String = "",
    val genres: List<String>,
    val status: ManhwaStatus = ManhwaStatus.UNKNOWN,
    val latestChapter: String = "",
    val updatedAtMillis: Long = 0L,
    val orderingVerified: Boolean = false,
    val popularitySourceLabel: String = "",
    val variants: List<CatalogSourceVariant>
)

data class BrowseSourceState(
    val sourceId: String,
    val sourceName: String = "",
    val cursor: FetchCursor? = null,
    val bufferedItems: List<CatalogSourceVariant> = emptyList(),
    val isExhausted: Boolean = false,
    val isLoading: Boolean = false,
    val status: BrowseSourceStatus = BrowseSourceStatus.IDLE,
    val httpCode: Int = 0,
    val error: String? = null,
    val localScanPages: Int = 0
)

data class CatalogBrowseCacheKey(
    val sourceId: String,
    val category: BrowseCategory,
    val genresKey: String,
    val statusName: String,
    val queryNorm: String,
    val cursorKey: String
)

data class CatalogBrowseUiState(
    val sessionId: String = "",
    val filter: CatalogBrowseFilter = CatalogBrowseFilter(),
    val availableSources: List<ManhwaSource> = emptyList(),
    val capabilitiesBySourceId: Map<String, SourceBrowseCapabilities> = emptyMap(),
    val sourceStates: Map<String, BrowseSourceState> = emptyMap(),
    val feed: List<CatalogWorkGroup> = emptyList(),
    val isInitialLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasNoSourceSelected: Boolean = false,
    val savingGroupKey: String? = null
)

/**
 * Platform-independent contract for remote catalog browsing.
 * Deliberately separated from SiteCatalogHandler / WaveFetchCoordinator so Batch Fetch
 * cursors and PendingPageCheckpoint are never read or mutated during browsing.
 */
interface SiteBrowseHandler {
    val sourceId: String
    val capabilities: SourceBrowseCapabilities

    suspend fun browse(request: CatalogBrowseRequest): CatalogBrowsePage
}
