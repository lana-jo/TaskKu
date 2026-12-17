package com.taskku.data

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.NSDateComponents
import platform.Foundation.timeIntervalSince1970
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusEphemeral
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Pengingat iOS memakai UNUserNotificationCenter: sistem yang menjadwalkan dan
 * menampilkan, jadi notifikasi tetap muncul walau aplikasi ditutup.
 *
 * Id notifikasi = "taskku-<taskId>", sehingga menjadwalkan ulang task yang sama
 * menimpa jadwal lama alih-alih menumpuk.
 */
@OptIn(ExperimentalForeignApi::class)
actual object ReminderScheduler {
    private const val PREFIX = "taskku-"

    actual val available: Boolean = true

    private val center: UNUserNotificationCenter
        get() = UNUserNotificationCenter.currentNotificationCenter()

    /**
     * Status izin hanya bisa dibaca lewat callback, jadi disimpan di sini.
     * Nilai awal false: sebelum dicek, UI tidak boleh menganggap izin ada.
     */
    private var izinDiberikan: Boolean = false

    /**
     * Delegate wajib dipasang agar notifikasi tetap tampil saat aplikasi
     * sedang dibuka (iOS menyembunyikannya bila tidak ada delegate).
     */
    private val delegate = ForegroundDelegate()

    /** Panggil sekali di awal; aman dipanggil berulang. */
    fun pasangDelegate() {
        center.delegate = delegate
    }

    private fun identifier(taskId: Int) = "$PREFIX$taskId"

    actual fun isPermissionGranted(): Boolean {
        // Segarkan di latar; pemanggil memakai nilai yang tersimpan sekarang.
        center.getNotificationSettingsWithCompletionHandler { settings ->
            izinDiberikan = settings?.authorizationStatus.isGranted()
        }
        return izinDiberikan
    }

    /**
     * Cek izin akurat; callback selalu dijalankan di main thread supaya aman
     * dipakai untuk memperbarui state Compose.
     */
    actual fun checkPermission(onResult: (Boolean) -> Unit) {
        center.getNotificationSettingsWithCompletionHandler { settings ->
            val granted = settings?.authorizationStatus.isGranted()
            izinDiberikan = granted
            dispatch_async(dispatch_get_main_queue()) { onResult(granted) }
        }
    }

    actual fun requestPermission(onResult: (Boolean) -> Unit) {
        val options = UNAuthorizationOptionAlert or
            UNAuthorizationOptionSound or
            UNAuthorizationOptionBadge
        center.requestAuthorizationWithOptions(options) { granted, _ ->
            izinDiberikan = granted
            // Callback sistem datang di queue latar; UI Compose harus di main.
            dispatch_async(dispatch_get_main_queue()) { onResult(granted) }
        }
    }

    actual fun schedule(taskId: Int, title: String, triggerAtMillis: Long) {
        pasangDelegate()
        // UNCalendarNotificationTrigger dipakai, bukan timeInterval: jadwal
        // absolut tidak bergeser saat zona waktu atau DST berubah.
        val sekarang = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
        if (triggerAtMillis <= sekarang) return

        // Komponen dihitung lewat kotlinx-datetime (zona sistem), bukan NSDate,
        // supaya konversi epoch konsisten dengan sisa aplikasi.
        val waktuLokal = Instant.fromEpochMilliseconds(triggerAtMillis)
            .toLocalDateTime(TimeZone.currentSystemDefault())
        val komponen = NSDateComponents().apply {
            setYear(waktuLokal.year.toLong())
            setMonth(waktuLokal.monthNumber.toLong())
            setDay(waktuLokal.dayOfMonth.toLong())
            setHour(waktuLokal.hour.toLong())
            setMinute(waktuLokal.minute.toLong())
        }

        val content = UNMutableNotificationContent().apply {
            setTitle(title)
            setBody("Tugas ini sebentar lagi jatuh tempo.")
            setSound(UNNotificationSound.defaultSound())
        }
        val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(
            dateComponents = komponen,
            repeats = false,
        )
        val request = UNNotificationRequest.requestWithIdentifier(
            identifier = identifier(taskId),
            content = content,
            trigger = trigger,
        )
        center.addNotificationRequest(request) { error ->
            error?.let { println("Gagal menjadwalkan pengingat $taskId: ${it.localizedDescription}") }
        }
    }

    actual fun cancel(taskId: Int) {
        center.removePendingNotificationRequestsWithIdentifiers(listOf(identifier(taskId)))
        center.removeDeliveredNotificationsWithIdentifiers(listOf(identifier(taskId)))
    }

    actual fun cancelAll() {
        center.removeAllPendingNotificationRequests()
        center.removeAllDeliveredNotifications()
    }
}

/**
 * Provisionally authorized (notifikasi senyap) dan ephemeral (App Clip) juga
 * berarti notifikasi benar-benar terkirim. Menganggapnya ditolak membuat UI
 * menyuruh pengguna memberi izin yang sudah ada.
 */
private fun Long?.isGranted(): Boolean =
    this == UNAuthorizationStatusAuthorized ||
        this == UNAuthorizationStatusProvisional ||
        this == UNAuthorizationStatusEphemeral

/** Menampilkan notifikasi walau aplikasi sedang di depan. */
@OptIn(ExperimentalForeignApi::class)
private class ForegroundDelegate : NSObject(), UNUserNotificationCenterDelegateProtocol {
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        willPresentNotification: UNNotification,
        withCompletionHandler: (platform.UserNotifications.UNNotificationPresentationOptions) -> Unit,
    ) {
        val opsi = UNNotificationPresentationOptionBanner or
            UNNotificationPresentationOptionList or
            UNNotificationPresentationOptionSound
        withCompletionHandler(opsi)
    }
}
