package com.taskku.data

/**
 * iOS tidak memeriksa pembaruan: distribusi lewat App Store (bila nanti
 * diterbitkan) sudah punya mekanisme pembaruan sendiri, dan memasang IPA di
 * luar App Store butuh sertifikat per perangkat. Menjanjikan pemeriksaan di
 * sini akan jadi tombol palsu, jadi [supported] = false.
 */
actual object UpdatePlatform {
    actual val supported: Boolean = false

    actual suspend fun fetchManifest(url: String): String? = null

    actual fun notifyUpdateAvailable(versionName: String, notes: String, downloadUrl: String): Boolean = false

    actual fun openDownloadPage(url: String) = Unit
}
