# Protokol HP ↔ PC (versi 1)

Satu koneksi WebSocket untuk kontrol, dan satu lagi selama video layar ML terlihat. HP yang menghitung titik tujuan; server hanya mengubahnya menjadi piksel MuMu dan meneruskannya ke scrcpy-server.

## Alamat dan kode sesi

```
ws://192.168.42.100:8765/?v=1&kode=0427&lain=192.168.1.3
```

Teks inilah isi QR. `v` adalah versi protokol, `kode` kode sesi 4 angka yang dibuat acak setiap kali server atau aplikasi PC-nya dibuka (nol di depan ikut dihitung), dan `lain` alamat IP lain milik PC (port sama). HP mengetes semua alamat sekaligus lewat TCP. Alamat pertama (USB kalau ada) diberi waktu 150 ms lebih dulu; setelah itu dipakai alamat paling awal di daftar yang sudah menjawab.

Sejak 1.5.0, HP menambahkan `hp` (nama HP, paling panjang 40 huruf) dan `app` (versi aplikasinya) di belakang alamat itu, misalnya `&hp=OPPO+A38&app=1.5.0`. Keduanya hanya untuk ditampilkan di PC dan boleh tidak ada.

Koneksi yang ditolak dijawab sebelum WebSocket terbentuk:

| HTTP | Arti |
|---|---|
| 400 | alamat permintaan tidak bisa dibaca |
| 401 | kode sesi salah |
| 403 | permintaannya membawa header `Origin`, jadi datang dari halaman web, bukan aplikasi HP |
| 409 | `/video` diminta tanpa HP yang tersambung, atau server tidak punya video |
| 426 | versi protokol tidak cocok |
| 429 | lima kode salah dari alamat itu; header `Retry-After` berisi sisa blokirnya dalam detik |

Karena kodenya hanya 4 angka, blokirnya memanjang setiap terulang: 30 detik, 1, 2, 4, 8, lalu 10 menit. Hitungannya hilang setelah kode benar atau satu jam tanpa salah. Untuk alamat loopback (USB debugging) blokirnya selalu 30 detik.

## Meminta kode lewat kabel

Sejak 1.7.0, tombol Kabel USB di HP meminta kode sesinya ke server, lalu menyambung seperti biasa dengan kode itu:

```
GET /kode HTTP/1.1
Host: 127.0.0.1:8765
X-ML-Controller: kabel
```

| HTTP | Arti |
|---|---|
| 200 | `{"kode":"0427"}`; blokir salah kode untuk loopback ikut dihapus |
| 503 | belum ada HP yang tercolok lewat adb; HP mencoba lagi sampai 8 detik |
| 404 | permintaannya tidak memenuhi syarat di bawah, atau servernya lebih lama dari 1.7.0; kodenya harus diketik |

Kode hanya diberikan kalau semua ini terpenuhi:

- permintaannya datang dari loopback. Lewat `adb reverse`, permintaan HP tiba di PC dari alamat itu, sedangkan perangkat lain di jaringan tidak bisa memakainya;
- jembatan adb ke HP terpasang, menurut pemeriksaan terakhir. Pemeriksaannya setiap 3 detik, atau 0,3 detik selama setengah menit setelah HP yang lewat kabel terputus, dan berhenti selama ada HP yang tersambung;
- ada header `X-ML-Controller`, tidak ada `Origin`, dan `Host`-nya `127.0.0.1` atau `localhost`. Ini menahan halaman web yang terbuka di PC, termasuk situs yang namanya diarahkan ke 127.0.0.1.

Aplikasi lain di HP yang tercolok dan program lain di PC tetap bisa memintanya. Begitu juga aplikasi di dalam MuMu, karena sambungannya ke PC tiba dari loopback.

## Kabel yang berkedip

Jalur USB bisa berkedip kurang dari 0,1 detik tanpa kabelnya lepas. Jembatan `adb reverse` ikut hilang, jadi server memasangnya lagi begitu adb melihat HP-nya, dan HP mencoba menyambung tiap 0,25 detik selama semenit setelah putus, juga selagi menunggu jawaban alamat WiFi-nya.

