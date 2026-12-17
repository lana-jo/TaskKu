package com.taskku.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pemeriksaan pembaruan di Android.
 *
 * Manifest diambil langsung dari repositori publik lewat HTTPS (tanpa library
 * tambahan: `HttpURLConnection` bawaan platform sudah cukup untuk satu
 * GET kecil). Semua I/O berjalan di [Dispatchers.IO] supaya tidak memblokir
 * thread UI.
 */
actual object UpdatePlatform {

    private const val CHANNEL_ID = "taskku_updates"
    /**
     * Id notifikasi pembaruan. Sengaja jauh di atas jangkauan id tugas (yang
     * memakai id task berurutan) supaya tidak saling menimpa.
     */
    private const val NOTIFICATION_ID = 1_000_001
    private const val TIMEOUT_MS = 10_000
    private const val MAX_BYTES = 256 * 1024

    actual val supported: Boolean = true

    private val context: Context?
        get() = AndroidDatabase.appContext

    /**
     * Baca body dengan plafon byte keras. [HttpURLConnection.contentLength] bisa
     * -1 (chunked/gzip), sehingga memeriksa panjang header saja tidak cukup:
     * tanpa plafon ini, satu respons 5 MB masuk utuh ke memori.
     */
    private fun readAtMost(conn: HttpURLConnection, max: Int): String? {
        val buffer = ByteArray(max + 1)
        var total = 0
        conn.inputStream.use { stream ->
            while (total < buffer.size) {
                val read = stream.read(buffer, total, buffer.size - total)
                if (read < 0) break
                total += read
            }
        }
        if (total > max) return null
        return buffer.decodeToString(0, total).takeIf { it.isNotBlank() }
    }

    actual suspend fun fetchManifest(url: String): String? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            // URL(String) deprecated di Java 20; URI.toURL() jalur resminya dan
            // tersedia di API 26.
            conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                // Jangan pakai cache: manifest berubah justru saat ada rilis.
                useCaches = false
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            // Redirect bisa membawa ke http:// biasa; manifest hanya boleh
            // dibaca lewat HTTPS.
            if (!conn.url.protocol.equals("https", ignoreCase = true)) return@withContext null
            // Manifest normal < 2 KB. Body besar berarti halaman error atau
            // serangan. contentLengthLong bisa -1 (chunked/gzip), jadi batas
            // tetap ditegakkan saat membaca.
            if (conn.contentLengthLong > MAX_BYTES) return@withContext null
            readAtMost(conn, MAX_BYTES)
        } catch (e: Exception) {
            // Offline, DNS gagal, timeout: semuanya berarti "tidak tahu", bukan crash.
            null
        } finally {
            conn?.disconnect()
        }
    }

    actual fun notifyUpdateAvailable(versionName: String, notes: String, downloadUrl: String): Boolean {
        val ctx = context ?: return false
        val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        // Tanpa izin, notify() tidak menampilkan apa pun; jangan lapor berhasil.
        if (!ReminderScheduler.isPermissionGranted()) return false

        // Kanal terpisah dari pengingat tugas: pengguna bisa mematikan notifikasi
        // tugas tanpa ikut kehilangan info pembaruan, dan sebaliknya.
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Pembaruan aplikasi",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Pemberitahuan saat ada versi TaskKu terbaru"
                },
            )
        }

        // requestCode terpisah dari id notifikasi pengingat (yang memakai taskId),
        // supaya tidak mungkin bertabrakan dengan id tugas.
        val requestCode = NOTIFICATION_ID

        val buka = if (downloadUrl.isNotBlank()) {
            PendingIntent.getActivity(
                ctx,
                requestCode,
                Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
                // Jangan timpa flags dari launch intent: sistem sudah mengisinya
                // (CLEAR_TOP/RESET_TASK_IF_NEEDED) agar tidak membuat task baru.
                PendingIntent.getActivity(
                    ctx,
                    requestCode,
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
        }

        val ringkas = Updates.bulletLines(notes, max = 1).firstOrNull()
        val notification = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("TaskKu $versionName tersedia")
            .setContentText(ringkas ?: "Versi baru sudah bisa dipasang.")
            .setStyle(
                Notification.BigTextStyle().bigText(
                    buildString {
                        append("Versi $versionName sudah tersedia.")
                        val poin = Updates.bulletLines(notes)
                        if (poin.isNotEmpty()) {
                            append("\n")
                            poin.forEach { append("• $it\n") }
                        }
                    }.trim(),
                ),
            )
            .setAutoCancel(true)
            .setContentIntent(buka)
            .build()

        try {
            manager.notify(NOTIFICATION_ID, notification)
            return true
        } catch (e: SecurityException) {
            // Izin dicabut di antara pengecekan dan notify.
            e.printStackTrace()
            return false
        }
    }

    actual fun openDownloadPage(url: String) {
        val ctx = context ?: return
        // Hanya HTTPS: URL berasal dari berkas publik, dan skema lain
        // (intent:, file:, market:) bukan tujuan yang sah di sini.
        if (!Updates.isSafeDownloadUrl(url)) return
        try {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        } catch (e: Exception) {
            // Tidak ada browser / URL tidak valid: jangan crash dari sebuah tap.
            e.printStackTrace()
        }
    }
}
