package com.taskku.data

/**
 * Desktop tidak punya notifikasi lokal terjadwal lintas platform (Linux tidak
 * menyediakan penjadwal tahan-reboot, dan aplikasi desktop TaskKu tidak
 * berjalan sebagai service). No-op jujur: [available] = false supaya UI tidak
 * menjanjikan sesuatu yang tidak akan terjadi.
 */
actual object ReminderScheduler {
    actual val available: Boolean = false

    actual fun isPermissionGranted(): Boolean = false

    actual fun checkPermission(onResult: (Boolean) -> Unit) = onResult(false)

    actual fun requestPermission(onResult: (Boolean) -> Unit) = onResult(false)

    actual fun schedule(taskId: Int, title: String, triggerAtMillis: Long) = Unit

    actual fun cancel(taskId: Int) = Unit

    actual fun cancelAll() = Unit
}
