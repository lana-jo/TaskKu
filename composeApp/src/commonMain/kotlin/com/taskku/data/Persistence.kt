package com.taskku.data

import app.cash.sqldelight.db.SqlDriver
import com.taskku.db.TaskDb

/**
 * Membuat driver SQLite per-platform:
 * - desktop : JdbcSqliteDriver → ~/.taskku/taskku.db
 * - android : AndroidSqliteDriver → database internal aplikasi
 * - iOS     : NativeSqliteDriver → dokumen aplikasi
 * - wasmJs  : null (belum ada driver web) → repository jatuh ke mode in-memory
 */
expect fun createTaskDbDriver(): SqlDriver?

/** Satu instance TaskDb untuk seluruh aplikasi; null berarti platform tanpa storage. */
internal object TaskDbHolder {
    val db: TaskDb? by lazy {
        try {
            createTaskDbDriver()?.let { TaskDb(it) }
        } catch (e: Exception) {
            // DB korup / disk penuh / init gagal → degradasi in-memory, jangan crash.
            e.printStackTrace()
            null
        }
    }
}

/** Pengaturan aplikasi yang tersimpan permanen (tabel settings). */
object AppSettings {
    private val queries get() = TaskDbHolder.db?.taskQueries

    /** null = ikut tema sistem; true/false = override manual dari layar Profil. */
    var darkOverride: Boolean? = loadDarkOverride()
        private set

    private fun loadDarkOverride(): Boolean? =
        when (queries?.selectSetting("darkTheme")?.executeAsOneOrNull()) {
            "true" -> true
            "false" -> false
            else -> null
        }

    fun setDarkOverride(value: Boolean?) {
        darkOverride = value
        queries?.putSetting("darkTheme", value?.toString() ?: "auto")
    }

    /** Preferensi notifikasi; belum ada notifikasi OS, ini murni simpanan pengaturan. */
    var notificationsEnabled: Boolean = loadNotificationsEnabled()
        private set

    private fun loadNotificationsEnabled(): Boolean =
        queries?.selectSetting("notifications")?.executeAsOneOrNull() != "false"

    fun setNotificationsEnabled(value: Boolean) {
        notificationsEnabled = value
        queries?.putSetting("notifications", value.toString())
    }

    /**
     * Waktu pemeriksaan pembaruan terakhir (epoch ms), 0 = belum pernah.
     * Disimpan agar pemeriksaan otomatis tidak berjalan di setiap pembukaan
     * aplikasi; lihat [Updates.shouldCheck].
     */
    var lastUpdateCheck: Long = queries?.selectSetting("lastUpdateCheck")
        ?.executeAsOneOrNull()?.toLongOrNull() ?: 0L
        private set

    fun setLastUpdateCheck(millis: Long) {
        lastUpdateCheck = millis
        queries?.putSetting("lastUpdateCheck", millis.toString())
    }

    /** Version code pembaruan yang sudah ditutup pengguna; 0 = belum ada. */
    var dismissedUpdateCode: Int = queries?.selectSetting("dismissedUpdateCode")
        ?.executeAsOneOrNull()?.toIntOrNull() ?: 0
        private set

    fun setDismissedUpdateCode(code: Int) {
        dismissedUpdateCode = code
        queries?.putSetting("dismissedUpdateCode", code.toString())
    }

    /**
     * Version code yang notifikasi sistemnya sudah dikirim. Notifikasi hanya
     * sekali per versi: memeriksa ulang setiap hari tidak boleh berarti
     * mengganggu pengguna setiap hari.
     */
    var notifiedUpdateCode: Int = queries?.selectSetting("notifiedUpdateCode")
        ?.executeAsOneOrNull()?.toIntOrNull() ?: 0
        private set

    fun setNotifiedUpdateCode(code: Int) {
        notifiedUpdateCode = code
        queries?.putSetting("notifiedUpdateCode", code.toString())
    }
}
