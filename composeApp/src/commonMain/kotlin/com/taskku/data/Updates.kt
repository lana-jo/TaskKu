package com.taskku.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Manifest pembaruan aplikasi.
 *
 * Berkas JSON statis yang dipublikasikan di repositori (lihat
 * `updates/android.json`), bukan API: tidak ada rate limit, tidak butuh token,
 * dan bisa diuji tanpa jaringan. CI menulis ulang berkas ini setiap rilis
 * (`versionCode` naik), jadi aplikasi yang sudah terpasang cukup membandingkan
 * angka versinya.
 */
@Serializable
data class UpdateInfo(
    /** Wajib naik setiap rilis; dipakai sebagai pembanding utama. */
    @SerialName("versionCode") val versionCode: Int,
    /** Ditampilkan ke pengguna, mis. "1.2.0". */
    @SerialName("versionName") val versionName: String,
    /** Ringkasan perubahan, satu poin per baris. */
    @SerialName("notes") val notes: String = "",
    /** Halaman rilis / unduhan APK. */
    @SerialName("downloadUrl") val downloadUrl: String = "",
    /** ISO-8601, hanya untuk ditampilkan. */
    @SerialName("publishedAt") val publishedAt: String? = null,
    /** true = pengguna tidak boleh menunda (mis. perbaikan keamanan). */
    @SerialName("mandatory") val mandatory: Boolean = false,
)

/** Hasil pemeriksaan versi, dari sudut pandang aplikasi yang sedang berjalan. */
sealed interface UpdateStatus {
    /** Belum pernah diperiksa pada sesi ini. */
    data object Idle : UpdateStatus

    data object Checking : UpdateStatus

    /** Versi terpasang sudah paling baru (atau manifest lebih lama). */
    data object UpToDate : UpdateStatus

    data class Available(
        val info: UpdateInfo,
        /** Versi yang sedang terpasang, untuk ditampilkan berdampingan. */
        val currentVersionName: String,
    ) : UpdateStatus

    data class Failed(val message: String) : UpdateStatus
}

/**
 * Logika pembaruan yang murni: parsing manifest, perbandingan versi, dan
 * penjadwalan pemeriksaan. Tidak menyentuh jaringan maupun OS sehingga bisa
 * diuji deterministik.
 */
object Updates {

    /** Jeda minimum antar pemeriksaan otomatis: sekali sehari. */
    const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * Manifest JSON menjadi [UpdateInfo]; null bila rusak atau tidak lengkap.
     * Manifest yang gagal diparse tidak boleh membuat aplikasi crash atau
     * menampilkan versi palsu.
     *
     * [downloadUrl] yang bukan HTTPS dibuang: nilainya datang dari berkas di
     * repositori publik, dan membukanya mentah-mentah akan membuka `intent:`,
     * `file:`, atau `javascript:` di perangkat pengguna.
     */
    fun parseManifest(raw: String): UpdateInfo? = runCatching {
        json.decodeFromString<UpdateInfo>(raw)
    }.getOrNull()
        ?.takeIf { it.versionCode > 0 && it.versionName.isNotBlank() }
        ?.let { info ->
            if (isSafeDownloadUrl(info.downloadUrl)) info
            else info.copy(downloadUrl = "", mandatory = false)
        }

    /** Hanya HTTPS dengan host yang jelas yang boleh dibuka dari dialog. */
    fun isSafeDownloadUrl(url: String): Boolean {
        if (!url.startsWith("https://", ignoreCase = true)) return false
        val host = url.removePrefix("https://").removePrefix("HTTPS://")
            .substringBefore('/')
        return host.isNotBlank() && host.contains('.')
    }

    /**
     * Putuskan status dari manifest dan versi terpasang. Angka [localCode]
     * yang menang, bukan nama versi: nama bisa saja salah ketik, sedangkan
     * versionCode wajib monoton naik dan itu yang dipakai sistem pemasangan.
     *
     * Pembaruan tanpa tautan unduhan yang sah tidak pernah wajib: dialog tanpa
     * aksi dan tanpa tombol tutup hanya bisa ditutup dengan memaksa keluar.
     */
    fun decide(localCode: Int, localName: String, info: UpdateInfo?): UpdateStatus = when {
        info == null -> UpdateStatus.Failed("Data pembaruan tidak bisa dibaca.")
        info.versionCode > localCode -> {
            val aman = if (isSafeDownloadUrl(info.downloadUrl)) info
            else info.copy(mandatory = false)
            UpdateStatus.Available(aman, localName)
        }
        else -> UpdateStatus.UpToDate
    }

    /** Perlu memeriksa lagi? [lastCheckMillis] <= 0 berarti belum pernah. */
    fun shouldCheck(lastCheckMillis: Long, nowMillis: Long): Boolean =
        lastCheckMillis <= 0 || nowMillis - lastCheckMillis >= CHECK_INTERVAL_MS

    /**
     * Catatan perubahan siap tampil: baris kosong dibuang, penanda list ("-",
     * "*") distrip, tiap baris dipotong supaya dialog tidak memanjang, dan
     * jumlah baris dibatasi.
     */
    fun bulletLines(notes: String, max: Int = 6, maxCharsPerLine: Int = 160): List<String> =
        notes.lineSequence()
            .map { it.trim().removePrefix("- ").removePrefix("* ").trim() }
            .filter { it.isNotEmpty() }
            .map { if (it.length > maxCharsPerLine) it.take(maxCharsPerLine - 1) + "…" else it }
            .take(max)
            .toList()
}
