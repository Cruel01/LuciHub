package com.example.core

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.concurrent.TimeUnit

@Immutable
data class AppStrings(
    val langCode: String,
    val navHome: String,
    val navExplorer: String,
    val navLibrary: String,
    val navProfile: String,
    val bannerGreetingDay: String,
    val bannerGreetingNight: String,
    val bannerTeaser: String,
    val bannerHeadline: String,
    val bannerCtaSync: String,
    val syncingLabel: String,
    val sectionContinue: String,
    val sectionRecommended: String,
    val sectionTrending: String,
    val sectionLatestUpdates: String,
    val sectionGenres: String,
    val analyzeAi: String,
    val refresh: String,
    val seeAll: String,
    val explorerTitle: String,
    val explorerSearchPlaceholder: String,
    val sitesApiButton: String,
    val normalizeGenres: String,
    val resetFilter: String,
    val resultsSuffix: String,
    val titlesSuffix: String,
    val activeSourcesSuffix: String,
    val libraryTitle: String,
    val tabFavorites: String,
    val tabPages: String,
    val tabOffline: String,
    val tabHistory: String,
    val syncAllSources: String,
    val profileTitle: String,
    val realtimeMonitor: String,
    val genreDistribution: String,
    val achievementBadges: String,
    val leaderboardTitle: String,
    val chapterListTitle: String,
    val chapterSearchPlaceholder: String,
    val sortNewest: String,
    val sortOldest: String,
    val freeLabel: String,
    val itemsPerPage: String,
    val jumpPagePlaceholder: String,
    val goButton: String,
    val startReading: String,
    val continueReadingPrefix: String,
    val languageSwitchedToast: String,
    val duplicateReviewTitle: String,
    val duplicateReviewSubtitle: String,
    val pickMostChapters: String,
    val saveSelected: String,
    val getResultTitle: String,
    val reviewDuplicatesNow: String,
    val close: String,
    val allLanguages: String,
    val fetchButton: String,
    val reloadButton: String,
    val retryButton: String
) {
    companion object {
        val ID = AppStrings(
            langCode = "id",
            navHome = "Beranda",
            navExplorer = "Jelajah",
            navLibrary = "Pustaka",
            navProfile = "Profil",
            bannerGreetingDay = "Selamat Pagi",
            bannerGreetingNight = "Selamat Malam",
            bannerTeaser = "Coba nih, sepertinya bagus!",
            bannerHeadline = "Temukan bacaan\nfavoritmu di sini",
            bannerCtaSync = "Jelajah",
            syncingLabel = "Memuat...",
            sectionContinue = "Lanjutkan membaca",
            sectionRecommended = "Rekomendasi untukmu",
            sectionTrending = "Trending sekarang",
            sectionLatestUpdates = "Terbaru diperbarui",
            sectionGenres = "Jelajahi genre",
            analyzeAi = "Analisis AI",
            refresh = "Segarkan",
            seeAll = "Lihat semua",
            explorerTitle = "Jelajah",
            explorerSearchPlaceholder = "Cari judul, penulis, atau sinopsis...",
            sitesApiButton = "Tambah Bacaan & Sumber",
            normalizeGenres = "Rapikan Genre",
            resetFilter = "Reset",
            resultsSuffix = "hasil",
            titlesSuffix = "judul",
            activeSourcesSuffix = "sumber aktif",
            libraryTitle = "Pustaka",
            tabFavorites = "Favorit",
            tabPages = "Halaman",
            tabOffline = "Offline",
            tabHistory = "Riwayat",
            syncAllSources = "Sinkronkan Semua Sumber",
            profileTitle = "Profil",
            realtimeMonitor = "Pemantauan bacaan real-time",
            genreDistribution = "Distribusi genre favorit",
            achievementBadges = "Lencana pencapaian",
            leaderboardTitle = "Papan peringkat",
            chapterListTitle = "Daftar bab & mode offline",
            chapterSearchPlaceholder = "Cari nomor bab...",
            sortNewest = "Terbaru",
            sortOldest = "Terlama",
            freeLabel = "Gratis",
            itemsPerPage = "Tampil",
            jumpPagePlaceholder = "Hal...",
            goButton = "Lompat",
            startReading = "Mulai Membaca",
            continueReadingPrefix = "Lanjutkan",
            languageSwitchedToast = "Bahasa aplikasi diubah ke Bahasa Indonesia.",
            duplicateReviewTitle = "Tinjau Judul Duplikat",
            duplicateReviewSubtitle = "Judul yang sama ditemukan di beberapa sumber. Pilih satu sumber utama untuk disimpan.",
            pickMostChapters = "Pilih Bab Terbanyak",
            saveSelected = "Simpan Pilihan",
            getResultTitle = "Hasil Pengambilan Bacaan",
            reviewDuplicatesNow = "Tinjau Duplikat",
            close = "Tutup",
            allLanguages = "Semua",
            fetchButton = "Ambil Baru",
            reloadButton = "Segarkan",
            retryButton = "Coba Lagi"
        )

        val EN = AppStrings(
            langCode = "en",
            navHome = "Home",
            navExplorer = "Explore",
            navLibrary = "Library",
            navProfile = "Profile",
            bannerGreetingDay = "Good Morning",
            bannerGreetingNight = "Good Evening",
            bannerTeaser = "Try this, looks promising!",
            bannerHeadline = "Find your favorite\nreads right here",
            bannerCtaSync = "Explore",
            syncingLabel = "Loading...",
            sectionContinue = "Continue reading",
            sectionRecommended = "Recommended for you",
            sectionTrending = "Trending now",
            sectionLatestUpdates = "Latest updates",
            sectionGenres = "Browse genres",
            analyzeAi = "AI Analyze",
            refresh = "Refresh",
            seeAll = "See all",
            explorerTitle = "Explore",
            explorerSearchPlaceholder = "Search title, author, or synopsis...",
            sitesApiButton = "Add Readings & Sources",
            normalizeGenres = "Normalize Genres",
            resetFilter = "Reset",
            resultsSuffix = "results",
            titlesSuffix = "titles",
            activeSourcesSuffix = "active sources",
            libraryTitle = "Library",
            tabFavorites = "Favorites",
            tabPages = "Pages",
            tabOffline = "Offline",
            tabHistory = "History",
            syncAllSources = "Sync All Sources",
            profileTitle = "Profile",
            realtimeMonitor = "Real-time reading monitor",
            genreDistribution = "Favorite genre chart",
            achievementBadges = "Achievement badges",
            leaderboardTitle = "Leaderboard",
            chapterListTitle = "Chapters & offline mode",
            chapterSearchPlaceholder = "Search chapter number...",
            sortNewest = "Newest",
            sortOldest = "Oldest",
            freeLabel = "Free",
            itemsPerPage = "Show",
            jumpPagePlaceholder = "Page...",
            goButton = "Go",
            startReading = "Start Reading",
            continueReadingPrefix = "Resume",
            languageSwitchedToast = "App language switched to English.",
            duplicateReviewTitle = "Review Duplicate Titles",
            duplicateReviewSubtitle = "Same titles were found across multiple sources. Choose one primary source to keep.",
            pickMostChapters = "Pick Most Chapters",
            saveSelected = "Save Selection",
            getResultTitle = "Reading Update Result",
            reviewDuplicatesNow = "Review Duplicates",
            close = "Close",
            allLanguages = "All",
            fetchButton = "Get New",
            reloadButton = "Refresh",
            retryButton = "Retry"
        )

        fun forCode(code: String): AppStrings =
            if (code.equals("id", ignoreCase = true)) ID else EN
    }
}

