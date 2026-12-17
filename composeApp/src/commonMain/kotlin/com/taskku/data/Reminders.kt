package com.taskku.data

import kotlin.time.Clock
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * Kontrak penjadwalan pengingat ke sistem operasi.
 *
 * Implementasi per platform:
 * - Android : AlarmManager (tetap berbunyi walau proses aplikasi dimatikan)
 * - iOS     : UNUserNotificationCenter
 * - desktop : tidak ada padanan terjadwal, no-op
 * - wasmJs  : tidak ada, no-op
 *
 * [available] hanya true bila platform benar-benar bisa menjadwalkan. UI tidak
 * boleh menjanjikan pengingat bila nilainya false.
 */
expect object ReminderScheduler {
    /** Platform ini punya notifikasi lokal terjadwal. */
    val available: Boolean

    /** Izin sudah diberikan? Platform tanpa izin mengembalikan true. */
    fun isPermissionGranted(): Boolean

    /**
     * Cek izin secara akurat dan laporkan lewat callback. Dipakai UI saat layar
     * dibuka: di iOS status hanya bisa dibaca asinkron, jadi nilai
     * [isPermissionGranted] bisa basi.
     */
    fun checkPermission(onResult: (Boolean) -> Unit)

    /** Minta izin bila perlu; callback dipanggil di thread UI. */
    fun requestPermission(onResult: (Boolean) -> Unit)

    /** Jadwalkan satu notifikasi; id = id task, sehingga jadwal lama tertimpa. */
    fun schedule(taskId: Int, title: String, triggerAtMillis: Long)

    /** Batalkan notifikasi milik satu task. */
    fun cancel(taskId: Int)

    /** Batalkan semua notifikasi aplikasi ini. */
    fun cancelAll()
}

/**
 * Logika pengingat yang murni dan bisa diuji: kapan notifikasi harus berbunyi,
 * task mana yang perlu dijadwalkan, dan kapan jadwal dibatalkan. Tidak
 * menyentuh OS secara langsung sehingga bisa diuji dengan fake scheduler.
 */
object Reminders {

    /** Notifikasi berbunyi sekian menit sebelum jam tugas. */
    const val LEAD_MINUTES = 10

    /**
     * Waktu notifikasi untuk [task] dalam epoch milidetik, atau null bila task
     * tidak layak dijadwalkan: pengingat mati, sudah selesai, jam tidak valid,
     * atau waktunya sudah lewat. Notifikasi masa lalu sengaja tidak
     * dijadwalkan karena Android/iOS akan memicunya seketika.
     */
    fun triggerAtMillis(
        task: Task,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
    ): Long? {
        if (!task.reminder || task.isDone) return null
        val time = parseTime(task.time) ?: return null
        val instant = LocalDateTime(task.date, time).toInstant(timeZone)
        val trigger = instant.toEpochMilliseconds() - LEAD_MINUTES * 60_000L
        return trigger.takeIf { it > nowMillis }
    }

    /** "HH:MM" menjadi LocalTime; null bila formatnya tidak dikenali. */
    fun parseTime(raw: String): LocalTime? {
        val parts = raw.trim().split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return LocalTime(hour, minute)
    }

    /**
     * Selaraskan seluruh jadwal OS dengan daftar task saat ini. Pengingat
     * dimatikan di pengaturan berarti semua jadwal dibatalkan: preferensi
     * pengguna menang atas data, supaya tidak ada notifikasi yang tetap
     * berbunyi setelah dimatikan.
     */
    fun sync(
        tasks: List<Task>,
        enabled: Boolean,
        nowMillis: Long = Clock.System.now().toEpochMilliseconds(),
        scheduler: ReminderSchedulerContract = PlatformReminderScheduler,
    ) {
        if (!enabled || !scheduler.available) {
            scheduler.cancelAll()
            return
        }
        // Task yang tidak lagi layak dibatalkan; yang lain dijadwalkan ulang
        // (id sama menimpa jadwal lama, jadi tidak ada duplikat).
        for (task in tasks) {
            val trigger = triggerAtMillis(task, nowMillis)
            if (trigger == null) {
                scheduler.cancel(task.id)
            } else {
                scheduler.schedule(task.id, task.title, trigger)
            }
        }
    }

    /** Jadwalkan ulang satu task setelah ditambah atau diubah. */
    fun syncOne(
        task: Task,
        enabled: Boolean,
        nowMillis: Long = Clock.System.now().toEpochMilliseconds(),
        scheduler: ReminderSchedulerContract = PlatformReminderScheduler,
    ) {
        if (!enabled || !scheduler.available) return
        val trigger = triggerAtMillis(task, nowMillis)
        if (trigger == null) scheduler.cancel(task.id)
        else scheduler.schedule(task.id, task.title, trigger)
    }

    /** Batalkan pengingat satu task setelah dihapus atau dicentang selesai. */
    fun cancelOne(taskId: Int, scheduler: ReminderSchedulerContract = PlatformReminderScheduler) {
        scheduler.cancel(taskId)
    }
}

/**
 * Antarmuka yang dipakai [Reminders]. Memisahkan logika dari `expect object`
 * supaya pengujian memakai fake dan tidak menyentuh OS.
 */
interface ReminderSchedulerContract {
    val available: Boolean
    fun schedule(taskId: Int, title: String, triggerAtMillis: Long)
    fun cancel(taskId: Int)
    fun cancelAll()
}

/** Jembatan dari `expect object ReminderScheduler` ke [ReminderSchedulerContract]. */
object PlatformReminderScheduler : ReminderSchedulerContract {
    override val available: Boolean get() = ReminderScheduler.available

    override fun schedule(taskId: Int, title: String, triggerAtMillis: Long) =
        ReminderScheduler.schedule(taskId, title, triggerAtMillis)

    override fun cancel(taskId: Int) = ReminderScheduler.cancel(taskId)

    override fun cancelAll() = ReminderScheduler.cancelAll()
}
