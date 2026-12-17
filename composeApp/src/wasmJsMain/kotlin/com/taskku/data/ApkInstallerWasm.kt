package com.taskku.data

/**
 * Browser tidak bisa memasang APK; aplikasi web selalu versi terbaru saat
 * dimuat ulang. [supported] = false.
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
        onState(InstallState.Failed("Aplikasi web tidak perlu dipasang ulang."))
    }

    actual fun reset() = Unit

    actual fun resumePendingInstall() = Unit
}
