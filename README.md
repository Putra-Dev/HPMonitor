# HP Monitor (tanpa root)

Dashboard real-time (RAM, CPU, penyimpanan, baterai, suhu, jaringan), pembersih cache,
dan pengendali aplikasi latar belakang dengan whitelist. Kotlin murni, tanpa library
native, jadi jalan di Redmi 9C 32-bit (armeabi-v7a).

## Build lewat GitHub Actions
1. Buat repo GitHub kosong, lalu dari folder proyek ini:
   ```
   git init
   git add .
   git commit -m "init"
   git branch -M main
   git remote add origin https://github.com/USERNAME/REPO.git
   git push -u origin main
   ```
2. Buka tab **Actions** > workflow **Build APK** (jalan otomatis saat push, atau klik *Run workflow*).
3. Setelah hijau, buka run-nya, unduh artifact **HPMonitor-apk**, ekstrak, instal `app-debug.apk`.

Jika build gagal, salin log langkah "Build debug APK" yang merah.

## Izin yang perlu diberikan di HP
- **Penyimpanan**: saat menekan Scan/Bersihkan.
- **Usage Access** (tombol "Izin Usage" di tab Bersih): untuk melihat cache internal per aplikasi.
- **Aksesibilitas > HP Monitor**: hanya untuk tombol Force stop.
- **MIUI**: Keamanan > Izin > Mulai otomatis (Autostart) untuk HP Monitor; Info Aplikasi HP Monitor > Hemat baterai > Tanpa batasan; Izin lainnya > "Tampilkan jendela pop-up saat berjalan di latar belakang" = Izinkan (wajib agar Force stop bisa berpindah halaman).

## Tiga lapis kontrol latar belakang
1. **Sweep** (`killBackgroundProcesses`): lunak. Dijalankan otomatis saat layar mati dan tiap 10 menit. Aplikasi bisa hidup lagi lewat alarm/push.
2. **Force stop** (Aksesibilitas): keras. Aplikasi baru bisa jalan lagi setelah kamu membukanya. Layar harus menyala.
3. **ADB appops** (tombol "Salin ADB"): permanen sampai dibatalkan, perlu PC sekali.
   Batalkan: `adb shell cmd appops set PAKET RUN_ANY_IN_BACKGROUND allow` (dan `RUN_IN_BACKGROUND allow`).

Aplikasi sistem inti, launcher, keyboard, dialer, dan layanan push (gms, MIUI, Xiaomi) tidak pernah disentuh.
