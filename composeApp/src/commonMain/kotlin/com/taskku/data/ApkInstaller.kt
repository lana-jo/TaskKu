package com.taskku.data

/**
 * Progres pemasangan pembaruan dari dalam aplikasi.
 *
 * Dipisahkan dari [UpdateStatus] karena siklus hidupnya berbeda: status versi
 * bertahan selama sesi, sedangkan unduhan bisa dimulai ulang dan bisa gagal di
 * tengah jalan. UI memakai ini untuk menampilkan progres dan pesan kegagalan
 * yang spesifik.
 */
sealed interface InstallState {
    /** Belum ada unduhan berjalan. */
    data object Idle : InstallState

    /** Sedang mengunduh; [percent] null bila server tidak mengirim panjang isi. */
    data class Downloading(val percent: Int?) : InstallState

    /** Unduhan selesai, sedang diperiksa sebelum dipasang. */
    data object Verifying : InstallState

    /** Dialog pemasangan sistem terbuka; aplikasi tidak lagi memegang kendali. */
    data object AwaitingUser : InstallState

    /** Pemasangan diterima sistem. */
    data object Installed : InstallState

    data class Failed(val message: String) : InstallState
}

/**
 * Pemasangan APK pembaruan tanpa keluar aplikasi.
 *
 * Alur di Android: unduh ke cache aplikasi, verifikasi paket dan tanda
 * tangannya, lalu serahkan ke `PackageInstaller`. Android tetap menampilkan
 * dialog konfirmasi instalasi sendiri: itu keputusan pengguna dan tidak bisa
 * dilewati aplikasi pihak ketiga.
 *
 * [supported] false berarti platform tidak bisa memasang paket sendiri
 * (desktop, iOS, web), sehingga UI memakai tombol yang membuka halaman unduhan.
 */
expect object ApkInstaller {
    val supported: Boolean

    /** Izin "pasang aplikasi tidak dikenal" sudah diberikan? */
    fun canInstall(): Boolean

    /** Buka layar setelan agar pengguna memberi izin pemasangan. */
    fun requestInstallPermission()

    /**
     * Mulai unduh lalu pasang. [onState] dipanggil di thread UI setiap kali
     * progres berubah. [expectedVersionCode] wajib cocok dengan isi APK:
     * manifest bisa saja menunjuk berkas versi lain, dan memasang versi yang
     * tidak dimaksudkan lebih buruk daripada gagal dengan jelas.
     *
     * Aman dipanggil ulang setelah gagal: unduhan lama dibatalkan dan berkas
     * sementara ditimpa.
     */
    fun start(
        url: String,
        expectedVersionCode: Int,
        onState: (InstallState) -> Unit,
    )

    /** Batalkan unduhan berjalan (bila ada) dan kembalikan UI ke keadaan awal. */
    fun reset()

    /**
     * Jalankan dialog pemasangan yang sempat tertunda. Receiver status tidak
     * selalu boleh membuka activity (batasan background start), jadi activity
     * memanggil ini saat kembali ke depan.
     */
    fun resumePendingInstall()
}