adb 37 kadang tidak membuka HP itu lagi sampai kabelnya dicolok ulang. Pada 2027-01-01 itu terjadi tiga kali dalam satu permainan, dan HP terputus 54, 64, dan 20 detik: menurut HP dan Windows USB-nya sudah tersambung, tapi adb tidak memegangnya. Server mengenalinya dengan membandingkan `adb devices` dengan antarmuka USB debugging yang masih aktif di Windows (`pnputil /enum-interfaces`). Kalau selama 2,5 detik adb tidak melihat satu pun HP yang siap padahal menurut Windows ada yang tercolok, daemon adb dijalankan ulang. MuMu ikut terputus sebentar, jadi ini hanya dilakukan kalau:

- sudah pernah ada HP yang dijembatani sejak server jalan, dan tidak ada HP yang sedang tersambung;
- belum dicoba empat kali tanpa hasil. Percobaan berikutnya menunggu 5, 15, lalu 60 detik, dan hitungannya kembali ke nol setelah HP terlihat lagi atau dicabut.

## Pesan biner

Semua angka big-endian.

| Arah | Isi | Arti |
|---|---|---|
| HP → PC | `01 n` lalu n × `aksi id x x y y` | sentuhan, n = 1 sampai 10 |
| HP → PC | `02` | lepas semua sentuhan |
| HP → PC | `03` + 8 byte token | ping |
| PC → HP | `83` + 8 byte token yang sama | jawaban ping |
| PC → HP | `84` + berkas PNG | screenshot MuMu |
| PC → HP, `/video` | `85` + tanda + H.264 | satu paket video |

`aksi`: 0 turun, 1 angkat, 2 geser. `id`: 0 sampai 31, satu id untuk satu jari. `x` dan `y`: 0 sampai 65535, pecahan dari lebar dan tinggi layar MuMu.

Contoh, jari id 1 turun di titik (0,5; 0,25):

```
01 01  00 01 80 00 40 00
```

## Pesan teks (JSON)

PC → HP:

```json
{"tipe":"halo","versi":1,"video":true,"keyboard":true,"mumu":{"siap":true,"lebar":1920,"tinggi":1080}}
{"tipe":"mumu","siap":false,"pesan":"MuMu tidak menjawab di 127.0.0.1:16384"}
{"tipe":"lepas"}
{"tipe":"keyboard","buka":true}
{"tipe":"screenshot_gagal","pesan":"MuMu belum tersambung"}
```

`lepas` dikirim kalau server melepas sentuhan atas keputusannya sendiri, supaya tampilan di HP ikut kembali ke posisi lepas.

HP → PC:

```json
{"tipe":"screenshot"}
{"tipe":"ketik","teks":"gg wp","enter":true}
{"tipe":"hapus"}
```

## Mengetik

Sejak 1.8.0, `halo` berisi `"keyboard":true` kalau server menerima ketikan. Versi lama di kedua sisi melewati pesan yang tidak dikenalnya, jadi versi protokolnya tetap 1.

- `keyboard`: aplikasi di MuMu meminta tulisan (`buka` bernilai `true`) atau berhenti memintanya. `true` bisa datang beberapa kali untuk kolom yang sama, dan datang lagi kalau kolomnya diketuk lagi.
- `ketik`: `teks` diketik di kolom yang aktif, paling panjang 200 huruf. Hanya huruf, angka, dan tanda baca ASCII; sisanya dibuang server. `enter` menekan Enter sesudahnya.
- `hapus`: tombol hapus ditekan sekali.

Server tahu keyboard diminta dari logcat MuMu (`ImeTracker`, ada sejak Android 14): satu `adb shell` terbuka selama HP tersambung, dan `dumpsys input_method` dijalankan di dalam MuMu hanya kalau ada catatan baru. Kabarnya tiba sekitar 0,2 sampai 0,4 detik setelah kolomnya dibuka (diukur 2027-01-01 di Settings, Android 15). Menanyakannya berkala lewat adb.exe akan menahan sentuhan dan gambar.

## Video

```
ws://192.168.42.100:8765/video?v=1&kode=0427
```

HP membuka koneksi ini hanya kalau `halo` berisi `"video":true`; server versi lama akan mengiranya HP baru. Server menjalankan proses scrcpy-server kedua selama koneksi ini terbuka, jadi kegagalan video tidak memutus kontrol. Ukurannya dikirim dulu, lalu paket videonya:

```json
{"tipe":"video","lebar":1280,"tinggi":720}
{"tipe":"video_gagal","pesan":"MuMu tidak bisa membuat video H.264"}
```

Tanda di byte kedua: `01` gambar kunci, `02` pengaturan decoder (SPS dan PPS), `00` gambar biasa. Isinya H.264 Annex B apa adanya dari scrcpy-server. Pengaturan decoder yang berbeda berarti layar MuMu berputar.

