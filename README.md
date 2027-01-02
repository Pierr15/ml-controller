# ML Controller

HP Android menjadi controller sentuh untuk Mobile Legends yang berjalan di MuMu (Windows). Satu jari di HP menjadi satu sentuhan di game. Tidak ada macro, auto-combo, atau otomatisasi.

Untuk HP Android 9 ke atas, apa pun mereknya. Sejauh ini baru diuji di satu HP sungguhan (Android 15). Android 9 dan 10 masih percobaan: aplikasinya sudah dicoba di HP tiruan, tetapi belum untuk bermain di HP aslinya. Kalau ada yang tidak jalan di HP-mu, tulis merek, tipe, dan versi Android-nya di [Issues](https://github.com/Pierr15/ml-controller/issues).

> Proyek pribadi, tidak berafiliasi dengan Moonton, Mobile Legends: Bang Bang, atau NetEase MuMu. Baca [Batasan dan risiko](#batasan-dan-risiko) sebelum memakainya.

```
HP (APK)  ──WebSocket──▶  PC (jendela + server Node.js)  ──adb──▶  scrcpy-server 3.3.4 di MuMu
```

## 1. Pasang di PC

Perlu Windows 11, atau Windows 10 versi 1903 ke atas (64-bit), dan [MuMu](https://www.mumuplayer.com/).

1. Unduh `ML-Controller-….exe` dari halaman [Releases](https://github.com/Pierr15/ml-controller/releases/latest), lalu buka.
2. Kalau muncul peringatan biru *Windows protected your PC*, tekan **More info**, lalu **Run anyway**. Peringatan itu muncul karena pemasangnya tidak memakai sertifikat berbayar.
3. Pilih **Yes** saat Windows meminta izin Administrator. Izin itu dipakai untuk Windows Firewall, supaya HP di jaringan yang sama bisa tersambung.
4. Pilih bahasa pemasangnya, Inggris atau Indonesia. Aplikasinya sendiri berbahasa Indonesia.

Jendelanya menampilkan kode 4 angka, QR, dan bagian mana yang belum siap. Kalau jendelanya ditutup, ML Controller tetap menyala di dekat jam; untuk mematikannya, klik kanan ikonnya, lalu pilih **Keluar**.

Kode sesinya baru setiap kali aplikasi dibuka, dan koneksi tanpa kode yang benar ditolak. Pengaturan disimpan di `%APPDATA%\ML Controller`. Menghapus aplikasinya lewat Settings > Apps ikut menghapus izin Firewall dan pengaturannya.

## 2. Pasang di HP

Aplikasi HP sudah ada di dalam aplikasi PC, jadi tidak perlu diunduh terpisah.

1. Di HP, buka Settings > About phone, lalu ketuk *Build number* 7 kali. Menu *Developer options* akan muncul; nyalakan *USB debugging* di dalamnya.
2. Buka **Pasang ke HP** di jendela PC, colok kabelnya, lalu tekan *Allow* saat HP bertanya.
3. Tekan **Pasang ke HP**.

Nama dan letak menunya berbeda di tiap merek. Yang paling cepat, ketik *build number* atau *USB debugging* di kotak pencarian Settings. Beberapa yang sering membingungkan:

- **Samsung**: *Build number* ada di About phone > Software information.
- **Xiaomi, Redmi, POCO**: yang diketuk *MIUI version* atau *OS version*, dan *Developer options* ada di Additional settings. Nyalakan juga *Install via USB*, karena sebagian tipe menolak pemasangan tanpa itu.
- **Oppo, Realme**: *Developer options* ada di Additional settings.
- **Huawei, Honor**: kalau HP tidak terbaca, pilih *Transfer files* saat kabelnya dicolok, atau nyalakan juga *Allow ADB debugging in charge only mode* di Developer options.

Kalau versi di HP sudah ketinggalan, tombol yang sama memperbaruinya. Susunan tombol tidak hilang, kecuali kalau halaman itu meminta aplikasi lama dihapus dulu. Ekspor profilnya sebelum menekan **Hapus aplikasi lama**.

## 3. Sambungkan HP

**Kabel USB (paling mudah).** Memakai *USB debugging* yang sudah dinyalakan saat memasang, jadi tidak perlu tethering, WiFi, atau izin Windows Firewall.

1. Colok kabelnya. Kalau HP bertanya *Allow USB debugging?*, izinkan.
2. Di aplikasi HP, tekan **Kabel USB**. Alamat dan kodenya terisi sendiri, lalu HP tersambung.

Kalau kabelnya baru dicolok, HP mencoba sampai sekitar 8 detik. Kalau aplikasi di HP atau di PC masih versi 1.6.0 atau lebih lama, hanya alamatnya yang terisi dan kodenya diketik sendiri.

Alamat yang diisinya, `127.0.0.1`, hanya berlaku untuk HP yang tercolok, dan selalu sama. Kalau port-nya diganti, ketik sendiri `127.0.0.1:` dan port barunya sekali, setelah itu tombol **Kabel USB** mengingatnya. Kabel yang dicabut memutus sambungan; setelah dicolok lagi, HP menyambung sendiri dalam beberapa detik. Kalau alamatnya dulu dipindai dari QR dan PC dan HP berada di WiFi yang sama, HP pindah ke WiFi selama kabelnya lepas; untuk kembali ke kabel, putuskan, lalu tekan **Kabel USB** lagi.

**USB tethering.** Pilihan lain lewat kabel, kalau *USB debugging* tidak ingin dibiarkan menyala. Colok kabelnya dulu, baru nyalakan *USB tethering*: menunya biasanya abu-abu selama kabel belum tercolok. Letaknya di pengaturan hotspot, atau cari *USB tethering* di kotak pencarian Settings. Alamatnya muncul di jendela PC.

Matikan data seluler di HP selama tethering. Kalau tidak, Windows bisa memakai kuota HP untuk internet, termasuk untuk game di MuMu.

**WiFi 5 GHz.** HP dan PC di jaringan yang sama. WiFi 2,4 GHz juga bisa, tetapi delay-nya sering melonjak.

Untuk USB tethering dan WiFi, buka aplikasi ML Controller, lalu ketik alamat dan kode yang tampil di PC:

- Alamat terakhir sudah terisi, jadi biasanya cukup 4 angka kodenya. Angka keempat langsung menyambung.
- Ketuk isian alamat untuk menggantinya. Titiknya muncul sendiri, dan menahan tombol hapus mengosongkan isian.
- Port `8765` tidak perlu diketik. Port lain ditulis setelah titik dua, misalnya `192.168.1.3:9000`.
- Tombol **QR** di keypad membuka kamera untuk memindai QR di layar PC.

Kalau alamat PC berubah (misalnya tethering baru dinyalakan), PC menampilkan alamat dan QR baru.

## 4. Siapkan HP dan game (sekali saja)

**Di HP**, matikan gestur yang merebut sentuhan. Tidak semua HP punya semuanya, dan namanya berbeda di tiap merek; cari kata kuncinya di kotak pencarian Settings.

| Yang dimatikan | Kenapa | Kata kunci |
|---|---|---|
| Gestur tiga jari, misalnya untuk screenshot | bermain sering memakai tiga jari sekaligus, dan HP mengiranya gestur | *3 fingers*, *three-finger*, *screenshot* |
| Gestur layar terbelah | sama, usapan beberapa jari dianggap membelah layar | *split screen* |
| Panel samping | gagangnya di tepi layar menangkap jempol | *Smart Sidebar* (Oppo, Realme), *Edge panels* (Samsung), *sidebar* |

HP yang punya mode game bisa menganggap ML Controller sebagai game. Itu tidak masalah, tetapi matikan fitur yang meredupkan layar atau mengunci sentuhan saat game dianggap tidak dimainkan.

Di Android 9, beberapa merek punya gestur kembali buatan sendiri yang tidak bisa dicegah aplikasi. Kalau joystick sering terputus di tepi layar, pakai navigasi tiga tombol.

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

**Toko dan menu.** Isi menu ML bisa berada di bawah tombol HP. Tekan ikon layar di bilah kontrol untuk masuk ke mode **Layar ML**: tombol disembunyikan dan bingkai di HP menampilkan layar ML langsung sebagai video.

1. Buka toko di ML, lalu tekan ikon layar.
2. Video muncul dalam sekitar satu detik. Bingkainya sudah bisa disentuh sebelum videonya datang.
3. Ketuk item, Beli, atau Jual tepat di gambarnya.
4. Tekan **Tombol** di kiri atas untuk kembali. Tombol atau gestur kembali juga bisa, tetapi hanya setelah bilah navigasi HP dimunculkan: usap dari tepi bawah kalau memakai navigasi gestur, atau dari tepi atas kalau memakai navigasi tiga tombol.

Kalau videonya gagal, HP memakai gambar diam dan ikon panah melingkar muncul untuk mengambil gambar baru.

**Main sambil melihat ML di HP.** Pilih latar **ML langsung** (bagian 6). Videonya utuh di tengah layar, jadi tombol HP berada sedikit di luar ikon ML aslinya, dan sentuhan di luar tombol mengikuti letak videonya. Atur *Redup* kalau videonya mengganggu tombol.

**Mengetik.** Di mode Layar ML dan latar ML langsung, keyboard HP muncul sendiri saat ML meminta tulisan, misalnya setelah kolom chat diketuk. Tulis di kotak di atas layar, lalu tekan **Selesai**: tulisannya masuk ke ML dan Enter ditekan.

- Kalau kotaknya kosong, tombol hapus menghapus tulisan yang sudah ada di ML.
- Gambar ML yang masih terlihat tetap bisa disentuh selama keyboard terbuka.
- Keyboard yang tertutup bisa dibuka lagi dengan mengetuk kolomnya di ML, atau ikon keyboard di kiri mode Layar ML. Ikon itu juga untuk MuMu dengan Android 12, yang tidak memberi tahu kapan keyboard dibutuhkan.
- Yang bisa dikirim hanya huruf, angka, dan tanda baca biasa, tanpa emoji.
- HP yang lambat membuka keyboard bawaannya bisa memakai **Keyboard ML Controller**: tahan ikon keyboard di mode Layar ML, lalu pilih. Keyboard ini langsung terbuka, tetapi tidak punya saran kata, koreksi otomatis, atau ketik geser. Pilihannya diingat, dan berlaku juga di latar ML langsung.

Video hanya dikirim selama terlihat di HP. Suaranya tetap keluar dari PC.

**Bilah kontrol.** Bilah di tengah atas berisi delay, ikon Layar ML, dan menu titik tiga untuk **Profil**, **Atur**, dan **Putuskan**. Panah ganda di ujung kirinya menyembunyikan bilah itu menjadi gagang tipis di tepi kiri:

- Ketuk gagangnya, atau tarik ke kanan, untuk membuka bilahnya. Sentuhan di tempat lain menutupnya lagi dan tetap sampai ke game.
- Geser gagangnya naik atau turun kalau menutupi tombol, atau berebut tempat dengan panel samping bawaan HP.
- Panah ke atas di bilah itu mengembalikannya ke tengah atas.
- Gagangnya memerah kalau delay di atas 60 ms. Kalau sambungannya putus, bilahnya muncul lagi di atas sampai tersambung.

Angka di bilah itu adalah delay HP ↔ PC bolak-balik. Ini belum termasuk waktu MuMu menggambar layar dan delay video.

Kalau aplikasi diminimalkan atau koneksi putus, semua sentuhan dilepas dan aplikasi menyambung ulang sendiri. Skill yang sedang diarahkan akan keluar saat dilepas, sama seperti mengangkat jari.

## 6. Mengatur tombol

Buka menu di bilah kontrol lalu tekan **Atur**, atau tekan **Atur tombol tanpa menyambung** di layar awal.

- Ketuk tombol untuk memilih, geser untuk memindahkan, tarik bulatan emas untuk mengubah ukuran.
- Panel di samping berisi nama, jenis, ukuran, sensitivitas, titik tujuan, dan hapus.
- **Titik tujuan** membuka screenshot ML. Ketuk ikon yang dituju, lalu geser untuk menghaluskan. Posisi tombol di HP tidak berubah.
- Ketuk tempat kosong untuk menutup panel dan menampilkan **Tambah**, **Deteksi**, **Latar**, dan **Lainnya**.
- Di **Lainnya**, **Profil** membuka daftar profil, **Area batal** menandai letak lingkaran X di ML untuk semua tombol, dan **Layout awal** mengembalikan semua tombol.
- Selama mengatur, latarnya screenshot ML yang terakhir diambil atau dipilih. Latar bermain terlihat saat panel **Latar** dibuka, dan dipakai lagi setelah selesai.
- Tidak ada yang tersimpan sebelum **Simpan** ditekan.

### Profil

Satu profil berisi satu susunan tombol lengkap dengan titik tujuan, area batal, dan pilihan latarnya, misalnya satu untuk hero biasa dan satu untuk hero dengan empat skill. Susunan dari versi sebelum ada profil menjadi profil **Utama**.

- Saat bermain, buka menu di bilah kontrol lalu tekan **Profil**. Tanpa PC, tekan **Atur tombol tanpa menyambung** di layar awal, lalu **Lainnya** dan **Profil**.
- Ketuk nama profil untuk memakainya. Semua sentuhan di ML dilepas dulu, jadi jempol yang masih menahan joystick perlu diangkat lalu ditekan lagi.
- **Tambah** membuat profil dengan layout awal. Titik tiga di tiap profil berisi **Ganti nama**, **Duplikat**, **Ekspor**, dan **Hapus**. Profil terakhir tidak bisa dihapus.
- Screenshot ML dipakai bersama oleh semua profil. Latar *Gambar sendiri* milik tiap profil.

**Ekspor dan impor.** **Ekspor semua**, atau **Ekspor** di satu profil, menyimpan susunannya sebagai file JSON di tempat yang dipilih, misalnya folder Download atau Google Drive. **Impor** menambahkan isi file itu ke daftar tanpa mengubah profil yang sudah ada; nama yang sama diberi nomor. File yang rusak ditolak seluruhnya.

Gambar tidak ikut diekspor. Profil dengan latar *Gambar sendiri* berlatar hitam sampai gambarnya dipilih lagi lewat **Atur**, lalu **Latar**.

Menghapus aplikasi dari HP menghapus semua profil, jadi ekspor dulu kalau masih dibutuhkan.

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

Selama belum ada screenshot, yang tampil gambar skema dengan lingkaran di letak ikon bawaan. Layout awal mengikuti HUD ML 1920×1080. Ikon yang tidak punya tombol (avatar Hero Lock, chat, kamera, ikon ungu di sebelah area batal) bisa disentuh langsung di tempatnya, atau ditambah sebagai tombol. Hero dengan empat skill memakai susunan tombol yang berbeda di ML, jadi titik tujuannya perlu ditandai ulang; buat profil sendiri untuk itu.

## Kalau bermasalah

Buka **Periksa masalah** di jendela PC. Halaman itu memeriksa MuMu, HP, dan Windows Firewall, lalu menjelaskan cara memperbaikinya. Tabel ini untuk yang tidak terbaca di sana.

| Gejala | Yang dicek |
|---|---|
| MuMu menolak sambungan | pastikan Pengaturan > Lainnya > *Debug ADB* memakai *Aktifkan koneksi lokal* |
| PC meminta aplikasi lama di HP dihapus | versi barunya ditandatangani dengan kunci lain, dan Android tidak mengizinkannya menimpa yang lama. [Ekspor profilnya](#profil) dulu, baru hapus; setelah versi baru terpasang, impor lagi |
| Pemasangan ditolak HP | lihat layar HP dan tekan *Install* kalau ditanya; di Xiaomi, Redmi, dan POCO nyalakan *Install via USB* di Developer options |
| HP: "PC tidak menjawab" | ML Controller di PC belum dibuka, HP dan PC beda jaringan, VPN di HP menyala, atau Firewall |
| HP: "Kode sesi tidak cocok" | ML Controller di PC sudah dibuka ulang; ketik kode yang baru, atau tekan **Kabel USB** kalau HP-nya tercolok |
| HP: "Versi di HP dan PC berbeda", atau aplikasinya meminta kode 6 huruf | perbarui lewat **Pasang ke HP** di PC |
| HP: "Terlalu banyak kode salah" | tunggu sampai hitungan mundurnya habis, atau buka ulang ML Controller di PC untuk menghapus blokirnya. Lewat kabel, tekan **Kabel USB** saja |
| Tersambung, tapi tombol tidak berpengaruh di ML | ML harus ada di depan. Kalau *Tetap hidup di latar belakang* menyala, ML berjalan di layar lain; matikan lalu mulai ulang MuMu |
| Sentuhan meleset | HUD ML berubah; jalankan **Deteksi** (bagian 6), atau tandai ulang titik tujuannya |
| Deteksi tidak menemukan ikon | gambarnya bukan layar atur HUD di ML, atau gambar ikonnya berubah setelah ML diperbarui; tandai lewat **Titik tujuan** |
| Menekan Beli atau Jual malah menjalankan skill | tombol HP menutupi menu ML; masuk ke mode Layar ML (bagian 5) |
| Gambar di mode Layar ML tidak bergerak | videonya gagal dan HP memakai gambar diam; keluar lalu masuk lagi ke mode Layar ML, dan lihat alasannya di HP |
| Keyboard HP tidak muncul sendiri saat chat ML dibuka | masuk ke mode Layar ML lalu tekan ikon keyboard di kiri. Kalau ikonnya tidak ada, aplikasi PC-nya lebih lama dari 1.8.0 |
| ML menjadi patah-patah saat video menyala | video dibuat oleh CPU PC; pilih **30 fps** di Pengaturan, lalu buka lagi videonya |
| Gambar di HP sesekali berhenti sebentar | lihat sebabnya di `adb -d logcat -s MlcVideo`: "gambar berhenti … ms". Kalau paketnya juga berjeda selama itu, penyebabnya PC, MuMu, atau sambungannya; kalau tidak, HP-nya. Layar MuMu yang memang diam lebih dari satu detik juga tercatat begini |
| Tombol sesekali terasa telat | nyalakan **Catat keterlambatan gambar** di Pengaturan, main sebentar, lalu buka catatannya: angka telat yang besar berarti PC atau MuMu sedang berat. Kalau tidak, lihat `adb -d logcat -s MlcVideo MlcTouch`: "gambar tertahan di HP" berarti HP-nya sedang berat, dan MlcTouch mencatat tekanan yang tertahan atau diabaikan. Kalau keduanya bersih, periksa ping di dalam ML |
| Video tersendat di WiFi | pakai kabel; gambar yang terlambat sengaja dibuang supaya videonya tidak makin tertinggal |
| Semua sentuhan ditolak setelah ML Controller ditutup paksa (Task Manager, PC mati) saat jari menempel | mulai ulang MuMu; tutup lewat **Keluar** supaya ini tidak terjadi |
| Tombol berhenti merespons setelah gestur sistem | angkat semua jari, lalu tekan lagi |
| HP sering menyambung ulang lewat kabel | jalur USB-nya berkedip walaupun kabelnya terlihat aman. Coba kabel data lain, lalu port USB lain di PC. Jam putusnya tercatat di `%APPDATA%\ML Controller\catatan-sambungan.txt` |
| Delay naik turun di WiFi | pakai kabel, atau pastikan HP memakai WiFi 5 GHz |
| Kartu "Kabel belum siap" tidak berubah setelah HP dicolok | HP belum mengizinkan PC ini (lihat layar HP), kabelnya hanya untuk mengisi daya, atau HP sudah tersambung lewat jalur lain; alamat baru hanya dicari selama belum ada HP yang tersambung |

## Batasan dan risiko

- Satu HP dalam satu waktu. HP kedua dengan kode yang benar mengambil alih.
- Lima kali salah kode dari satu perangkat memblokirnya 30 detik. Kalau terulang, blokirnya memanjang sampai 10 menit, jadi satu perangkat butuh sekitar 14 hari untuk mencoba semua kode 4 angka. Hitungannya hilang setelah kode benar, atau satu jam tanpa salah. Penjagaan ini per alamat IP; di jaringan yang tidak dipercaya, pakai kabel.
- Lewat USB debugging blokirnya selalu 30 detik, dan semua HP lewat jalur itu dihitung sebagai satu. Halaman web di PC tidak bisa ikut mencoba, karena sambungan dari peramban ditolak.
- Selama ada HP yang tercolok dengan USB debugging, kode sesinya bisa diminta lewat kabel. Perangkat lain di jaringan dan halaman web tidak bisa memintanya, tetapi aplikasi lain di HP itu, program lain di PC, dan aplikasi di dalam MuMu bisa.
- Maksimal 10 jari (batas scrcpy-server).
- Koneksi HP ↔ PC tidak dienkripsi, termasuk tulisan yang diketik di HP. Pakai di jaringan sendiri, dan jangan mengetik kata sandi lewat WiFi umum.
- **Risiko akun.** Ketentuan Layanan Mobile Legends melarang "automated scripts, software, code or systems" yang berinteraksi dengan game. Aplikasi ini tidak mengotomatiskan apa pun dan tidak mengubah berkas game, tetapi tidak ditemukan pernyataan Moonton yang mengizinkan controller seperti ini. Risikonya ditanggung sendiri.

## Untuk pengembang

### Server lewat terminal

Server bisa dipakai tanpa jendela, dan fungsinya sama. Jangan dijalankan bersamaan dengan aplikasi PC, karena keduanya memakai port yang sama.

Perlu [Node.js](https://nodejs.org) 20 atau lebih baru, dan MuMu yang sudah terbuka.

```powershell
cd server
npm install     # cukup sekali
npm start
```

Terminal menampilkan QR, alamat, dan kode sesi 4 angka. Biarkan terminal terbuka selama bermain; `Ctrl+C` untuk berhenti. Kode sesi baru dibuat setiap kali server dijalankan, dan koneksi tanpa kode yang benar ditolak.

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

### APK

Perlu JDK 17 dan Android SDK dengan `platforms;android-37.2` dan `build-tools;36.0.0`. Variabel `ANDROID_HOME` harus menunjuk ke folder SDK.

```powershell
cd android
.\gradlew.bat assembleRelease
```

APK rilis hanya bisa dibuat setelah [kunci tanda tangannya](#kunci-tanda-tangan) disiapkan. Untuk mencoba kodenya saja, pakai `assembleDebug`, yang memakai kunci debug PC ini dan tidak butuh persiapan. HP yang sudah memakai versi berkunci baru menolak APK debug itu, jadi di sana pakai APK rilis.

Pembuatannya gagal kalau ada kode yang memakai fungsi Android yang lebih baru dari Android 9 tanpa cadangan.

Hasilnya `android\app\build\outputs\apk\release\app-release.apk`. Pasang dengan salah satu cara:

- salin ke HP, buka berkasnya, lalu izinkan pemasangan dari sumber itu, atau
- nyalakan USB debugging di HP, colok kabel, lalu (`-d` memilih HP, bukan MuMu):

  ```powershell
  & "$env:ANDROID_HOME\platform-tools\adb.exe" -d install -r app\build\outputs\apk\release\app-release.apk
  ```

### Kunci tanda tangan

Android hanya mau memperbarui aplikasi dengan APK yang ditandatangani kunci yang sama, atau kunci penerusnya. Kalau kunci atau passwordnya hilang, semua pemakai harus menghapus aplikasinya dulu. Simpan cadangan keduanya di luar PC ini, di tempat yang terpisah.

Buat kuncinya sekali saja. `keytool` akan menanyakan password, yang tidak terlihat selama diketik:

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -keystore "$env:USERPROFILE\ml-controller-rilis.jks" -alias ml-controller -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=ML Controller"
```

Isi `-dname` terbaca oleh siapa pun yang punya APK-nya, jadi jangan menulis nama asli atau email di sana.

Lalu buat berkas `android/kunci-rilis.txt`. Berkas itu diabaikan git. Isinya dipakai apa adanya, tanpa tanda kutip:

```
berkas=C:\Users\nama\ml-controller-rilis.jks
alias=ml-controller
password=...
```

Tiap baris bisa diganti variabel lingkungan: `MLC_KEYSTORE`, `MLC_KEY_ALIAS`, dan `MLC_KEYSTORE_PASSWORD`. Kalau dua-duanya ada, variabel lingkungan yang dipakai.

Terakhir, buat silsilah kuncinya, juga sekali saja. Isinya pernyataan dari kunci debug PC ini, yang menandatangani semua rilis sampai 1.9.1, bahwa kunci baru adalah penerusnya. Berkat itu HP menerima versi baru sebagai pembaruan biasa. Jalankan dari folder `android`. Yang ditanyakan password kunci baru:

```powershell
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" rotate --out silsilah-kunci.bin --old-signer --ks "$env:USERPROFILE\.android\debug.keystore" --ks-pass pass:android --new-signer --ks "$env:USERPROFILE\ml-controller-rilis.jks"
```

Commit `silsilah-kunci.bin` ke repo. Isinya hanya sertifikat, sama dengan yang ikut di setiap APK, dan tidak bisa dipakai untuk menandatangani.

Tanpa kunci dan silsilah yang benar, `assembleRelease` berhenti di awal dan menyebut apa yang kurang. Kunci debug tidak pernah dipakai sebagai gantinya. Tes dan `lintRelease` tetap bisa dijalankan.

Urutan berpindah ke kunci baru ada di [docs/ganti-kunci.md](docs/ganti-kunci.md).

### Aplikasi PC dan pemasangnya

Perlu .NET SDK 9, [Inno Setup](https://jrsoftware.org/isinfo.php) 6.5.2 atau lebih baru, Node.js 64-bit, dan APK rilis dari langkah di atas. Versi di `desktop/MlController.csproj`, `server/package.json`, dan `android/app/build.gradle.kts` harus sama.

```powershell
cd server;  npm install
cd ..\desktop
node build.mjs    # hasilnya dist\ML-Controller-<versi>.exe
```

Selama mengembangkan, cukup `dotnet run`: aplikasinya memakai folder `server` di proyek ini dan Node.js yang terpasang di PC.

### Isi repo

```
docs/protokol.md    format pesan HP ↔ PC dan pesan sentuh scrcpy
docs/jendela.md     format pesan jendela PC ↔ server
docs/ganti-kunci.md urutan rilis saat kunci tanda tangan APK diganti
desktop/            jendela Windows (WPF, .NET Framework 4.8): Core (server, MuMu, HP, Firewall, versi baru),
                    Pages, Controls, installer
server/src          index (mulai dari terminal), window (mulai dari jendela), controller (bagian yang sama), emulator (sambungan MuMu), phone-server (WebSocket), video,
                    touch-state (jari aktif), scrcpy-session, scrcpy-protocol, lifecycle, network,
                    usb-debugging (jembatan adb), session
server/vendor       scrcpy-server 3.3.4, SHA-256 dicek setiap server dimulai
android/app/src     link (koneksi), pad (layout, profil, dan perutean sentuhan), detect (pencari ikon HUD),
                    video (decoder), store, ui
```

```powershell
cd server;  npm test                          # tes server
cd desktop; dotnet test tests                 # tes jendela PC
cd android; .\gradlew.bat testDebugUnitTest   # tes APK
node desktop\versi.mjs                        # versinya sama di ketiga bagian
```

Semuanya, ditambah `lintRelease`, dijalankan GitHub Actions di setiap pull request dan setiap push ke `main` (`.github/workflows/periksa.yml`). Hasilnya hanya lulus atau gagal: tidak ada APK atau pemasang yang dibuat, dan rilis tetap dikerjakan sendiri dari PC.

Tes jendela PC butuh `npm install` di folder `server` dulu, karena salah satunya menjalankan server sungguhan.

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
- Node.js di dalam pemasang: MIT dan lisensi komponennya (`desktop/licenses/Node.js.txt`)
- ws dan uqr: MIT (`server/node_modules/*/LICENSE` setelah `npm install`)
- pustaka aplikasi HP (AndroidX, Kotlin, OkHttp, ZXing): Apache 2.0 (`desktop/licenses/Pustaka-Android.txt`)
- pemasang dan terjemahannya (`desktop/installer/Indonesian.isl`, oleh MozaikTM): lisensi Inno Setup (`desktop/licenses/Inno-Setup.txt`)
- IBM Plex dan Outfit: SIL OFL 1.1 (`android/licenses`)
- ikon Lucide: ISC (`android/licenses`)

Mobile Legends: Bang Bang beserta ikon dan namanya milik Moonton. `ikon_ml.bin` berisi titik tepi dan contoh warna yang diukur dari ikon HUD-nya supaya tombol Deteksi bisa mengenalinya, bukan gambarnya, dan tidak termasuk dalam lisensi MIT di atas.
