# Jendela PC ↔ server

Aplikasi Windows (`desktop/`) menjalankan `server/src/window.js` dengan Node.js dan bertukar satu JSON per baris: laporan server lewat stdout, perintah jendela lewat stdin. Semuanya UTF-8. Baris yang tidak bisa dibaca diabaikan.

Kalau stdin tertutup, artinya jendelanya sudah tidak ada. Server memberi tahu HP, melepas semua sentuhan di MuMu, lalu berhenti.

## Perintah

```json
{"tipe":"mulai","kode":"0427","adb":"127.0.0.1:16384","adbExe":"","port":8765,"videoSize":960,"videoFps":60,"videoLog":false,"catatan":"C:\\...\\catatan-delay.txt","catatanSambungan":"C:\\...\\catatan-sambungan.txt"}
{"tipe":"atur","videoSize":1280,"videoFps":30,"videoLog":true,"adb":"127.0.0.1:16416"}
{"tipe":"berhenti"}
```

`mulai` harus yang pertama dan hanya berlaku sekali. Perintah yang datang sebelum server siap ditahan dulu, lalu dijalankan sesudah `jalan`. Semua isinya boleh dikosongkan; bawaannya sama dengan `server/config.json`. `kode` diisi saat server dijalankan lagi, supaya HP yang tadi tersambung bisa menyambung sendiri. `catatan` adalah berkas tempat keterlambatan gambar ditulis selama `videoLog` bernilai `true`. `catatanSambungan` selalu ditulis: jam setiap kali HP terputus tanpa disengaja, berapa lama sampai tersambung lagi, dan kapan adb dijalankan ulang.

`atur` cukup berisi yang berubah, dan HP tidak terputus. Ukuran dan fps berlaku saat videonya dibuka lagi. `adb` yang berubah membuat server menyambung ke MuMu yang lain. `port` tidak bisa diubah selama server jalan.

## Laporan

```json
{"tipe":"jalan","kode":"0427","port":8765,"adb":"D:\\...\\adb.exe"}
{"tipe":"adb","lokasi":"D:\\...\\adb.exe"}
{"tipe":"alamat","alamat":[{"alamat":"192.168.42.100","jenis":"usb"}],"qr":["1111111","1000001"]}
{"tipe":"mumu","siap":true,"lebar":1920,"tinggi":1080}
{"tipe":"mumu","siap":false,"pesan":"MuMu tidak menjawab di 127.0.0.1:16384"}
{"tipe":"hp","tersambung":true,"nama":"OPPO A38","versi":"1.5.0","lewat":"debug"}
{"tipe":"hp","tersambung":false,"sengaja":true}
{"tipe":"ditolak","status":429,"tunggu":30}
{"tipe":"peringatan","pesan":"videoSize harus angka 320 sampai 1920"}
{"tipe":"gagal","sebab":"port","pesan":"..."}
```

- `jalan` dikirim setelah port terbuka. `adb` di dalamnya `null` kalau adb.exe belum ada, biasanya karena MuMu belum terpasang; `adb` sendiri menyusul begitu ketemu.
- `alamat` dikirim di awal dan setiap kali alamat PC berubah selama belum ada HP yang tersambung. Yang paling cocok lebih dulu. `jenis`: `usb` (USB tethering), `debug` (kabel lewat adb), `hotspot`, `wifi`, `lan`, `virtual`. `qr` berisi baris-baris QR tanpa tepi, dan kosong kalau PC tidak punya alamat.
- `hp`: `nama` dan `versi` bernilai `null` untuk aplikasi HP sebelum 1.5.0. `sengaja` bernilai `false` kalau sambungannya putus sendiri; HP biasanya menyambung lagi.
- `ditolak`: `status` sama dengan kode HTTP di [protokol.md](protokol.md), dan `tunggu` sisa blokirnya dalam detik.
- `gagal` selalu diikuti berhentinya server. `sebab` bernilai `port` kalau port-nya dipakai program lain, selain itu `lain`.
