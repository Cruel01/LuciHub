# LuciHub

Aplikasi Android buat baca manhwa dan komik dari berbagai situs scanlation dalam satu tempat. Dilengkapi pencarian pintar, download offline, dan rak baca biar koleksi kamu tetap rapi.

> Minimal **Android 8.0 (API 26)** ke atas.

## Fitur Utama

- **Pencarian Pintar & Preview**: Pencarian 2 tingkat (*Cocok dengan Kata Kunci* lalu *Terkait Tema*) dengan bantuan AI Gemini. Kamu juga bisa lihat preview judulnya dulu sebelum disimpan ke koleksi.
- **Tema Populer & Riwayat Pencarian**: Cari judul lebih cepat lewat chip tema cerita, plus riwayat pencarian lokal yang bisa kamu hapus kapan aja.
- **Reader yang Nyaman**: Bisa *pinch-to-zoom* sampai 3×, ketuk dua kali buat zoom cepat, preload chapter berikutnya otomatis, pilihan mode Krem / Sepia / Gelap, dan ukuran teks yang bisa digeser atau diketik langsung.
- **Download Offline**: Pilih beberapa chapter sekaligus dari halaman detail dan download berurutan lengkap dengan progres & tombol batal. Gambarnya beneran disimpan lokal di HP biar bisa dibaca tanpa internet, dan data chapter lama tetap aman kalau download gagal di tengah jalan.
- **Rak Status Baca**: Rapikan koleksi kamu ke rak *Sedang Dibaca*, *Rencana Baca*, *Selesai*, atau *Ditunda*.
- **Sync Cloud & Mode Tamu**: Bisa login pakai Google buat sinkronisasi cloud, atau langsung pakai Mode Tamu kalau mau lebih simpel.
- **Backup & Preferensi**: Pengaturan reader dan koleksi punya backup JSON & dukungan Auto Backup Android (catatan: file gambar offline tidak ikut masuk ke backup JSON biar ukurannya tetap ringan).
- **Cek Update Otomatis**: Aplikasi otomatis ngecek rilis APK terbaru di GitHub saat dibuka, pas balik aktif, dan setiap 30 menit.

## Cara Download & Install (APK)

1. Buka halaman **[Releases](../../releases)** di sisi kanan repo ini.
2. Pilih rilis yang bertanda **Latest** (hindari yang bertanda *Prerelease* kalau mau update rutin biar tanda tangan aplikasinya nggak bentrok).
3. Di bagian **Assets**, download file **`LuciHub-v*.apk`**.
4. Install APK di HP Android kamu. Kalau diminta izin *Install from unknown sources*, aktifkan dulu buat browser atau file manager yang kamu pakai.

## Teknologi yang Dipakai

| Bagian | Teknologi |
| :--- | :--- |
| Bahasa & UI | Kotlin, Jetpack Compose, Material Design 3 |
| Penyimpanan Lokal | Room Database (migrasi aman) & DataStore |
| Jaringan & Gambar | OkHttp, Retrofit, Moshi, Coil |
| Backend & AI | Firebase Auth, Cloud Firestore, Firebase AI Logic (Gemini) |
| Build & CI/CD | R8/ProGuard & GitHub Actions (unit test, Android Lint, release APK) |

## Catatan Build Rilis (GitHub Actions)

Kalau mau bikin rilis publik yang aman buat di-update langsung di atas versi lama, pastikan secret berikut sudah dipasang di repo GitHub:

- **`RELEASE_KEYSTORE_BASE64`**, **`STORE_PASSWORD`**, **`KEY_PASSWORD`**, dan **`KEY_ALIAS`** — biar APK ditandatangani pakai keystore tetap (kalau belum diisi, build otomatis ditandai sebagai *Prerelease*).
- **`GOOGLE_SERVICES_JSON`** — opsional, buat mengaktifkan login Google dan sinkronisasi Firebase (tanpa ini, APK tetap bisa dipakai lewat Mode Tamu).