val LocalAppStrings = staticCompositionLocalOf { AppStrings.EN }

fun formatRelativeTime(timestampMillis: Long, langCode: String = "en"): String {
    val isEn = !langCode.equals("id", ignoreCase = true)
    if (timestampMillis <= 0L) return if (isEn) "Recently" else "Baru saja"
    val diffMs = (System.currentTimeMillis() - timestampMillis).coerceAtLeast(0L)
    val mins = TimeUnit.MILLISECONDS.toMinutes(diffMs)
    val hours = TimeUnit.MILLISECONDS.toHours(diffMs)
    val days = TimeUnit.MILLISECONDS.toDays(diffMs)
    return when {
        mins < 1L -> if (isEn) "Just now" else "Baru saja"
        mins < 60L -> if (isEn) "${mins}m ago" else "$mins mnt lalu"
        hours < 24L -> if (isEn) "${hours}h ago" else "$hours jam lalu"
        days < 30L -> if (isEn) "${days}d ago" else "$days hari lalu"
        else -> {
            val months = (days / 30L).coerceAtLeast(1L)
            if (isEn) "${months}mo ago" else "$months bulan lalu"
        }
    }
}

fun timeBasedGreeting(
    langCode: String = "en",
    hourOfDay: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
): String {
    val isEn = !langCode.equals("id", ignoreCase = true)
    return when (hourOfDay) {
        in 4..10 -> if (isEn) "Good Morning" else "Selamat Pagi"
        in 11..14 -> if (isEn) "Good Afternoon" else "Selamat Siang"
        in 15..17 -> if (isEn) "Good Afternoon" else "Selamat Sore"
        else -> if (isEn) "Good Evening" else "Selamat Malam"
    }
}

