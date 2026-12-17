package com.taskku.data

/**
 * Desktop tidak memasang paket sendiri: distribusinya .deb/.rpm yang dipasang
 * oleh package manager sistem, bukan oleh aplikasi. [supported] = false supaya
 * dialog menawarkan "buka halaman unduhan", bukan tombol yang tidak berbuat apa-apa.
 */
actual object ApkInstaller {
    actual val supported: Boolean = false

    actual fun canInstall(): Boolean = false

    actual fun requestInstallPermission() = Unit

    actual fun start(
        url: String,
        expectedVersionCode: Int,
        onState: (InstallState) -> Unit,
    ) {
        onState(InstallState.Failed("Platform ini tidak bisa memasang pembaruan sendiri."))
    }

    actual fun reset() = Unit

    actual fun resumePendingInstall() = Unit
}
