# ML Controller

HP Android menjadi controller sentuh untuk Mobile Legends yang berjalan di MuMu (Windows). Satu jari di HP menjadi satu sentuhan di game. Tidak ada macro, auto-combo, atau otomatisasi.

> Proyek pribadi, tidak berafiliasi dengan Moonton, Mobile Legends: Bang Bang, atau NetEase MuMu. Baca [Batasan dan risiko](#batasan-dan-risiko) sebelum memakainya.

```
HP (APK)  ──WebSocket──▶  PC (server Node.js)  ──adb──▶  scrcpy-server 3.3.4 di MuMu
```

## 1. Jalankan server di PC

Perlu [Node.js](https://nodejs.org) 20 atau lebih baru, dan MuMu yang sudah terbuka.

```powershell
cd server
npm install     # cukup sekali
npm start
```

Terminal menampilkan QR, alamat, dan kode sesi. Biarkan terminal terbuka selama bermain; `Ctrl+C` untuk berhenti. Kode sesi baru dibuat setiap kali server dijalankan, dan koneksi tanpa kode yang benar ditolak.

Pengaturan ada di `server/config.json`:

| Kunci | Bawaan | Isi |
|---|---|---|
| `adb` | `127.0.0.1:16384` | alamat ADB MuMu |
| `port` | `8765` | port untuk HP |
| `videoSize` | `960` | sisi panjang video layar ML, 320 sampai 1920. `1280` lebih tajam, tetapi lebih berat untuk CPU PC dan kadang tersendat |
| `videoFps` | `60` | batas fps video, 10 sampai 60; `60` berarti mengikuti layar MuMu, jadi biarkan MuMu di 60 Hz |
| `videoLog` | `false` | `true` menulis keterlambatan gambar tiap 10 detik ke `server/video.log`, untuk mencari penyebab delay |
| `adbExe` | kosong | lokasi `adb.exe`; kosong berarti dicari sendiri (Android SDK, PATH, lalu bawaan MuMu). Tulis dengan garis miring biasa, misalnya `D:/Android/Sdk/platform-tools/adb.exe` |

Bisa juga sekali pakai: `npm start -- --adb 127.0.0.1:16416 --port 9000`.

**Windows Firewall.** Saat pertama kali dijalankan, Windows menanyakan izin untuk Node.js. Centang jaringan privat **dan** publik, karena USB tethering biasanya dianggap jaringan publik. Kalau terlanjur ditolak, jalankan ini di PowerShell sebagai Administrator untuk menghapus blokirnya dan mengizinkan port server:

```powershell
Get-NetFirewallApplicationFilter -Program (Get-Command node).Source | Get-NetFirewallRule | Where-Object Action -eq Block | Remove-NetFirewallRule
New-NetFirewallRule -DisplayName "ML Controller" -Direction Inbound -Action Allow -Protocol TCP -LocalPort 8765 -Profile Any -RemoteAddress LocalSubnet
```

## 2. Build APK

Perlu JDK 17 dan Android SDK dengan `platforms;android-37.2` dan `build-tools;36.0.0`. Variabel `ANDROID_HOME` harus menunjuk ke folder SDK.

```powershell
cd android
.\gradlew.bat assembleRelease
```

Hasilnya `android\app\build\outputs\apk\release\app-release.apk`. Pasang dengan salah satu cara:

- salin ke HP, buka berkasnya, lalu izinkan pemasangan dari sumber itu, atau
- nyalakan USB debugging di HP, colok kabel, lalu (`-d` memilih HP, bukan MuMu):

  ```powershell
  & "$env:ANDROID_HOME\platform-tools\adb.exe" -d install -r app\build\outputs\apk\release\app-release.apk
  ```

APK ditandatangani dengan kunci debug PC ini (`%USERPROFILE%\.android\debug.keystore`). Kalau nanti dibangun di PC lain, hapus dulu aplikasi yang lama dari HP. Layout yang tersimpan ikut terhapus.

Butuh Android 11 atau lebih baru.

## 3. Sambungkan HP

**USB tethering (disarankan).** Colok kabel dulu, baru nyalakan *USB tethering* di HP, lalu jalankan server.

- ColorOS 13: Settings > Connection & sharing > USB tethering
- ColorOS 14 dan 15: Settings > Connection & sharing > Personal hotspot > USB tethering

Matikan data seluler di HP selama tethering. Kalau tidak, Windows bisa memakai kuota HP untuk internet, termasuk untuk game di MuMu.

**USB debugging.** Tanpa tethering dan tanpa izin Windows Firewall.

1. Di HP, nyalakan *USB debugging* di Developer options, lalu colok kabelnya.
2. Kalau HP bertanya *Allow USB debugging?*, izinkan.
3. Server memasang jembatannya sendiri dan menampilkan alamat **`127.0.0.1:8765`** dengan keterangan *USB debugging*. Pindai QR, atau ketik alamat itu dan kode sesinya.

Alamat itu hanya berlaku untuk HP yang tercolok, dan selalu sama. Kalau `port` di `config.json` diganti, angkanya ikut berganti. Kabel yang dicabut memutus sambungan; setelah dicolok lagi, HP menyambung sendiri dalam beberapa detik. Kalau PC dan HP juga berada di WiFi yang sama, HP pindah ke WiFi selama kabelnya lepas; untuk kembali ke kabel, putuskan lalu sambungkan lagi.

**WiFi 5 GHz.** HP dan PC di jaringan yang sama. WiFi 2,4 GHz juga bisa, tetapi delay-nya sering melonjak.

Buka aplikasi ML Controller, tekan **Nyalakan kamera**, lalu arahkan ke QR di terminal. Tanpa kamera, ketik alamat dan kode yang tertulis di bawah QR. Kalau alamat PC berubah (misalnya tethering baru dinyalakan), server menampilkan QR baru.

## 4. Siapkan HP dan game (sekali saja)

**Di HP Oppo**, matikan gestur yang merebut sentuhan. Letak menu bisa sedikit berbeda; cari lewat kotak pencarian di Settings.

| Pengaturan | ColorOS 13 | ColorOS 14 dan 15 |
|---|---|---|
| Matikan *3-finger swipe down* dan *3-finger touch and hold* | Additional settings > Screenshot | Accessibility & convenience > Screenshot |
| Matikan *Split screen* | Special features > Split screen | Accessibility & convenience > Split View |
| Matikan *Smart Sidebar* | Special features | Special features |

**Di Mobile Legends**, Settings > Controls:

- *Skill Joystick Position*: **Tap Position**, supaya arah skill dihitung dari titik sentuh.
- *Cast Cancelling*: **Drag to "Cancel Cast"**, supaya skill hanya batal di lingkaran X.
- *Attack Method*: **Select Targeting**, supaya tombol Minion dan Turret muncul.
- *Auto-Upgrade*: matikan kalau memakai tombol +1, +2, dan +Ulti.

**Di MuMu**, biarkan *Tetap hidup di latar belakang* mati. Selama bermain dari HP, jangan klik mouse atau memakai key mapping di jendela MuMu: Android membatalkan jari yang sedang ditahan, dan joystick baru jalan lagi setelah jempol diangkat lalu ditekan ulang.

## 5. Bermain

- **Joystick**: letakkan jempol di mana saja di dalam lingkaran, lalu geser ke arah jalan.
- **Tap + geser** (skill, spell, attack; tombol dengan empat garis): tekan untuk tap, geser untuk mengarahkan. Selama digeser muncul lingkaran X merah. Geser jari ke sana lalu lepas untuk membatalkan skill.
- **Tap** (recall, regen, item, naik level, toko, sinyal): hanya tekan dan lepas.
- **Di luar tombol**: ketuk, tahan, atau geser seperti menyentuh layar ML langsung, misalnya menggeser map, menekan minimap, atau membuka chat. Lingkaran tipis muncul di bawah jari. Letaknya sama dengan latar *Screenshot ML*; pasang latar itu kalau ingin melihat ikonnya. Pinggiran 12 dp di sekeliling tombol tetap menekan tombol itu, supaya jempol yang meleset sedikit tidak menggeser map. Kalau sebuah tombol dipindah atau dihapus, tempat lamanya menjadi sentuhan langsung juga, jadi ikon ML di bawahnya tetap bisa tertekan.

**Toko dan menu.** Isi menu ML bisa berada di bawah tombol HP. Tekan ikon layar di tengah atas untuk masuk ke mode **Layar ML**: tombol disembunyikan dan bingkai di HP menampilkan layar ML langsung sebagai video.

1. Buka toko di ML, lalu tekan ikon layar.
2. Video muncul dalam sekitar satu detik. Bingkainya sudah bisa disentuh sebelum videonya datang.
3. Ketuk item, Beli, atau Jual tepat di gambarnya.
4. Tekan ikon layar lagi, sekarang di kiri atas, untuk memunculkan tombol. Gestur kembali juga bisa, tetapi hanya setelah bilah navigasi HP dimunculkan dengan mengusap dari tepi bawah.

Kalau videonya gagal, HP memakai gambar diam dan ikon panah melingkar muncul untuk mengambil gambar baru.

**Main sambil melihat ML di HP.** Pilih latar **ML langsung** (bagian 6). Videonya utuh di tengah layar, jadi tombol HP berada sedikit di luar ikon ML aslinya, dan sentuhan di luar tombol mengikuti letak videonya. Atur *Redup* kalau videonya mengganggu tombol.

Video hanya dikirim selama terlihat di HP. Suaranya tetap keluar dari PC.

Angka di tengah atas adalah delay HP ↔ PC bolak-balik. Ini belum termasuk waktu MuMu menggambar layar dan delay video.

Kalau aplikasi diminimalkan atau koneksi putus, semua sentuhan dilepas dan aplikasi menyambung ulang sendiri. Skill yang sedang diarahkan akan keluar saat dilepas, sama seperti mengangkat jari.

## 6. Mengatur tombol

Tekan ikon pensil di tengah atas, atau **Atur tombol tanpa menyambung** di layar awal.

- Ketuk tombol untuk memilih, geser untuk memindahkan, tarik bulatan emas untuk mengubah ukuran.
- Panel di samping berisi label, jenis, ukuran, sensitivitas, dan hapus.
- **Titik tujuan** membuka screenshot ML. Ketuk ikon yang dituju, lalu geser untuk menghaluskan. Posisi tombol di HP tidak berubah.
- **Area batal** menandai letak lingkaran X di ML.
- Ketuk tempat kosong untuk menutup panel dan menampilkan **Tambah**, **Deteksi**, **Latar**, dan **Layout awal**.
- Selama mengatur, latarnya screenshot ML yang terakhir diambil atau dipilih. Latar bermain terlihat saat panel **Latar** dibuka, dan dipakai lagi setelah selesai.
- Tidak ada yang tersimpan sebelum **Simpan** ditekan.

### Mengikuti HUD ML dari screenshot

Kalau letak atau ukuran tombol di ML diubah, titik tujuan bisa disesuaikan sekaligus:

1. Di ML, buka layar atur HUD (Settings > Interface > Custom UI > Customize), yaitu layar tempat tombol ML digeser. Pilih halaman **Skill 3**.
2. Di HP, masuk ke mode edit, tekan **Deteksi**, lalu **Ambil dari MuMu** atau **Pilih gambar**.
3. Periksa hasilnya. Lingkaran penuh akan dipakai, lingkaran putus-putus dilewati. Ketuk untuk menukar, geser kalau letaknya meleset. Tanda tanya berarti aplikasinya tidak yakin.
4. Tekan **Pakai**, lalu **Simpan**.

Yang berubah hanya titik tujuan, area batal, dan jarak geser joystick. Letak tombol di HP, tombol buatan sendiri, dan tombol yang ikonnya tidak ditemukan tetap seperti semula, dan namanya disebut di layar Deteksi. Kalau latar bermainnya *Screenshot ML*, gambar baru ini juga menjadi latarnya setelah disimpan. Gambarnya diproses di HP dan tidak dikirim ke mana pun.

- Pakai layar atur HUD, bukan screenshot saat bertanding: ikon skill di pertandingan berbeda untuk tiap hero, jadi yang bisa dikenali hanya sebagian, misalnya Attack dan Regen.
- Halaman Skill 4 di ML memakai ikon lain, jadi skill di halaman itu tidak dikenali. Halaman Skill 2 belum pernah dicoba.
- Gambarnya harus berbentuk sama dengan layar MuMu. Screenshot dari ML di HP ditolak karena letak tombolnya berbeda.
- Kalau panel di layar atur HUD menutupi sebuah ikon, geser panelnya dulu.

Tombol yang tidak dikenali bisa ditandai sendiri lewat **Titik tujuan**.

Selama belum ada screenshot, yang tampil gambar skema dengan lingkaran di letak ikon bawaan. Layout awal mengikuti HUD ML 1920×1080. Ikon yang tidak punya tombol (avatar Hero Lock, chat, kamera, ikon ungu di sebelah area batal) bisa disentuh langsung di tempatnya, atau ditambah sebagai tombol. Hero dengan empat skill memakai susunan tombol yang berbeda di ML, jadi titik tujuannya perlu ditandai ulang.

## Kalau bermasalah

| Gejala | Yang dicek |
|---|---|
| `MuMu tidak menjawab di 127.0.0.1:16384` | MuMu belum terbuka, atau port ADB-nya lain. Lihat di MuMu: menu kanan atas > Diagnosis Masalah > *Port debug ADB*. Pastikan Pengaturan > Lainnya > *Debug ADB* memakai *Aktifkan koneksi lokal* |
| HP: "PC tidak menjawab" | server belum jalan, HP dan PC beda jaringan, VPN di HP menyala, atau Firewall (bagian 1) |
| HP: "Kode sesi tidak cocok" | server sudah dijalankan ulang; pindai QR yang baru |
| Tersambung, tapi tombol tidak berpengaruh di ML | ML harus ada di depan. Kalau *Tetap hidup di latar belakang* menyala, ML berjalan di layar lain; matikan lalu mulai ulang MuMu |
| Sentuhan meleset | HUD ML berubah; jalankan **Deteksi** (bagian 6), atau tandai ulang titik tujuannya |
| Deteksi tidak menemukan ikon | gambarnya bukan layar atur HUD di ML, atau gambar ikonnya berubah setelah ML diperbarui; tandai lewat **Titik tujuan** |
| Menekan Beli atau Jual malah menjalankan skill | tombol HP menutupi menu ML; masuk ke mode Layar ML (bagian 5) |
| Gambar di mode Layar ML tidak bergerak | videonya gagal dan HP memakai gambar diam; keluar lalu masuk lagi ke mode Layar ML, dan lihat alasannya di terminal server |
| ML menjadi patah-patah saat video menyala | video dibuat oleh CPU PC; ubah `videoFps` di `server/config.json` menjadi `30`, lalu jalankan ulang server |
| Gambar di HP sesekali berhenti sebentar | lihat sebabnya di `adb -d logcat -s MlcVideo`: "gambar berhenti … ms". Kalau paketnya juga berjeda selama itu, penyebabnya PC, MuMu, atau sambungannya; kalau tidak, HP-nya. Layar MuMu yang memang diam lebih dari satu detik juga tercatat begini |
| Tombol sesekali terasa telat | lihat terminal server: "Gambar dari MuMu sempat telat …" berarti PC atau MuMu sedang berat. Kalau tidak ada, lihat `adb -d logcat -s MlcVideo MlcTouch`: "gambar tertahan di HP" berarti HP-nya sedang berat, dan MlcTouch mencatat tekanan yang tertahan atau diabaikan. Kalau keduanya bersih, periksa ping di dalam ML |
| Video tersendat di WiFi | pakai USB tethering; gambar yang terlambat sengaja dibuang supaya videonya tidak makin tertinggal |
| Semua sentuhan ditolak setelah server ditutup paksa (Task Manager, PC mati) saat jari menempel | mulai ulang MuMu; hentikan server dengan `Ctrl+C` supaya ini tidak terjadi |
| Tombol berhenti merespons setelah gestur sistem | angkat semua jari, lalu tekan lagi |
| Delay naik turun di WiFi | pakai kabel (USB tethering atau USB debugging), atau pastikan HP memakai WiFi 5 GHz |
| Alamat USB debugging tidak muncul di terminal | HP belum mengizinkan PC ini (lihat layar HP), kabelnya hanya untuk mengisi daya, atau HP sudah tersambung lewat jalur lain; alamat baru hanya dicari selama belum ada HP yang tersambung |

## Batasan dan risiko

- Satu HP dalam satu waktu. HP kedua dengan kode yang benar mengambil alih.
- Lima kali salah kode dari satu HP memblokir HP itu selama 30 detik. Semua HP yang lewat USB debugging dihitung sebagai satu.
- Maksimal 10 jari (batas scrcpy-server).
- Koneksi HP ↔ PC tidak dienkripsi. Pakai di jaringan sendiri.
- **Risiko akun.** Ketentuan Layanan Mobile Legends melarang "automated scripts, software, code or systems" yang berinteraksi dengan game. Aplikasi ini tidak mengotomatiskan apa pun dan tidak mengubah berkas game, tetapi tidak ditemukan pernyataan Moonton yang mengizinkan controller seperti ini. Risikonya ditanggung sendiri.

## Untuk pengembang

```
docs/protokol.md    format pesan HP ↔ PC dan pesan sentuh scrcpy
server/src          index (mulai), emulator (sambungan MuMu), phone-server (WebSocket), video,
                    touch-state (jari aktif), scrcpy-session, scrcpy-protocol, lifecycle, network,
                    usb-debugging (jembatan adb), session
server/vendor       scrcpy-server 3.3.4, SHA-256 dicek setiap server dimulai
android/app/src     link (koneksi), pad (layout dan perutean sentuhan), detect (pencari ikon HUD),
                    video (decoder), store, ui
```

```powershell
cd server;  npm test                          # tes server
cd android; .\gradlew.bat testDebugUnitTest   # tes APK
```

Lama decode video di HP tercatat di logcat: `adb -d logcat -s MlcVideo`. Delay sampai benar-benar tampil dibaca dengan `adb -d shell dumpsys SurfaceFlinger --latency '<nama lapisan SurfaceView>'`: selisih kolom kedua dan pertama, dalam nanodetik. Lama deteksi ikon ada di `MlcDeteksi`.

Pola ikon untuk **Deteksi** (`android/app/src/main/res/raw/ikon_ml.bin`) dibuat dari satu screenshot layar atur HUD 1920×1080 dengan susunan bawaan. Kalau ML mengganti gambar ikonnya, ambil screenshot baru, sesuaikan letak ikon di `HudIcon.kt` dan batasnya di `PatternMaker.kt`, lalu buat ulang:

```powershell
cd android
$env:POLA_DARI = "D:\gambar\hud.png"
.\gradlew.bat testDebugUnitTest --tests "*PatternMaker" --rerun
```

Tes deteksi ikon butuh screenshot layar atur HUD itu di `lokal/ml_default.jpg` (JPG, 1920×1080, susunan bawaan). Gambarnya milik Moonton, jadi tidak disertakan; tanpa berkas itu tesnya dilewati.

## Lisensi

Kode proyek ini berlisensi [MIT](LICENSE). Komponen lain memakai lisensinya masing-masing:

- scrcpy-server: Apache 2.0 (`server/vendor/LICENSE-scrcpy.txt`)
- IBM Plex: SIL OFL 1.1 (`android/licenses`)
- ikon Lucide: ISC (`android/licenses`)

Mobile Legends: Bang Bang beserta ikon dan namanya milik Moonton. `ikon_ml.bin` berisi titik tepi dan contoh warna yang diukur dari ikon HUD-nya supaya tombol Deteksi bisa mengenalinya, bukan gambarnya, dan tidak termasuk dalam lisensi MIT di atas.
