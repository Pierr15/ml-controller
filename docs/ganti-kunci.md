# Mengganti kunci tanda tangan APK

Sampai 1.9.1, APK rilis ditandatangani dengan kunci debug PC pembuatnya. Mulai 2.0.0 dipakai kunci rilis sendiri.

Biasanya Android tidak mengizinkan APK dengan kunci lain menimpa yang sudah terpasang. Karena itu APK 2.0.0 membawa **silsilah kunci**, yaitu pernyataan dari kunci lama bahwa kunci baru adalah penerusnya. HP lalu menerimanya sebagai pembaruan biasa, dan semua profil tetap ada. Android mengenal silsilah kunci sejak Android 9, versi terendah yang didukung aplikasi ini.

## Urutannya

1. **Rilis 1.9.1 dengan kunci lama.** Sudah, pada 2 Januari 2027. Kalau masih perlu perbaikan dengan kunci lama, rilis sebelum kunci baru digabung ke `main`, karena setelah itu kunci debug tidak dipakai lagi.
2. **Ekspor semua profil** di 1.9.1 sebagai cadangan.
3. **Buat kunci baru dan silsilahnya.** Caranya di README, bagian "Kunci tanda tangan". Cadangkan kunci baru beserta passwordnya, dan juga `%USERPROFILE%\.android\debug.keystore`, karena silsilahnya hanya bisa dibuat dengan kunci lama itu.
4. **Coba di HP sendiri.** Jalankan `assembleRelease`, [periksa kunci APK-nya](#memeriksa-kunci-sebuah-apk), lalu pasang di atas 1.9.1. Tanpa pemeriksaan itu, APK lama yang masih tersisa bisa terpasang dan terlihat berhasil. Pastikan semua profil masih ada.
5. **Gabungkan kunci baru ke `main`, lalu rilis 2.0.0.**

Nomor 2.0.0 hanya usulan, dan boleh diganti.

Setelah sebuah HP memakai kunci baru, HP itu menolak semua APK berkunci lama, termasuk hasil `assembleDebug`. Jangan pula memasang APK dengan kunci percobaan ke HP yang dipakai sungguhan, karena HP itu akan menolak kunci yang asli.

Yang sudah dicoba, dengan kunci percobaan di emulator: 1.8.1 di Android 9 dan 1.9.1 di Android 10, keduanya ditimpa tanpa kehilangan susunan tombol. Android 11 ke atas mendukungnya [menurut dokumentasinya](https://source.android.com/docs/security/features/apksigning/v3), tapi belum dicoba, begitu juga HP asli.

## Kalau HP tetap menolak

Halaman **Pasang ke HP** punya jalan cadangan. HP belum berubah saat pembaruannya ditolak, dan petunjuknya tergantung versi yang terpasang:

| Versi di HP | Petunjuknya |
|---|---|
| 1.9.1 ke atas | ekspor semua profil, lalu **Hapus aplikasi lama** |
| sebelum 1.9.1 | **Unduh 1.9.1**, perbarui HP, ekspor, lalu kembali ke versi baru |

**Hapus aplikasi lama** masih bertanya sekali lagi sebelum menghapus. Setelah versi baru terpasang, halaman itu mengingatkan cara mengimpor.

1.9.1 adalah rilis pertama yang bisa mengekspor, dan nomornya tertulis di aplikasi PC (`Phones.ExportSince`). Jangan hapus rilis itu dari GitHub.

## Memeriksa kunci sebuah APK

Dari folder `android`:

```powershell
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" lineage --in app\build\outputs\apk\release\app-release.apk --print-certs
```

Yang pertama harus `CN=Android Debug`, dan yang terakhir `CN=ML Controller`. APK sampai 1.9.1 belum punya silsilah, jadi perintah itu berakhir dengan pesan kesalahan.
