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
