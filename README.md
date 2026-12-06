# HP Monitor (tanpa root)

Pantau RAM, CPU, penyimpanan, baterai, suhu, dan jaringan secara real-time; bersihkan cache
dengan satu tap; dan batasi aplikasi di latar belakang dengan whitelist. Kotlin murni tanpa
library native, jadi jalan di Redmi 9C 32-bit (armeabi-v7a).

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
2. Buka tab **Actions** > **Build APK** (jalan otomatis saat push, atau klik *Run workflow*).
3. Setelah hijau, unduh artifact **HPMonitor-apk**, ekstrak, instal `app-debug.apk`.

Jika build gagal, salin log langkah "Build debug APK" yang merah.

## Persiapan di HP (sekali saja)
Tab **Bersihkan** menampilkan daftar persiapan dan hilang sendiri setelah semuanya aktif:
- Akses penyimpanan.
- Usage Access (untuk membaca ukuran cache per aplikasi).
- Aksesibilitas > HP Monitor (untuk menghapus cache aplikasi lain dan Force stop).
- MIUI: izin "Tampilkan jendela pop-up saat berjalan di latar belakang" (tombol *Izin MIUI*),
  Autostart, dan Hemat baterai > Tanpa batasan.

Setelah memperbarui APK dari versi lama, aktifkan ulang layanan Aksesibilitas (namanya berubah).

## Satu tap "Bersihkan sekarang"
1. Hapus cache eksternal semua aplikasi (`Android/data/*/cache`), thumbnail galeri, dan cache app ini.
2. Minta sistem membebaskan cache yang boleh dibuang (`StorageManager.allocateBytes`).
3. Hapus cache internal aplikasi (>= 2 MB, maksimal 30 terbesar) lewat Aksesibilitas, dengan layar
   progres dan tombol Batal. Android 10 tidak mengizinkan cara lain tanpa root.

Aksesibilitas hanya menekan tombol Hapus cache / Force stop. Tidak pernah menekan Hapus data.

## Kontrol latar belakang
- **Sweep** (`killBackgroundProcesses`): lunak, otomatis saat layar mati dan tiap 10 menit.
- **Force stop** (Aksesibilitas): keras, aplikasi baru jalan lagi setelah kamu membukanya.
  Mesin memakai polling 200 ms, batas waktu per aplikasi, dan berhenti sendiri jika gagal 3 kali berturut-turut.
- **ADB** (tombol *Salin ADB*): batasan permanen lewat PC.
  Batalkan: `adb shell cmd appops set PAKET RUN_ANY_IN_BACKGROUND allow` (dan `RUN_IN_BACKGROUND allow`).

Aplikasi sistem inti, launcher, keyboard, dialer, dan layanan push (gms, MIUI, Xiaomi) tidak pernah disentuh.
Jika label tombol di ROM-mu berbeda, tambahkan ke daftar di `AutoService.kt` (bagian companion object).

## Jika Force stop / Hapus cache gagal
Layanan Aksesibilitas membaca semua jendela (dialog dan popup MIUI ikut) dan mencatat isi layar
saat gagal. Ketuk **Salin diagnosa** (tab Bersihkan atau Latar belakang), lalu tempel hasilnya
ke chat agar label tombol di ROM-mu bisa ditambahkan ke `AutoService.kt`.

## Catatan versi ini
- Daftar cache hanya menampilkan aplikasi >= 2 MB dan lebih besar dari sisa setelah dibersihkan,
  jadi aplikasi yang sudah bersih tidak muncul lagi (muncul lagi hanya bila cache-nya tumbuh besar).
- Force stop diverifikasi lewat status "berhenti" milik sistem; bila belum, diulang sekali.
  Aplikasi yang tetap hidup dilaporkan. Kartu di layar Recent tidak berarti proses masih jalan.
- Chrome dan Play Store kini ikut dihentikan; jam/kalender, SMS default, dialer, keyboard, launcher,
  dan layanan inti MIUI/Google selalu dilindungi (agar alarm dan pesan tidak hilang).