enum class ErrorCategory {
    CANCELLED,
    NETWORK,
    TIMEOUT,
    DNS,
    SSL,
    HTTP_429,
    HTTP_5XX,
    CLOUDFLARE,
    PARSER,
    STORAGE,
    AUTH_REQUIRED,
    UNKNOWN
}

fun classifyError(error: Throwable?): ErrorCategory {
    if (error == null) return ErrorCategory.UNKNOWN
    var cur: Throwable? = error
    var depth = 0
    while (cur != null && depth < 8) {
        val name = cur::class.java.simpleName.lowercase()
        val msg = cur.message.orEmpty().lowercase()
        when {
            cur is kotlinx.coroutines.CancellationException -> return ErrorCategory.CANCELLED
            cur is java.net.SocketTimeoutException || name.contains("timeout") || msg.contains("timeout") || msg.contains("timed out") ->
                return ErrorCategory.TIMEOUT
            cur is java.net.UnknownHostException || msg.contains("unable to resolve host") || msg.contains("err_name_not_resolved") || msg.contains("dns") ->
                return ErrorCategory.DNS
            cur is javax.net.ssl.SSLException || msg.contains("ssl") || msg.contains("handshake") || msg.contains("certificate") ->
                return ErrorCategory.SSL
            msg.contains("429") || msg.contains("too many requests") || msg.contains("rate limit") ->
                return ErrorCategory.HTTP_429
            msg.contains("cloudflare") || msg.contains("cf-mitigated") || msg.contains("challenge") ->
                return ErrorCategory.CLOUDFLARE
            msg.contains("http 5") || msg.contains("500") || msg.contains("502") || msg.contains("503") || msg.contains("504") ->
                return ErrorCategory.HTTP_5XX
            msg.contains("not signed in") || msg.contains("belum login") || msg.contains("unauthenticated") || msg.contains("permission_denied") ->
                return ErrorCategory.AUTH_REQUIRED
            cur is org.json.JSONException || name.contains("json") || name.contains("moshi") || msg.contains("parse") ->
                return ErrorCategory.PARSER
            msg.contains("enospc") || msg.contains("no space") || msg.contains("disk") || msg.contains("storage") ->
                return ErrorCategory.STORAGE
            cur is java.io.IOException || msg.contains("failed to connect") || msg.contains("network") || msg.contains("connection reset") || msg.contains("err_internet_disconnected") ->
                return ErrorCategory.NETWORK
        }
        cur = cur.cause
        depth++
    }
    return ErrorCategory.UNKNOWN
}

