# TaskKu

Aplikasi to-do list Compose Multiplatform (Android, desktop, iOS, web).

## Notifikasi dan pemasangan pembaruan

Aplikasi yang sudah terpasang mengecek versi terbaru sendiri, lalu menampilkan
**dialog di dalam aplikasi** plus **notifikasi sistem Android** saat ada versi
baru. Di Android, APK diunduh dan dipasang langsung dari dalam aplikasi.

### Cara kerjanya

1. Saat aplikasi dibuka, `UpdateCenter.check()` membaca satu berkas JSON statis:
   `https://raw.githubusercontent.com/lana-jo/TaskKu/main/updates/android.json`
2. `versionCode` di berkas itu dibandingkan dengan `versionCode` aplikasi yang
   terpasang. Kalau lebih tinggi, dialog pembaruan muncul dan notifikasi Android
   dikirim sekali per versi.
3. Tombol **Unduh & pasang** menjalankan alur pemasangan di dalam aplikasi
   (lihat di bawah).
4. Pemeriksaan otomatis dibatasi sekali sehari (`Updates.CHECK_INTERVAL_MS`).
   Kegagalan tidak mengubah apa pun di layar; setelah gagal, percobaan ulang
   dijadwalkan 1 jam kemudian, bukan 24 jam. Profil > **Cek pembaruan** memaksa
   cek sekarang dan melaporkan kegagalannya.

### Alur pemasangan di dalam aplikasi (Android)

`ApkInstaller` melakukan empat langkah, semuanya wajib:

1. **Unduh** APK ke `cacheDir` (bukan folder publik: tidak perlu izin storage,
   berkas dibersihkan setelah dipakai). Batas 60 MB, hanya HTTPS.
2. **Verifikasi paket**: package name harus `com.taskku.app`, dan `versionCode`
   harus sama dengan yang dijanjikan manifest. Ini menutup kasus manifest
   menunjuk berkas versi lain.
3. **Verifikasi tanda tangan**: sertifikat penandatangan APK harus identik
   (SHA-256) dengan aplikasi yang sedang berjalan. APK dari kunci lain akan
   ditolak Android, jadi lebih baik diberi pesan jelas di sini.
4. **Serahkan ke `PackageInstaller`**, yang menampilkan dialog konfirmasi
   instalasi sistem. Android tidak mengizinkan aplikasi melewati dialog ini.

Izin `REQUEST_INSTALL_PACKAGES` dipakai untuk membuka dialog itu. Kalau izin
"pasang aplikasi tidak dikenal" belum diberikan, tombol berubah menjadi
**Izinkan & pasang** dan membuka layar setelan; `MainActivity.onResume`
melanjutkan dialog yang tertunda saat pengguna kembali.

**Pembaruan tetap butuh satu tap konfirmasi per device.** Itu batas Android,
bukan pilihan desain. Kalau nanti ingin nol tap, jalurnya Play Store internal
testing.

### Menaikkan versi dan merilis

Versi hanya ada di satu tempat: [`version.properties`](version.properties).
File itu dipakai oleh `androidApp` (versionCode/versionName APK), objek
`AppVersion` di kode, dan workflow rilis.

1. Ubah `version.properties`:
   ```properties
   versionCode=2
   versionName=1.1.0
   ```
2. Commit dan push ke `main`.
3. Jalankan workflow **Release APK** (tab Actions), atau dorong tag `v1.1.0`.
4. CI membangun APK release, menerbitkan GitHub Release, lalu menulis ulang
   `updates/android.json` dengan `downloadUrl` menunjuk **berkas APK** di rilis
   itu (bukan halaman rilis). Semua device di versionCode lama akan melihat
   dialog dan notifikasi pembaruan.

`versionCode` **wajib** naik setiap rilis. Itu satu-satunya angka yang dipakai
untuk memutuskan "ada versi baru"; nama versi hanya untuk ditampilkan.

### Kunci signing adalah syarat mutlak

APK dengan kunci berbeda **tidak bisa menimpa** instalasi lama. Langkah 3 di
atas akan menolaknya lebih awal dengan pesan yang jelas, tetapi pembaruan tetap
tidak akan pernah berhasil. Semua rilis harus memakai kunci yang sama.

Tanpa secret, build memakai debug keystore (`~/.android/debug.keystore`): cukup
untuk uji internal, tetapi APK-nya tidak akan bisa memperbarui APK ber-signature
release.

Untuk rilis nyata, isi secret repositori berikut:

| Secret | Isi |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | `base64 -w0 release.keystore` |
| `RELEASE_KEYSTORE_PASSWORD` | password keystore |
| `RELEASE_KEY_ALIAS` | alias kunci |
| `TASKU_KEY_PASSWORD` | password kunci |

Membuat keystore sekali, lalu simpan dengan aman (kehilangannya berarti
pengguna tidak bisa menerima pembaruan lagi):

```bash
keytool -genkeypair -v -keystore release.keystore -alias taskku \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass '<password>' -keypass '<password>' \
  -dname "CN=TaskKu, O=TaskKu, C=ID"
```

Rilis bertag (`v*`) **gagal lebih awal** bila keystore release belum diisi,
supaya tidak terbit APK yang tidak bisa memperbarui apa pun.

### Deploy pertama ke device yang sudah terpasang

Fitur ini tidak bisa meng-update dirinya sendiri ke versi yang belum
memilikinya. Pasang APK baru secara manual sekali ke semua device (via
`adb install -r` atau transfer berkas), dan pastikan kuncinya sama dengan yang
akan dipakai rilis berikutnya. Setelah itu pembaruan berjalan dari dalam app.

### Platform lain

| Platform | Perilaku |
| --- | --- |
| Android | Cek + notifikasi + unduh & pasang di dalam app |
| Desktop | Cek + dialog + buka halaman unduhan di browser |
| iOS | Tidak memeriksa (`supported = false`) sampai ada kanal distribusi |
| Web | Tidak memeriksa: muat ulang halaman sudah mengambil versi terbaru |

### Berkas terkait

- `composeApp/src/commonMain/kotlin/com/taskku/data/Updates.kt` — parsing,
  perbandingan versi, aturan jeda (murni, ada unit test)
- `composeApp/src/commonMain/kotlin/com/taskku/data/UpdateCenter.kt` — status
  bersama + alur pemeriksaan
- `composeApp/src/commonMain/kotlin/com/taskku/data/ApkInstaller.kt` — kontrak
  pemasangan
- `composeApp/src/androidMain/kotlin/com/taskku/data/ApkInstallerAndroid.kt` —
  unduh, verifikasi, `PackageInstaller`, receiver status
- `composeApp/src/commonMain/kotlin/com/taskku/ui/UpdateDialog.kt` — dialog
- `updates/android.json` — manifest yang dibaca aplikasi
- `.github/workflows/release.yml` — build, release, tulis manifest

## Build dan test

```bash
./gradlew :composeApp:desktopTest      # unit test logika
./gradlew :androidApp:assembleDebug    # APK debug
./gradlew :androidApp:assembleRelease  # APK release (R8)
./gradlew :composeApp:compileKotlinDesktop :composeApp:compileKotlinWasmJs
```