## Layar Recent dan jeda penjaga
- Setelah Force stop, kartu aplikasi (di luar daftar izin) ikut dibuang dari layar Recent: pertama lewat aksi
  DISMISS bawaan, jika tidak ada maka kartu digeser ke atas. Kartu aplikasi dalam daftar izin dan kartu HP Monitor
  tidak disentuh. Matikan lewat saklar "Buang juga dari layar Recent".
- Jeda penjaga otomatis bisa diatur 1 sampai 1440 menit (kolom "Ulangi tiap"), lalu ketuk Terapkan.
- Aplikasi Google (googlequicksearchbox) selalu hidup lagi walau di-force-stop, jadi tidak dihentikan.

## Jika tombol Force stop abu-abu (tidak bisa ditekan)
- Paling sering artinya aplikasi memang tidak berjalan (MIUI mengabukannya).
- Bila aplikasi itu admin perangkat atau tampak punya layanan foreground aktif, ia dilaporkan sebagai "terlindungi"
  dan proses latar belakangnya tetap dimatikan lewat Sweep. Nonaktifkan admin di Setelan > Keamanan > Aplikasi admin
  perangkat agar Force stop bisa dipakai; layanan foreground dihentikan dari pengaturan aplikasinya.
- Tombol **Salin ADB** tetap berlaku untuk aplikasi seperti ini (membatasi aktivitas latar belakangnya secara permanen).

## Fitur tambahan
- **Deep clean** (tab Bersihkan): memindai seluruh penyimpanan lalu menampilkan kategori untuk dicentang:
  file sementara/log, cache dan thumbnail sisa, tempat sampah, folder kosong, sisa data aplikasi yang sudah
  dihapus (OBB dan installer APK tidak dicentang secara bawaan). Folder isi pengguna (DCIM, Download, dll.)
  hanya dicari file sementara yang pasti.
- **Jaga suhu** (tab Turbo): memantau suhu baterai; saat melewati batas, aplikasi latar belakang ditutup,
  kecerahan diturunkan (opsional) lalu dikembalikan, dan notifikasi peringatan muncul.
- **Mode Game (Turbo)** (tab Turbo): pilih game lalu Main. RAM dibersihkan, Jangan ganggu (hanya alarm, opsional),
  monitor suhu/CPU/RAM melayang, Wi-Fi tanpa hemat daya. Berakhir otomatis saat keluar dari game (butuh Usage Access).
  Tanpa root, CPU/GPU dan jaringan tidak bisa dipercepat; itu dilakukan Game Turbo bawaan MIUI.
- **Recent tanpa Aksesibilitas**: aplikasi biasa tidak bisa menghapus kartu Recent aplikasi lain (hanya aplikasi sistem
  seperti Keamanan MIUI yang bisa). Pakai tombol **Percepat MIUI** (membuka Keamanan MIUI). Cara otomatis di sini tetap
  memakai Aksesibilitas, dengan cadangan tombol X MIUI.

## Catatan: deteksi cheat pada game
Jendela mengambang (overlay) dan layanan Aksesibilitas yang aktif bisa dianggap alat curang oleh anti-cheat sebagian game
online (risiko peringatan atau banned; tidak ada jaminan aman). Karena itu monitor melayang mati secara bawaan dan statistik
(suhu, CPU, RAM) ditampilkan di notifikasi Turbo. Untuk game kompetitif, pertimbangkan juga mematikan layanan Aksesibilitas
HP Monitor selama bermain (Turbo sendiri tidak membutuhkannya).

## Layar Recent
Pembersihan Recent kini hanya memakai tombol X ("hapus semua") MIUI, lewat id/label tombol atau ketukan di posisinya.
X menutup semua kartu kecuali yang dikunci MIUI, jadi kunci kartu WhatsApp dan HP Monitor (tekan lama kartu > kunci).
