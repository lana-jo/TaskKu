package com.taskku.data

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Pengingat Android memakai AlarmManager + BroadcastReceiver, bukan WorkManager:
 * jadwalnya tepat pada menit tertentu, dan alarm tetap berbunyi walau proses
 * aplikasi sudah dimatikan. WorkManager punya toleransi keterlambatan yang
 * terlalu longgar untuk pengingat tugas.
 *
 * Hanya memakai API platform (minSdk 26), jadi tidak menambah dependency.
 */
actual object ReminderScheduler {
    private const val CHANNEL_ID = "taskku_reminders"
    private const val PREFS = "taskku_reminders"
    private const val KEY_IDS = "scheduled_task_ids"

    actual val available: Boolean = true

    /**
     * Dipasang MainActivity.onCreate, dilepas onDestroy. Permintaan izin
     * POST_NOTIFICATIONS butuh Activity, sementara lapisan data tidak punya
     * akses ke sana.
     */
    var izinRequester: (((Boolean) -> Unit) -> Unit)? = null

    private val context: Context?
        get() = AndroidDatabase.appContext

    private fun manager(ctx: Context): NotificationManager? =
        ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    /**
     * Daftar id yang alarmnya sedang terpasang. Disimpan di SharedPreferences
     * karena alarm bertahan melewati proses aplikasi: cancelAll() tidak bisa
     * mengetahui id-nya dari memori saja, dan menebak dari NotificationManager
     * tidak akan menemukan alarm yang belum berbunyi.
     */
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun idsTerjadwal(ctx: Context): Set<Int> =
        prefs(ctx).getStringSet(KEY_IDS, emptySet())?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet()

    private fun simpanIds(ctx: Context, ids: Set<Int>) {
        prefs(ctx).edit().putStringSet(KEY_IDS, ids.map { it.toString() }.toSet()).apply()
    }

    private fun tandaiTerjadwal(ctx: Context, taskId: Int) =
        simpanIds(ctx, idsTerjadwal(ctx) + taskId)

    /** Dipanggil juga oleh receiver: id yang sudah berbunyi tidak perlu disimpan. */
    internal fun tandaiBatal(ctx: Context, taskId: Int) =
        simpanIds(ctx, idsTerjadwal(ctx) - taskId)

    actual fun isPermissionGranted(): Boolean {
        val ctx = context ?: return false
        // Sejak API 33 notifikasi butuh izin runtime. Di bawah itu izin
        // dianggap diberikan (hanya bisa dimatikan lewat setelan sistem).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    actual fun checkPermission(onResult: (Boolean) -> Unit) = onResult(isPermissionGranted())

    actual fun requestPermission(onResult: (Boolean) -> Unit) {
        // Bila Activity sudah memasang requester, dialog izin sistem muncul;
        // kalau belum (mis. dipanggil sebelum onCreate selesai), laporkan
        // status apa adanya tanpa berpura-pura berhasil.
        val requester = izinRequester
        if (requester != null) requester(onResult) else onResult(isPermissionGranted())
    }

    private fun pendingIntent(
        ctx: Context,
        taskId: Int,
        title: String? = null,
        flags: Int,
    ): PendingIntent? {
        val intent = Intent(ctx, ReminderReceiver::class.java).apply {
            // Identitas PendingIntent ditentukan requestCode + action + data,
            // jadi extras aman dibawa di sini untuk dibaca receiver tanpa
            // mengubah matching saat cancel().
            if (title != null) {
                putExtra(ReminderReceiver.EXTRA_TASK_ID, taskId)
                putExtra(ReminderReceiver.EXTRA_TITLE, title)
            }
        }
        return PendingIntent.getBroadcast(ctx, taskId, intent, flags)
    }

    actual fun schedule(taskId: Int, title: String, triggerAtMillis: Long) {
        val ctx = context ?: return
        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        ensureChannel(ctx)

        val pending = pendingIntent(
            ctx,
            taskId,
            title = title,
            flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return

        // Izin alarm tepat bisa dicabut pengguna di API 31+. Bila tidak
        // diizinkan, jatuh ke alarm inexact agar pengingat tetap ada
        // daripada hilang diam-diam.
        val bisaTepat = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            alarmManager.canScheduleExactAlarms()
        try {
            if (bisaTepat) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            }
            tandaiTerjadwal(ctx, taskId)
        } catch (e: SecurityException) {
            // Jangan crash hanya karena izin alarm dicabut di tengah jalan.
            e.printStackTrace()
        }
    }

    actual fun cancel(taskId: Int) {
        val ctx = context ?: return
        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        // FLAG_NO_CREATE: jangan membuat PendingIntent baru hanya untuk
        // membatalkannya.
        val pending = pendingIntent(
            ctx,
            taskId,
            flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pending != null) {
            alarmManager?.cancel(pending)
            pending.cancel()
        }
        tandaiBatal(ctx, taskId)
        // Notifikasi yang sudah tampil ikut dibersihkan (mis. task dicentang
        // selesai setelah alarm berbunyi).
        manager(ctx)?.cancel(taskId)
    }

    actual fun cancelAll() {
        val ctx = context ?: return
        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        // Batalkan alarm yang MASIH terjadwal, bukan hanya notifikasi yang
        // sudah tampil. Tanpa ini, mematikan pengingat di pengaturan tidak
        // menghentikan alarm apa pun.
        for (id in idsTerjadwal(ctx)) {
            val pending = pendingIntent(
                ctx,
                id,
                flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            if (pending != null) {
                alarmManager?.cancel(pending)
                pending.cancel()
            }
        }
        simpanIds(ctx, emptySet())
        manager(ctx)?.cancelAll()
    }

    /** Kanal notifikasi wajib ada sebelum notifikasi bisa tampil (API 26+). */
    internal fun ensureChannel(ctx: Context): NotificationManager? {
        val nm = manager(ctx) ?: return null
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return nm
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Pengingat tugas",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Pemberitahuan saat tugas yang kamu tandai pengingat sudah dekat"
            },
        )
        return nm
    }

    /** Dipakai [ReminderReceiver] untuk membangun notifikasi. */
    internal fun buildNotification(ctx: Context, taskId: Int, title: String): Notification {
        val bukaApp = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = bukaApp?.let {
            PendingIntent.getActivity(
                ctx,
                taskId,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        return Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText("Tugas ini sebentar lagi jatuh tempo.")
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
    }
}

/**
 * Menerima alarm, lalu menampilkan notifikasi. Wajib didaftarkan di manifest:
 * BroadcastReceiver yang hanya dipakai AlarmManager tidak bisa didaftarkan
 * runtime sejak Android 8.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getIntExtra(EXTRA_TASK_ID, -1)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: return
        if (taskId < 0) return
        // Receiver bisa dijalankan sebagai proses baru saat aplikasi mati;
        // jangan bergantung pada Application sudah berjalan lebih dulu.
        AndroidDatabase.appContext = context.applicationContext
        // Hormati preferensi pengguna: alarm yang terlanjur terpasang sebelum
        // toggle dimatikan tidak boleh tetap memunculkan notifikasi.
        if (!AppSettings.notificationsEnabled) return
        if (!ReminderScheduler.isPermissionGranted()) return
        val manager = ReminderScheduler.ensureChannel(context) ?: return
        try {
            manager.notify(taskId, ReminderScheduler.buildNotification(context, taskId, title))
            // Jadwal ini sudah dipakai; buang dari daftar agar cancelAll tidak
            // mengiterasi id mati.
            ReminderScheduler.tandaiBatal(context, taskId)
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    companion object {
        const val EXTRA_TASK_ID = "taskku.taskId"
        const val EXTRA_TITLE = "taskku.title"
    }
}

/**
 * AlarmManager mengosongkan semua alarm saat perangkat reboot, jadi jadwal
 * harus dibangun ulang. Membaca TaskRepository.tasks memicu init repository
 * yang memang menyelaraskan ulang seluruh jadwal.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        AndroidDatabase.appContext = context.applicationContext
        // Menyentuh daftar task memicu TaskRepository.init -> Reminders.sync.
        TaskRepository.tasks.size
    }
}
