package com.taskku.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlinx.coroutines.sync.Mutex

/**
 * Pusat pemeriksaan pembaruan: satu status untuk seluruh aplikasi, dipakai
 * bersama oleh layar Profil dan dialog pembaruan.
 *
 * Pemeriksaan otomatis dibatasi sekali sehari (lihat [Updates.shouldCheck])
 * dan kegagalannya tidak mengubah apa pun di layar: kalau jaringan mati,
 * aplikasi jalan seperti biasa. Pemeriksaan manual dari layar Profil justru
 * melaporkan kegagalan, karena pengguna menunggu jawaban.
 */
object UpdateCenter {

    /**
     * Manifest statis di repositori publik. Bukan API: tidak ada rate limit,
     * tidak butuh token, dan bisa dibuka dengan `curl` untuk verifikasi.
     *
     * Berkas ini wajib ada di branch main sebelum build dengan fitur ini
     * dirilis; lihat langkah verifikasi di `.github/workflows/release.yml`.
     */
    const val MANIFEST_URL =
        "https://raw.githubusercontent.com/lana-jo/TaskKu/main/updates/android.json"

    /** Jeda percobaan ulang setelah gagal, lebih pendek dari jeda sukses. */
    const val FAILURE_RETRY_MS = 60L * 60 * 1000

    var status: UpdateStatus by mutableStateOf<UpdateStatus>(UpdateStatus.Idle)
        private set

    /** Dialog pembaruan sedang tampil. */
    var dialogVisible: Boolean by mutableStateOf(false)
        private set

    /** Progres unduhan/pemasangan; dipakai dialog untuk menampilkan status. */
    var installState: InstallState by mutableStateOf<InstallState>(InstallState.Idle)
        private set

    /** true bila platform bisa memasang APK sendiri (hanya Android). */
    val canInstallInApp: Boolean get() = ApkInstaller.supported

    /** Izin pemasangan "aplikasi tidak dikenal" sudah diberikan? */
    fun canInstall(): Boolean = ApkInstaller.supported && ApkInstaller.canInstall()

    /** Buka setelan izin pemasangan. */
    fun requestInstallPermission() {
        if (ApkInstaller.supported) ApkInstaller.requestInstallPermission()
    }

    /** Lanjutkan dialog pemasangan yang tertunda; dipanggil saat app kembali ke depan. */
    fun resumePendingInstall() {
        if (ApkInstaller.supported) ApkInstaller.resumePendingInstall()
    }

    /**
     * Unduh dan pasang pembaruan di dalam aplikasi. Gagal dengan tenang: pesan
     * disimpan di [installState], tidak ada exception yang bocor ke UI.
     */
    fun installUpdate() {
        val info = (status as? UpdateStatus.Available)?.info ?: return
        if (!ApkInstaller.supported || info.downloadUrl.isBlank()) return
        ApkInstaller.start(
            url = info.downloadUrl,
            expectedVersionCode = info.versionCode,
        ) { state -> installState = state }
    }

    /** Batalkan unduhan dan kembalikan dialog ke tombol awal. */
    fun cancelInstall() {
        ApkInstaller.reset()
        installState = InstallState.Idle
    }

    /**
     * Hasil pemasangan dari receiver sistem. Dipanggil dari luar alur [ApkInstaller]
     * karena dialog konfirmasi Android berjalan setelah installer selesai.
     */
    fun onInstallResult(state: InstallState) {
        installState = state
    }

    // Mutex, bukan flag boolean: dua pemanggil (cek otomatis + tombol Profil)
    // tidak boleh menjalankan dua request sekaligus.
    private val gate = Mutex()

    /** Version code yang sudah ditutup pengguna; dialog tidak muncul lagi. */
    private var dismissedCode: Int = AppSettings.dismissedUpdateCode

    /** Version code yang notifikasinya sudah dikirim; 0 = belum pernah. */
    private var notifiedCode: Int = AppSettings.notifiedUpdateCode

