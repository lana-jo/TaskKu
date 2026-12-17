package com.taskku.data

/**
 * iOS tidak mengizinkan aplikasi memasang paket sendiri; pembaruan hanya lewat
 * App Store. [supported] = false.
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
        onState(InstallState.Failed("Pembaruan di iOS lewat App Store."))
    }

    actual fun reset() = Unit

    actual fun resumePendingInstall() = Unit
}
