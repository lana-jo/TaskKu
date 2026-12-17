package com.taskku.data

/**
 * Kemampuan platform untuk memeriksa dan memberi tahu pembaruan.
 *
 * - Android : ambil manifest lewat HTTPS, posting notifikasi sistem, buka
 *             halaman unduhan di browser
 * - iOS     : belum ada kanal distribusi (tanpa App Store), jadi tidak memeriksa
 * - desktop : memeriksa + membuka halaman rilis, tanpa notifikasi OS
 * - wasmJs  : tidak ada pembaruan aplikasi web, jadi no-op
 *
 * [supported] = false berarti pemanggil tidak boleh menampilkan janji apa pun
 * soal pembaruan otomatis.
 */
expect object UpdatePlatform {
    val supported: Boolean

    /**
     * Ambil teks manifest; null bila gagal (jaringan mati, HTTP non-200, body
     * kosong). Tidak pernah melempar exception: kegagalan pemeriksaan bukan
     * alasan membuat aplikasi crash.
     */
    suspend fun fetchManifest(url: String): String?

    /**
     * Tampilkan notifikasi "ada versi baru" bila platform mendukungnya.
     * Mengembalikan true hanya bila notifikasi benar-benar terkirim, sehingga
     * pemanggil tidak menandainya "sudah diberi tahu" saat izin belum ada.
     */
    fun notifyUpdateAvailable(versionName: String, notes: String, downloadUrl: String): Boolean

    /** Buka halaman unduhan di luar aplikasi (browser / dialog sistem). */
    fun openDownloadPage(url: String)
}