fun localizedErrorMessage(
    category: ErrorCategory,
    langCode: String = "en",
    fallbackEn: String = "Something went wrong. Please try again.",
    fallbackId: String = "Terjadi kesalahan. Silakan coba lagi."
): String? {
    val isEn = !langCode.equals("id", ignoreCase = true)
    return when (category) {
        ErrorCategory.CANCELLED -> null
        ErrorCategory.NETWORK ->
            if (isEn) "Connection failed. Check your internet and try again."
            else "Koneksi gagal. Periksa internet lalu coba lagi."
        ErrorCategory.TIMEOUT ->
            if (isEn) "Connection timed out. The server took too long to respond."
            else "Waktu koneksi habis. Server terlalu lama merespons."
        ErrorCategory.DNS ->
            if (isEn) "Could not reach the site address. Check your DNS or connection."
            else "Alamat situs tidak dapat dijangkau. Periksa DNS atau koneksi."
        ErrorCategory.SSL ->
            if (isEn) "Secure connection (SSL/TLS) failed. The site certificate could not be verified."
            else "Koneksi aman (SSL/TLS) gagal. Sertifikat situs tidak dapat diverifikasi."
        ErrorCategory.HTTP_429 ->
            if (isEn) "Too many requests (HTTP 429). Please wait a moment and try again."
            else "Terlalu banyak permintaan (HTTP 429). Tunggu sebentar lalu coba lagi."
        ErrorCategory.HTTP_5XX ->
            if (isEn) "The server is temporarily unavailable. Please try again shortly."
            else "Server sedang bermasalah sementara. Silakan coba lagi sebentar lagi."
        ErrorCategory.CLOUDFLARE ->
            if (isEn) "Browser verification is required before loading this site."
            else "Verifikasi peramban diperlukan sebelum memuat situs ini."
        ErrorCategory.PARSER ->
            if (isEn) "Received an unexpected response format from the source."
            else "Format respons dari sumber tidak sesuai yang diharapkan."
        ErrorCategory.STORAGE ->
            if (isEn) "Could not save files. Check available device storage."
            else "Gagal menyimpan file. Periksa ruang penyimpanan perangkat."
        ErrorCategory.AUTH_REQUIRED ->
            if (isEn) "Please sign in with Google to continue."
            else "Silakan masuk dengan akun Google untuk melanjutkan."
        ErrorCategory.UNKNOWN -> if (isEn) fallbackEn else fallbackId
    }
}

fun localizedErrorMessage(
    error: Throwable?,
    langCode: String = "en",
    fallbackEn: String = "Something went wrong. Please try again.",
    fallbackId: String = "Terjadi kesalahan. Silakan coba lagi."
): String? = localizedErrorMessage(classifyError(error), langCode, fallbackEn, fallbackId)

fun localizedHttpErrorMessage(httpCode: Int, langCode: String = "en"): String {
    val isEn = !langCode.equals("id", ignoreCase = true)
    return when {
        httpCode == 429 -> localizedErrorMessage(ErrorCategory.HTTP_429, langCode).orEmpty()
        httpCode == 403 -> localizedErrorMessage(ErrorCategory.CLOUDFLARE, langCode).orEmpty()
        httpCode == 404 ->
            if (isEn) "The requested page was not found (HTTP 404)."
            else "Halaman yang diminta tidak ditemukan (HTTP 404)."
        httpCode in 500..599 ->
            if (isEn) "Server error (HTTP $httpCode). Please try again shortly."
            else "Gangguan server (HTTP $httpCode). Silakan coba lagi sebentar lagi."
        else ->
            if (isEn) "Site returned HTTP $httpCode."
            else "Situs mengembalikan respons HTTP $httpCode."
    }
}
