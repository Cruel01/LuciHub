# LuciHub

Aplikasi Android untuk membaca manhwa dan komik lintas situs scanlation dengan pencarian pintar, unduhan offline massal, dan rak status baca.

## Fitur Utama
- **Pencarian Pintar & Preview**: Pencarian 2 tingkat (*Cocok dengan Kata Kunci* lalu *Terkait Tema*) dengan dukungan alias terjemahan Inggris/Korea dan AI Gemini, lengkap dengan lembar preview sebelum menyimpan.
- **Chip Tema Populer & Riwayat Pencarian**: Temukan judul dengan cepat lewat chip tema seperti *Reincarnation*, *Regression*, *Murim*, dan *Villainess*, serta riwayat pencarian lokal yang bisa dihapus kapan saja.
- **Reader Nyaman**: Mendukung *pinch-to-zoom* (hingga 3×), ketuk ganda untuk zoom cepat, preload bab berikutnya secara otomatis, mode tampilan Krem/Sepia/Gelap, dan ukuran font yang dapat digeser atau diketik langsung.
- **Unduh Offline Massal**: Pilih beberapa bab sekaligus dari halaman detail dan unduh berurutan dengan indikator progres dan tombol batal.
- **Rak Status Baca**: Kelompokkan koleksi ke dalam rak *Sedang Dibaca*, *Rencana Baca*, *Selesai*, dan *Ditunda*.
- **Sinkronisasi Cloud & Mode Tamu**: Masuk dengan Google (Firebase Firestore) atau gunakan mode tamu lokal (Room Database).
- **Cek Update Otomatis**: Memeriksa rilis APK terbaru di GitHub secara otomatis saat aplikasi dibuka, kembali aktif, dan setiap 30 menit.

## Cara Download & Install (APK)
1. Buka halaman **[Releases](../../releases)** di sisi kanan repositori ini.
2. Pada versi terbaru, buka bagian **Assets**.
3. Unduh file **`LuciHub-v*.apk`** (APK rilis resmi dari GitHub Actions).
4. Install file APK tersebut di perangkat Android kamu (izinkan *Install from unknown sources* jika diminta).

## Teknologi yang Digunakan
- **Bahasa:** Kotlin
- **UI:** Jetpack Compose & Material Design 3
- **Penyimpanan Lokal:** Room Database & DataStore
- **Backend & AI:** Firebase Auth, Cloud Firestore, & Firebase AI Logic (Gemini)
- **CI/CD:** GitHub Actions (automated unit/UI test, Android Lint, & release APK)
