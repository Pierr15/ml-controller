# Mengganti kunci tanda tangan APK

Sampai 1.9.1, APK rilis ditandatangani dengan kunci debug PC pembuatnya. Mulai 2.0.0 dipakai kunci rilis sendiri.

Android tidak mengizinkan APK dengan kunci lain menimpa yang sudah terpasang. Aplikasi lama harus dihapus dulu, dan itu ikut menghapus semua profil. Karena itu **versi yang bisa mengekspor dirilis dan dipakai lebih dulu**, baru versi dengan kunci baru.

## Urutannya

1. **Rilis 1.9.1 dengan kunci lama.** Sudah, pada 2 Januari 2027. Isinya termasuk profil layout serta ekspor dan impor. Kalau masih perlu perbaikan dengan kunci lama, rilis sebelum kunci baru digabung ke `main`, karena setelah itu kunci debug tidak dipakai lagi.
2. **Pakai dulu.** Perbarui HP ke 1.9.1, ekspor semua profil, lalu coba impor file itu sekali. Beri waktu supaya pemakai lain juga sempat memperbarui dan mengekspor.
3. **Buat dan cadangkan kunci baru.** Caranya di README, bagian "Kunci tanda tangan".
4. **Gabungkan kunci baru ke `main`, lalu rilis 2.0.0.**

Nomor 2.0.0 hanya usulan, dan boleh diganti. Nomor 1.9.1 ikut tertulis di aplikasi PC (`Phones.ExportSince`), karena itu rilis pertama yang bisa mengekspor.

Jangan hapus rilis 1.9.1 dari GitHub. Pemakai yang melompat dari 1.8.0 ke 2.0.0 diarahkan ke sana untuk mengekspor.

## Yang dilihat pemakai saat memperbarui ke 2.0.0

Di halaman **Pasang ke HP**, tombol **Perbarui** ditolak Android, dan HP belum berubah. Halaman itu lalu menjelaskan:

| Versi di HP | Petunjuknya |
|---|---|
| 1.9.1 ke atas | ekspor semua profil, lalu **Hapus aplikasi lama** |
| sebelum 1.9.1 | **Unduh 1.9.1**, perbarui HP, ekspor, lalu kembali ke versi baru |

**Hapus aplikasi lama** masih bertanya sekali lagi sebelum menghapus. Setelah versi baru terpasang, halaman itu mengingatkan cara mengimpor.

## Memeriksa kunci sebuah APK

```powershell
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --print-certs app\build\outputs\apk\release\app-release.apk
```

Kunci debug bertuliskan `CN=Android Debug`. Kunci rilis bertuliskan `CN=ML Controller`.
