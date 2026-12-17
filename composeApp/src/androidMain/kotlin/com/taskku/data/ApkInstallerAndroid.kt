package com.taskku.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Pemasangan APK pembaruan dari dalam aplikasi, tanpa membuka browser.
 *
 * Alur:
 * 1. Unduh APK ke cache aplikasi (bukan folder publik: tidak perlu izin storage
 *    dan tidak meninggalkan berkas setelah selesai).
 * 2. Periksa bahwa paket itu memang TaskKu dengan versionCode yang dijanjikan
 *    manifest, dan tanda tangannya sama dengan aplikasi yang sedang berjalan.
 * 3. Serahkan ke `PackageInstaller`; Android menampilkan dialog konfirmasi
 *    instalasinya sendiri.
 *
 * Langkah 2 penting untuk keamanan: berkas datang dari internet, dan memasang
 * APK bertanda tangan lain akan ditolak Android dengan pesan yang membingungkan.
 * Memeriksanya lebih awal memberi pesan yang jelas dan menutup jalur pemasangan
 * paket yang bukan dari rilis resmi.
 */
actual object ApkInstaller {

    private const val TIMEOUT_MS = 30_000
    /** Plafon ukuran APK: build ini ~1.5 MB; 60 MB sudah jauh di luar batas wajar. */
    private const val MAX_APK_BYTES = 60L * 1024 * 1024
    private const val PREFIX_NEXT = "taskku-update-"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var job: Job? = null
    private var currentCallback: ((InstallState) -> Unit)? = null

    actual val supported: Boolean = true

    private val context: Context?
        get() = AndroidDatabase.appContext

    private fun emit(state: InstallState) {
        // Kontrak: callback selalu di thread UI. Pemanggil menyimpan nilai ini
        // ke state Compose, yang tidak boleh disentuh dari thread IO.
        mainHandler.post { currentCallback?.invoke(state) }
    }

    actual fun canInstall(): Boolean {
        val ctx = context ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    actual fun requestInstallPermission() {
        val ctx = context ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (canInstall()) return
        try {
            ctx.startActivity(
                Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .setData(android.net.Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: Exception) {
            // Sebagian perangkat tidak punya layar itu; jangan crash dari sebuah tap.
            e.printStackTrace()
        }
    }

    actual fun start(
        url: String,
        expectedVersionCode: Int,
        onState: (InstallState) -> Unit,
    ) {
        val ctx = context ?: run {
            onState(InstallState.Failed("Aplikasi belum siap."))
            return
        }
        if (!Updates.isSafeDownloadUrl(url)) {
            onState(InstallState.Failed("Tautan unduhan tidak valid."))
            return
        }
        if (!canInstall()) {
            // Bukan kegagalan teknis: pengguna perlu memberi izin dulu.
            requestInstallPermission()
            onState(InstallState.Failed("Izinkan pemasangan aplikasi dari TaskKu, lalu coba lagi."))
            return
        }

        // Unduhan sebelumnya dibatalkan agar tidak ada dua pemasangan bersamaan.
        job?.cancel()
        currentCallback = onState
        emit(InstallState.Downloading(percent = 0))

        job = scope.launch {
            try {
                // Disimpan ke lokal: di dalam lambda, `isActive` merujuk ke
                // CoroutineScope milik ApkInstaller, bukan coroutine ini.
                val hidup = isActive
                val apk = download(
                    ctx = ctx,
                    url = url,
                    onProgress = { percent ->
                        emit(InstallState.Downloading(percent))
                    },
                    isActive = { hidup },
                ) ?: run {
                    coroutineContext.ensureActive()
                    return@launch emit(InstallState.Failed("Unduhan gagal. Periksa koneksi lalu coba lagi."))
                }

                coroutineContext.ensureActive()
                emit(InstallState.Verifying)
                val masalah = verify(ctx, apk, expectedVersionCode)
                if (masalah != null) {
                    apk.delete()
                    return@launch emit(InstallState.Failed(masalah))
                }

                // Pemeriksaan terakhir sebelum menyerahkan ke sistem: pengguna
                // bisa menekan Batal selama verifikasi berjalan.
                coroutineContext.ensureActive()
                emit(InstallState.AwaitingUser)
                commit(ctx, apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emit(InstallState.Failed(e.message ?: "Pemasangan gagal."))
            }
        }
    }

    actual fun reset() {
        job?.cancel()
        job = null
        currentCallback = null
        // Sesi yang dibatalkan tidak lagi diharapkan; receiver mengabaikan
        // statusnya kalau terlambat tiba.
        UpdateInstallReceiver.expectSession(-1)
        // Berkas sementara dibersihkan supaya cache tidak menumpuk APK lama.
        context?.cacheDir?.listFiles()?.forEach { f ->
            if (f.name.startsWith(PREFIX_NEXT)) f.delete()
        }
    }

    actual fun resumePendingInstall() {
        val pending = UpdateInstallReceiver.takePendingIntent() ?: return
        try {
            context?.startActivity(pending)
        } catch (e: Exception) {
            // Bila sistem tetap menolak, pengguna bisa menekan tombol pasang lagi.
            e.printStackTrace()
        }
    }

    // ---------------------------------------------------------------- unduh

    private fun download(
        ctx: Context,
        url: String,
        onProgress: (Int?) -> Unit,
        isActive: () -> Boolean,
    ): File? {
        var conn: HttpURLConnection? = null
        val target = File(ctx.cacheDir, "$PREFIX_NEXT${System.currentTimeMillis()}.apk")
        try {
            conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = true
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            // APK tidak boleh datang lewat HTTP biasa setelah redirect.
            if (!conn.url.protocol.equals("https", ignoreCase = true)) return null

            val total = conn.contentLengthLong
            if (total > MAX_APK_BYTES) return null

            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var written = 0L
                    var lastPercent = -1
                    while (true) {
                        // Diperiksa tiap putaran, bukan hanya saat persen berubah:
                        // pembacaan stream memblokir tanpa titik suspensi, jadi
                        // ini satu-satunya cara "Batal" benar-benar berhenti.
                        if (!isActive()) {
                            target.delete()
                            return null
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        if (written > MAX_APK_BYTES) {
                            target.delete()
                            return null
                        }
                        output.write(buffer, 0, read)
                        val percent = if (total > 0) ((written * 100) / total).toInt() else null
                        // Dibatasi 1% agar tidak membanjiri Compose dengan recompose.
                        if (percent != null && percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                    if (total <= 0) onProgress(null)
                }
            }
            return target.takeIf { it.length() > 0 }
        } catch (e: Exception) {
            target.delete()
            return null
        } finally {
            conn?.disconnect()
        }
    }

    // ------------------------------------------------------------- verifikasi

    /**
     * Null bila APK aman dipasang; selain itu pesan yang bisa ditampilkan.
     *
     * Tiga pemeriksaan, semuanya wajib:
     * - package name sama dengan aplikasi ini,
     * - versionCode sama dengan yang dijanjikan manifest (mencegah manifest
     *   menunjuk APK versi lain, sengaja atau tidak),
     * - sertifikat penandatangan identik dengan aplikasi terpasang.
     */
    private fun verify(ctx: Context, apk: File, expectedVersionCode: Int): String? {
        val pm = ctx.packageManager
        val flags = PackageManager.GET_META_DATA or signatureFlag()
        @Suppress("DEPRECATION")
        val info = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: return "Berkas unduhan bukan aplikasi yang valid."

        if (info.packageName != ctx.packageName) {
            return "Paket yang diunduh bukan TaskKu."
        }
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt()
        else {
            @Suppress("DEPRECATION")
            info.versionCode
        }
        if (code != expectedVersionCode) {
            return "Versi yang diunduh tidak sesuai (${code} ≠ $expectedVersionCode)."
        }

        val unduh = currentSigners(info)
        @Suppress("DEPRECATION")
        val terpasang = currentSigners(pm.getPackageInfo(ctx.packageName, signatureFlag()))
        if (unduh.isEmpty() || terpasang.isEmpty()) {
            return "Tanda tangan aplikasi tidak bisa dibaca."
        }
        // APK harus ditandatangani salah satu sertifikat yang saat ini dipercaya
        // instalasi ini. Membandingkan himpunan penuh akan menolak APK sendiri
        // setelah rotasi kunci: aplikasi terpasang membawa riwayat {lama, baru},
        // sedangkan APK baru hanya membawa {baru}.
        if (unduh.none { it in terpasang }) {
            return "APK ini ditandatangani kunci berbeda, jadi tidak bisa memperbarui TaskKu."
        }
        return null
    }

    private fun signatureFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    /**
     * Sidik SHA-256 sertifikat yang sah untuk paket ini.
     *
     * Untuk APK yang diunduh: sertifikat yang benar-benar menandatanganinya.
     * Untuk aplikasi terpasang: seluruh riwayat rotasi, karena kunci lama masih
     * dipercaya sampai APK baru dipasang. Perbedaan ini disengaja dan
     * perbandingannya memakai irisan, bukan kesamaan himpunan.
     */
    private fun currentSigners(info: android.content.pm.PackageInfo): Set<String> {
        val certs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return emptySet()
            if (signing.hasMultipleSigners()) signing.apkContentsSigners
            else signing.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        return certs.orEmpty().mapNotNull { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    // ------------------------------------------------------------- pemasangan

    private fun commit(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL,
        )
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("taskku.apk", 0, apk.length()).use { output ->
                        input.copyTo(output, 64 * 1024)
                        session.fsync(output)
                    }
                }
                val intent = Intent(ctx, UpdateInstallReceiver::class.java)
                    .setAction(UpdateInstallReceiver.ACTION_STATUS)
                // Sesi dicatat agar status dari percobaan lama tidak menimpa
                // percobaan yang sedang berjalan.
                UpdateInstallReceiver.expectSession(sessionId)
                // FLAG_MUTABLE wajib: PackageInstaller menulis extras status ke
                // PendingIntent ini, dan itu tidak mungkin dengan immutable.
                val pi = PendingIntent.getBroadcast(
                    ctx,
                    sessionId,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pi.intentSender)
            }
        } catch (e: Exception) {
            emit(InstallState.Failed(e.message ?: "Pemasangan gagal."))
        } finally {
            // Sistem sudah menyalin isi sesi; berkas cache tidak diperlukan lagi.
            apk.delete()
        }
    }
}

/**
 * Menerima hasil pemasangan dari PackageInstaller.
 *
 * Harus didaftarkan di manifest: intent status dikirim ke komponen eksplisit
 * ini, dan receiver yang hanya dideklarasikan runtime bisa saja sudah mati saat
 * dialog sistem selesai.
 */
class UpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_STATUS) return
        // Hanya sesi yang sedang diharapkan. Tanpa ini, status dari percobaan
        // lama (bila sesi kedua sempat dibuat) bisa dianggap milik percobaan baru.
        if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != expectedSessionId) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Sistem minta dialog konfirmasi dibuka oleh aplikasi.
                val confirm = intent.getParcelableExtra(
                    Intent.EXTRA_INTENT,
                    Intent::class.java,
                ) ?: @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    pending = confirm
                    try {
                        context.startActivity(confirm)
                    } catch (e: Exception) {
                        // Android 10+ membatasi start activity dari background.
                        // Coba lagi dari main thread sebentar lagi (app biasanya
                        // masih di depan saat pengguna baru saja menekan tombol),
                        // lalu MainActivity meluncurkannya lewat onResume.
                        e.printStackTrace()
                        // Handler sendiri, bukan milik ApkInstaller: receiver
                        // boleh hidup di proses yang sama sekali berbeda.
                        Handler(Looper.getMainLooper()).postDelayed(
                            { ApkInstaller.resumePendingInstall() },
                            PENDING_RETRY_MS,
                        )
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                pending = null
                UpdateCenter.onInstallResult(InstallState.Installed)
            }
            else -> {
                pending = null
                val pesan = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                UpdateCenter.onInstallResult(
                    InstallState.Failed(pesan ?: "Pemasangan dibatalkan."),
                )
            }
        }
    }

    companion object {
        const val ACTION_STATUS = "com.taskku.UPDATE_INSTALL_STATUS"
        private const val PENDING_RETRY_MS = 500L

        @Volatile
        private var pending: Intent? = null

        @Volatile
        private var expectedSessionId: Int = -1

        fun expectSession(id: Int) {
            expectedSessionId = id
        }

        /**
         * Ambil intent konfirmasi yang tertunda. Dihapus setelah dibaca supaya
         * tidak diluncurkan dua kali.
         */
        fun takePendingIntent(): Intent? = pending?.also { pending = null }
    }
}
