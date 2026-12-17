package com.taskku.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Logika pembaruan diuji tanpa jaringan: manifest diparse dari string, dan
 * keputusan versi dihitung dari angka, bukan dari jam sistem.
 */
class UpdatesTest {

    private val manifest = """
        {
          "versionCode": 7,
          "versionName": "1.4.0",
          "notes": "- Statistik mingguan\n- Perbaikan pengingat",
          "downloadUrl": "https://example.com/taskku",
          "publishedAt": "2026-11-20",
          "mandatory": false
        }
    """.trimIndent()

    @Test
    fun parseManifest_membacaSeluruhField() {
        val info = Updates.parseManifest(manifest)
        assertEquals(7, info?.versionCode)
        assertEquals("1.4.0", info?.versionName)
        assertEquals("https://example.com/taskku", info?.downloadUrl)
        assertEquals("2026-11-20", info?.publishedAt)
        assertEquals(false, info?.mandatory)
    }

    @Test
    fun parseManifest_fieldOpsionalBolehHilang() {
        val info = Updates.parseManifest("""{"versionCode":2,"versionName":"1.1.0"}""")
        assertEquals(2, info?.versionCode)
        assertEquals("", info?.notes)
        assertEquals("", info?.downloadUrl)
        assertNull(info?.publishedAt)
        assertEquals(false, info?.mandatory)
    }

    @Test
    fun parseManifest_abaikanFieldTakDikenal() {
        // CI bisa menambah field baru tanpa memecahkan versi lama.
        val info = Updates.parseManifest(
            """{"versionCode":3,"versionName":"1.2.0","futureField":{"a":1}}""",
        )
        assertEquals(3, info?.versionCode)
    }

    @Test
    fun parseManifest_jsonRusakMenjadiNull() {
        assertNull(Updates.parseManifest("bukan json"))
        assertNull(Updates.parseManifest(""))
        assertNull(Updates.parseManifest("""{"versionName":"1.0.0"}"""))
    }

    @Test
    fun parseManifest_tolakVersiTidakMasukAkal() {
        // versionCode 0 tidak mungkin dipakai rilis; lebih baik diabaikan
        // daripada memicu dialog "versi baru" ke semua pengguna.
        assertNull(Updates.parseManifest("""{"versionCode":0,"versionName":"0.0.1"}"""))
        assertNull(Updates.parseManifest("""{"versionCode":5,"versionName":"  "}"""))
    }

    @Test
    fun decide_versiLebihTinggiMenjadiAvailable() {
        val info = Updates.parseManifest(manifest)!!
        val status = Updates.decide(localCode = 6, localName = "1.3.0", info = info)
        val tersedia = assertIs<UpdateStatus.Available>(status)
        assertEquals("1.4.0", tersedia.info.versionName)
        assertEquals("1.3.0", tersedia.currentVersionName)
    }

    @Test
    fun decide_versiSamaAtauLebihBaruMenjadiUpToDate() {
        val info = Updates.parseManifest(manifest)!!
        assertIs<UpdateStatus.UpToDate>(Updates.decide(7, "1.4.0", info))
        assertIs<UpdateStatus.UpToDate>(Updates.decide(8, "1.5.0", info))
    }

    @Test
    fun decide_namaVersiLebihBaruTidakCukup() {
        // versionCode yang menentukan: nama bisa salah ketik, tapi build
        // dengan code lebih tinggi tidak boleh dianggap "sudah terbaru".
        val info = UpdateInfo(versionCode = 2, versionName = "1.0.0")
        assertIs<UpdateStatus.UpToDate>(Updates.decide(5, "9.9.9", info))
        assertIs<UpdateStatus.Available>(Updates.decide(1, "9.9.9", info))
    }

    @Test
    fun decide_manifestNullMenjadiFailed() {
        assertIs<UpdateStatus.Failed>(Updates.decide(1, "1.0.0", null))
    }

    @Test
    fun parseManifest_urlBukanHttpsDibuang() {
        val info = Updates.parseManifest(
            """{"versionCode":9,"versionName":"2.0.0","downloadUrl":"intent://evil","mandatory":true}""",
        )
        // URL berbahaya tidak boleh bertahan di model.
        assertEquals("", info?.downloadUrl)
        // Tanpa URL sah, dialog tidak boleh mengunci pengguna.
        assertEquals(false, info?.mandatory)
    }

    @Test
    fun parseManifest_urlHttpBiasaJugaDibuang() {
        val info = Updates.parseManifest(
            """{"versionCode":9,"versionName":"2.0.0","downloadUrl":"http://example.com/a.apk"}""",
        )
        assertEquals("", info?.downloadUrl)
    }

    @Test
    fun isSafeDownloadUrl_hanyaHttpsDenganHost() {
        assertTrue(Updates.isSafeDownloadUrl("https://github.com/lana-jo/TaskKu/releases/latest"))
        assertFalse(Updates.isSafeDownloadUrl("http://github.com/x"))
        assertFalse(Updates.isSafeDownloadUrl("https://"))
        assertFalse(Updates.isSafeDownloadUrl("https://nodot"))
        assertFalse(Updates.isSafeDownloadUrl("file:///etc/passwd"))
        assertFalse(Updates.isSafeDownloadUrl(""))
    }

    @Test
    fun decide_mandatoryTanpaUrlTidakMengunciPengguna() {
        // mandatory=true dengan URL kosong akan jadi dialog tanpa tombol tutup
        // dan tanpa aksi: itu jebakan, bukan pembaruan wajib.
        val info = UpdateInfo(versionCode = 2, versionName = "2.0.0", mandatory = true, downloadUrl = "")
        val status = assertIs<UpdateStatus.Available>(Updates.decide(1, "1.0.0", info))
        assertEquals(false, status.info.mandatory)
    }

    @Test
    fun shouldCheck_pertamaKaliDanSetelahSehari() {
        assertTrue(Updates.shouldCheck(lastCheckMillis = 0, nowMillis = 1_000_000))
        assertFalse(Updates.shouldCheck(lastCheckMillis = 1_000, nowMillis = 1_000 + 60_000))
        assertTrue(
            Updates.shouldCheck(
                lastCheckMillis = 1_000,
                nowMillis = 1_000 + Updates.CHECK_INTERVAL_MS,
            ),
        )
    }

    @Test
    fun shouldCheck_nilaiKorupNegatifDianggapBelumPernah() {
        // Baris DB yang korup tidak boleh membuat aplikasi berhenti memeriksa.
        assertTrue(Updates.shouldCheck(lastCheckMillis = -1, nowMillis = 1_000))
    }

    @Test
    fun shouldCheck_jamMundurTidakMemeriksaTerusMenerus() {
        // Jam perangkat mundur membuat selisih negatif; itu tidak boleh
        // dianggap "sudah lewat sehari" dan memicu request berulang.
        assertFalse(Updates.shouldCheck(lastCheckMillis = 10_000, nowMillis = 5_000))
    }

    @Test
    fun bulletLines_membersihkanPenandaDanMembatasi() {
        val poin = Updates.bulletLines(
            "\n- Satu\n* Dua\n\n  Tiga  \n- Empat\n- Lima\n- Enam\n- Tujuh\n",
            max = 4,
        )
        assertEquals(listOf("Satu", "Dua", "Tiga", "Empat"), poin)
    }
}
