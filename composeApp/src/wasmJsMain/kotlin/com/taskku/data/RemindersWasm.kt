package com.taskku.data

/**
 * Browser tidak bisa menjadwalkan notifikasi yang tetap berbunyi saat tab
 * ditutup tanpa service worker + push server. Belum ada, jadi no-op jujur:
 * [available] = false supaya UI tidak menjanjikan pengingat.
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
