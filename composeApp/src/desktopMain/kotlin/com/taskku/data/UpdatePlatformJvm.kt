package com.taskku.data

import java.awt.Desktop
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Desktop memeriksa pembaruan dan bisa membuka halaman rilis, tetapi tidak
 * memposting notifikasi OS: TaskKu desktop bukan aplikasi latar, jadi
 * notifikasi hanya akan muncul saat jendela sedang terbuka, yang sudah
 * ditangani dialog di dalam aplikasi.
 */
actual object UpdatePlatform {

    private const val TIMEOUT_MS = 10_000
    private const val MAX_BYTES = 256 * 1024

    actual val supported: Boolean = true

    actual suspend fun fetchManifest(url: String): String? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            // URL(String) deprecated sejak Java 20; URI.toURL() jalur resminya.
            conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            // Redirect ke http:// biasa ditolak: manifest hanya lewat HTTPS.
            if (!conn.url.protocol.equals("https", ignoreCase = true)) return@withContext null
            if (conn.contentLengthLong > MAX_BYTES) return@withContext null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            if (body.length > MAX_BYTES) null else body.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    actual fun notifyUpdateAvailable(versionName: String, notes: String, downloadUrl: String): Boolean {
        // Tidak ada kanal notifikasi desktop; dialog di aplikasi yang memberi tahu.
        return false
    }

    actual fun openDownloadPage(url: String) {
        // Hanya HTTPS: manifest berasal dari berkas publik, dan membuka skema
        // lain (file:, javascript:) dari sana tidak boleh dipercaya.
        if (!Updates.isSafeDownloadUrl(url)) return
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