    /**
     * Periksa versi terbaru. [manual] = true dipanggil dari tombol Profil,
     * sehingga melewati batas harian dan kegagalan dilaporkan ke UI.
     */
    suspend fun check(manual: Boolean = false) {
        if (!UpdatePlatform.supported) return
        if (!gate.tryLock()) return
        try {
            val now = Clock.System.now().toEpochMilliseconds()
            if (!manual && !Updates.shouldCheck(AppSettings.lastUpdateCheck, now)) return

            // Dicatat sebelum status diubah ke Checking: setelah itu
            // "status is Available" selalu false dan guard di bawah mati.
            val sudahTahu = status as? UpdateStatus.Available
            status = UpdateStatus.Checking
            try {
                val raw = UpdatePlatform.fetchManifest(MANIFEST_URL)
                val info = raw?.let { Updates.parseManifest(it) }
                val hasil = when {
                    raw == null -> UpdateStatus.Failed("Tidak bisa menghubungi server pembaruan.")
                    else -> Updates.decide(AppVersion.code, AppVersion.name, info)
                }

                // Jangan turunkan status yang sudah diketahui hanya karena
                // jaringan sedang mati: pengguna kehilangan jalan ke dialog.
                status = if (!manual && sudahTahu != null && hasil is UpdateStatus.Failed) {
                    sudahTahu
                } else {
                    hasil
                }

                // Waktu percobaan dicatat agar perangkat offline tidak mencoba
                // di setiap pembukaan aplikasi. Kegagalan dijadwalkan ulang
                // lebih cepat daripada keberhasilan supaya tidak tertunda
                // sehari penuh setelah koneksi pulih.
                AppSettings.setLastUpdateCheck(
                    if (raw != null) now else now - Updates.CHECK_INTERVAL_MS + FAILURE_RETRY_MS,
                )

                val tersedia = status as? UpdateStatus.Available
                if (tersedia != null) tampilkan(tersedia) else dialogVisible = false
            } catch (e: CancellationException) {
                // Komposisi dibatalkan saat pemeriksaan berjalan (mis. logout).
                // Tanpa ini status tertinggal di Checking dan baris Profil macet.
                if (status is UpdateStatus.Checking) status = UpdateStatus.Idle
                throw e
            }
        } finally {
            gate.unlock()
        }
    }

    private fun tampilkan(tersedia: UpdateStatus.Available) {
        if (tersedia.info.versionCode == dismissedCode) return
        dialogVisible = true
        // Notifikasi OS hanya sekali per versi. Memeriksa ulang setiap hari
        // tidak boleh berarti mengganggu pengguna setiap hari.
        if (tersedia.info.versionCode == notifiedCode) return
        val terkirim = UpdatePlatform.notifyUpdateAvailable(
            versionName = tersedia.info.versionName,
            notes = tersedia.info.notes,
            downloadUrl = tersedia.info.downloadUrl,
        )
        // Tandai hanya bila notifikasi benar-benar tampil: tanpa izin, percobaan
        // berikutnya masih boleh mencoba lagi.
        if (terkirim) {
            notifiedCode = tersedia.info.versionCode
            AppSettings.setNotifiedUpdateCode(notifiedCode)
        }
    }

    /** Tampilkan lagi dialog untuk pembaruan yang sudah diketahui. */
    fun showDialog() {
        if (status is UpdateStatus.Available) dialogVisible = true
    }

    /** Tutup dialog dan jangan munculkan lagi untuk versi ini. */
    fun dismiss() {
        dialogVisible = false
        // Selalu hentikan unduhan. Pemasangan yang sudah diserahkan ke sistem
        // tetap dilaporkan lewat onInstallResult(), bukan lewat callback
        // installer, jadi membersihkan di sini aman.
        cancelInstall()
        val code = (status as? UpdateStatus.Available)?.info?.versionCode ?: return
        dismissedCode = code
        AppSettings.setDismissedUpdateCode(code)
    }

    /**
     * Tutup tanpa mengingat versi. Dipakai saat status tidak lagi punya isi
     * dialog; tanpa ini [dialogVisible] bisa tertinggal true tanpa UI.
     */
    fun dismissTransient() {
        dialogVisible = false
    }

    fun openDownloadPage() {
        val url = (status as? UpdateStatus.Available)?.info?.downloadUrl.orEmpty()
        if (url.isNotBlank()) UpdatePlatform.openDownloadPage(url)
    }
}

