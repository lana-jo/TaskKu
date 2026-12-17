package com.taskku.data

/**
 * Aplikasi web tidak punya langkah pemasangan, jadi tidak ada versi terpasang
 * yang bisa tertinggal. Setiap muat ulang halaman sudah mengambil versi
 * terbaru; [supported] = false agar UI tidak menampilkan pemeriksaan palsu.
 */
actual object UpdatePlatform {
    actual val supported: Boolean = false

    actual suspend fun fetchManifest(url: String): String? = null

    actual fun notifyUpdateAvailable(versionName: String, notes: String, downloadUrl: String): Boolean = false

    actual fun openDownloadPage(url: String) = Unit
}