Kalau gambar tertahan lebih dari 0,5 detik sebelum terkirim ke HP, server membuang gambar sampai gambar kunci berikutnya (paling lama satu detik). Koneksi video ditutup kalau koneksi kontrolnya putus, MuMu terputus, atau HP membuka video baru.

MuMu hanya punya encoder software. Dengan `complexity` bawaannya, 1280×720 60 fps telat sekitar 280 ms; dengan `complexity=0` sekitar 25 ms (diukur 2026-12-28 di layar Settings yang digulir, dari waktu gambar dibuat sampai tiba di PC).

Di ML mode practice (2026-12-30), umur gambar saat tiba di PC pada 1280×720 60 fps p50 22 ms dan p95 95 ms, dan encodernya hanya mencapai 53 fps. Pada 960×540 60 fps p50 12 ms, p95 21 ms, dan 59 fps, dengan CPU PC 32% dibanding 47%. Karena itu bawaannya 960.

`max_fps` hanya dikirim kalau `videoFps` di bawah 60. Pembatas Android membagi waktu menjadi petak kaku 1/fps detik dan membuang gambar kedua di petak yang sama. Di rekaman 2026-12-30, 4.172 gambar tidak pernah melanggar petak itu, sedangkan petak yang digeser 2-16 ms dilanggar rata-rata 461 kali. Karena petaknya bergeser pelan terhadap layar 60 Hz, gambar yang lebih baru bisa terbuang selama beberapa menit lalu normal lagi.

`video-qp-min=24` membatasi mutunya. Tanpa itu gambar kunci di layar diam mencapai 260 KB dan gambar yang telat paling lama 235 ms; dengan itu sekitar 85 KB dan 60 ms (diukur dengan dua encoder jalan bersamaan).

Selama HP tersambung dan tidak menonton, server menyimpan satu proses scrcpy-server untuk video yang menunggu disambung. Video mulai dalam sekitar 155 ms, bukan 690 ms.

## Kapan sentuhan dilepas

Server melepas semua jari kalau:

- HP meminta (`02`), atau WebSocket tertutup,
- tidak ada pesan apa pun dari HP selama 1,5 detik (HP mengirim ping tiap 0,5 detik),
- HP lain mengambil alih; HP lama ditutup dengan kode 4001 dan tidak menyambung ulang sendiri,
- server dihentikan (kode 1001), atau HP mengirim pesan biner yang tidak dikenal (kode 1002).

Koneksi yang diam lebih dari 6 detik diputus.

## Pesan ke scrcpy-server 3.3.4

Acuan: `app/src/control_msg.c` dan `server/.../control/ControlMessageReader.java` pada tag `v3.3.4`. Selalu 32 byte:

| Offset | Ukuran | Isi |
|---|---|---|
| 0 | 1 | tipe = 2 (INJECT_TOUCH_EVENT) |
| 1 | 1 | aksi: 0 turun, 1 angkat, 2 geser |
| 2 | 8 | pointer id |
| 10 | 4 | x (piksel) |
| 14 | 4 | y (piksel) |
| 18 | 2 | lebar layar |
| 20 | 2 | tinggi layar |
| 22 | 2 | tekanan, 0xffff = 1,0 |
| 24 | 4 | actionButton, 0 untuk jari |
| 28 | 4 | buttons, 0 untuk jari |

Kalau sambungan ke scrcpy-server mati saat jari menempel (misalnya adb dimatikan program lain), Android tetap menganggap jari itu ada dan membuang sentuhan baru yang susunan jarinya berbeda. Karena itu sesi berikutnya dibuka dengan aksi 3 (`ACTION_CANCEL`) untuk susunan slot yang sama; lihat `cancelStaleTouches` di `server/src/emulator.js`. Aksi 3 satu jari saja tidak cukup kalau ada dua jari yang tertinggal (diuji di MuMu, Android 15).

Ketikan memakai dua pesan lain: tipe 0 (INJECT_KEYCODE, 14 byte: tipe, aksi, kode tombol, pengulangan, tombol pengubah) untuk Enter dan hapus, dan tipe 1 (INJECT_TEXT: tipe, panjang 4 byte, lalu teks UTF-8).

Dengan `video=false`, scrcpy-server mengabaikan lebar dan tinggi layar lalu memakai x, y apa adanya, jadi server membaca sendiri resolusi MuMu (`dumpsys window displays`).
