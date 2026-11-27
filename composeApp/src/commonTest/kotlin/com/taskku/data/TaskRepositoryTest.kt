package com.taskku.data

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/**
 * Test repository in-memory (platform tanpa driver — sama seperti jalur wasmJs).
 * Menguji logika CRUD, id berurutan, toggle, dan subtask.
 */
class TaskRepositoryTest {

    @Test
    fun tambahTask_mendapatIdBerurutan() {
        val before = TaskRepository.tasks.size
        TaskRepository.add(
            Task(
                id = 0,
                title = "Tugas uji",
                category = Categories.Pekerjaan,
                priority = Priorities.Sedang,
                time = "12:00",
                section = "Hari Ini",
            ),
        )
        val added = TaskRepository.tasks.last()
        assertEquals(before + 1, TaskRepository.tasks.size)
        assertTrue(added.id > 0, "id harus positif, dapat ${added.id}")
    }

    @Test
    fun toggleDone_membalikStatus() {
        val added = TaskRepository.add(
            Task(
                id = 0,
                title = "Toggle test",
                category = Categories.Pribadi,
                priority = Priorities.Rendah,
                time = "13:00",
                section = "Besok",
            ),
        )
        // add() mengembalikan Unit; ambil dari daftar
        val id = TaskRepository.tasks.last().id
        val awal = TaskRepository.byId(id)!!.isDone
        TaskRepository.toggleDone(id)
        assertEquals(!awal, TaskRepository.byId(id)!!.isDone)
        TaskRepository.toggleDone(id)
        assertEquals(awal, TaskRepository.byId(id)!!.isDone)
    }

    @Test
    fun hapusTask_menghilang() {
        TaskRepository.add(
            Task(
                id = 0,
                title = "Akan dihapus",
                category = Categories.Belanja,
                priority = Priorities.Tinggi,
                time = "14:00",
                section = "Hari Ini",
            ),
        )
        val id = TaskRepository.tasks.last().id
        TaskRepository.delete(id)
        assertNull(TaskRepository.byId(id))
    }

    @Test
    fun toggleSubtask_berfungsi() {
        TaskRepository.add(
            Task(
                id = 0,
                title = "Dengan subtask",
                category = Categories.Pekerjaan,
                priority = Priorities.Sedang,
                time = "15:00",
                section = "Hari Ini",
                subtasks = listOf(Subtask("Langkah A"), Subtask("Langkah B")),
            ),
        )
        val id = TaskRepository.tasks.last().id
        TaskRepository.toggleSubtask(id, 0)
        assertTrue(TaskRepository.byId(id)!!.subtasks[0].isDone)
        assertTrue(!TaskRepository.byId(id)!!.subtasks[1].isDone)
    }

    @Test
    fun kategoriAdd_dedupNama() {
        val jumlahSebelum = Categories.all.size
        val existing = Categories.add("pekerjaan", Color.Red) // beda kapital
        assertEquals(jumlahSebelum, Categories.all.size, "kategori duplikat tidak boleh menambah")
        assertEquals("Pekerjaan", existing.label)
    }

    @Test
    fun byId_tidakAda_null() {
        assertNull(TaskRepository.byId(Int.MAX_VALUE))
    }

    @Test
    fun update_mengubahJudul() {
        TaskRepository.add(
            Task(
                id = 0,
                title = "Judul lama",
                category = Categories.Pribadi,
                priority = Priorities.Rendah,
                time = "16:00",
                section = "Besok",
            ),
        )
        val task = TaskRepository.tasks.last()
        TaskRepository.update(task.copy(title = "Judul baru"))
        assertEquals("Judul baru", assertNotNull(TaskRepository.byId(task.id)).title)
    }
}

class TaskSearchTest {

    private fun task(
        title: String,
        category: Category = Categories.Pekerjaan,
        priority: Priority = Priorities.Sedang,
        time: String = "08:00",
        date: LocalDate = LocalDate(2026, 11, 13),
    ) = Task(
        id = 0, title = title, category = category, priority = priority,
        time = time, section = "Hari Ini", date = date,
    )

    @Test
    fun pencarian_caseInsensitive() {
        val hasil = listOf(task("Rapat sprint"), task("Belanja")).search("rapat", null, TaskSort.Tanggal)
        assertEquals(1, hasil.size)
        assertEquals("Rapat sprint", hasil[0].title)
    }

    @Test
    fun filterKategori_hanyaKategoriTersebut() {
        val hasil = listOf(task("A", category = Categories.Pribadi), task("B")).search("", "Pribadi", TaskSort.Tanggal)
        assertEquals(listOf("A"), hasil.map { it.title })
    }

    @Test
    fun urutTanggal_laluWaktu() {
        val hasil = listOf(
            task("B", time = "09:00", date = LocalDate(2026, 11, 13)),
            task("A", time = "07:00", date = LocalDate(2026, 11, 14)),
            task("C", time = "06:00", date = LocalDate(2026, 11, 13)),
        ).search("", null, TaskSort.Tanggal)
        assertEquals(listOf("C", "B", "A"), hasil.map { it.title })
    }

    @Test
    fun urutPrioritas_tinggiDulu() {
        val hasil = listOf(
            task("Rendah", priority = Priorities.Rendah),
            task("Tinggi", priority = Priorities.Tinggi),
            task("Sedang", priority = Priorities.Sedang),
        ).search("", null, TaskSort.Prioritas)
        assertEquals(listOf("Tinggi", "Sedang", "Rendah"), hasil.map { it.title })
    }

    @Test
    fun urutJudul_abjad() {
        val hasil = listOf(task("cincau"), task("bakso"), task("Apel")).search("", null, TaskSort.Judul)
        assertEquals(listOf("Apel", "bakso", "cincau"), hasil.map { it.title })
    }
}

/**
 * Statistik murni: semua fungsi menerima daftar task sendiri, jadi test ini
 * tidak menyentuh TaskRepository (tidak ada state global yang perlu dibersihkan).
 * Tanggal acuan dipatok (2026-11-14), bukan `today()`, supaya hasilnya stabil.
 */
class TaskStatsTest {

    private val hariIni = LocalDate(2026, 11, 14)

    private fun task(date: LocalDate, isDone: Boolean) = Task(
        id = 0,
        title = "T",
        category = Categories.Pekerjaan,
        priority = Priorities.Sedang,
        time = "08:00",
        section = "Hari Ini",
        isDone = isDone,
        date = date,
    )

    private fun tanggal(minusDays: Int) = hariIni.plus(DatePeriod(days = -minusDays))

    @Test
    fun streak_hariBeruntunSampaiHariIni() {
        val tasks = listOf(
            task(hariIni, isDone = true),
            task(tanggal(1), isDone = true),
            task(tanggal(2), isDone = true),
        )
        assertEquals(3, TaskStats.streak(tasks, hariIni))
    }

    @Test
    fun streak_hariIniBelumSelesaiTidakMemutus() {
        // Kemarin & 2 hari lalu selesai, hari ini belum → streak 2 (belum putus).
        val tasks = listOf(
            task(hariIni, isDone = false),
            task(tanggal(1), isDone = true),
            task(tanggal(2), isDone = true),
        )
        assertEquals(2, TaskStats.streak(tasks, hariIni))
    }

    @Test
    fun streak_berhentiBilaAdaGap() {
        // Selesai hari ini dan 2 hari lalu, kemarin kosong → streak 1.
        val tasks = listOf(
            task(hariIni, isDone = true),
            task(tanggal(1), isDone = false),
            task(tanggal(2), isDone = true),
        )
        assertEquals(1, TaskStats.streak(tasks, hariIni))
    }

    @Test
    fun streak_nolBilaKemarinDanHariIniKosong() {
        val tasks = listOf(task(tanggal(2), isDone = true))
        assertEquals(0, TaskStats.streak(tasks, hariIni))
    }

    @Test
    fun streak_nolTanpaTaskSelesai() {
        val tasks = listOf(task(hariIni, isDone = false), task(tanggal(1), isDone = false))
        assertEquals(0, TaskStats.streak(tasks, hariIni))
        assertEquals(0, TaskStats.streak(emptyList(), hariIni))
    }

    @Test
    fun streak_abaikanTaskMasaDepan() {
        // Task bertanggal besok tidak boleh menambah streak.
        val tasks = listOf(
            task(hariIni.plus(DatePeriod(days = 1)), isDone = true),
            task(hariIni, isDone = true),
        )
        assertEquals(1, TaskStats.streak(tasks, hariIni))
    }

    @Test
    fun streak_lintasBatasBulan() {
        // 1 Des 2026 mundur ke 30 Nov 2026.
        val acuan = LocalDate(2026, 12, 1)
        val tasks = listOf(
            task(acuan, isDone = true),
            task(acuan.plus(DatePeriod(days = -1)), isDone = true),
        )
        assertEquals(2, TaskStats.streak(tasks, acuan))
    }

    @Test
    fun totalDanHariIniSelesai() {
        val tasks = listOf(
            task(hariIni, isDone = true),
            task(hariIni, isDone = false),
            task(tanggal(3), isDone = true),
        )
        assertEquals(2, TaskStats.totalDone(tasks))
        assertEquals(1, TaskStats.todayDone(tasks, hariIni))
    }

    @Test
    fun skorFokus_nilaiPasti() {
        // Hari ini 1 dari 2 selesai (0.5), keseluruhan 2 dari 4 (0.5) → 50.
        val tasks = listOf(
            task(hariIni, isDone = true),
            task(hariIni, isDone = false),
            task(tanggal(1), isDone = true),
            task(tanggal(1), isDone = false),
        )
        assertEquals(50, TaskStats.focusScore(tasks, hariIni))
    }

    @Test
    fun skorFokus_semuaSelesaiSeratus() {
        val tasks = listOf(task(hariIni, isDone = true), task(tanggal(1), isDone = true))
        assertEquals(100, TaskStats.focusScore(tasks, hariIni))
    }

    @Test
    fun skorFokus_kosongNol() {
        assertEquals(0, TaskStats.focusScore(emptyList(), hariIni))
    }

    @Test
    fun skorFokus_tanpaTaskHariIniTidakDihukum() {
        // Tidak ada task hari ini; semua 2 task lama selesai → skor 100,
        // bukan 50 (hari tanpa task memakai proporsi keseluruhan).
        val tasks = listOf(task(tanggal(1), isDone = true), task(tanggal(2), isDone = true))
        assertEquals(100, TaskStats.focusScore(tasks, hariIni))
        assertEquals(100, TaskStats.snapshot(tasks, hariIni).focusScore)
    }

    @Test
    fun snapshot_konsistenDenganFungsiTerpisah() {
        val tasks = listOf(
            task(hariIni, isDone = true),
            task(hariIni, isDone = false),
            task(tanggal(1), isDone = true),
            task(tanggal(2), isDone = true),
        )
        val snap = TaskStats.snapshot(tasks, hariIni)
        assertEquals(TaskStats.totalDone(tasks), snap.totalDone)
        assertEquals(TaskStats.streak(tasks, hariIni), snap.streak)
        assertEquals(TaskStats.focusScore(tasks, hariIni), snap.focusScore)
        assertEquals(3, snap.streak)
    }
}

/**
 * Regresi `plusMonths`: sebelumnya `total % 12` negatif membuat
 * `Month.entries[-5]` melempar IndexOutOfBounds setiap Januari, dan tahun
 * tidak pernah mundur karena `-5 / 12 == 0`.
 */
class DatesTest {

    @Test
    fun minusMonths_lintasTahunKeBelakang() {
        assertEquals(LocalDate(2025, 12, 1), LocalDate(2026, 1, 1).minusMonths(1))
        assertEquals(LocalDate(2025, 8, 1), LocalDate(2026, 1, 1).minusMonths(5))
    }

    @Test
    fun minusMonths_banyakBulan() {
        assertEquals(LocalDate(2025, 1, 1), LocalDate(2026, 1, 1).minusMonths(12))
        assertEquals(LocalDate(2024, 11, 1), LocalDate(2026, 1, 1).minusMonths(14))
    }

    @Test
    fun plusMonths_majuDanMundur() {
        assertEquals(LocalDate(2026, 3, 15), LocalDate(2026, 1, 15).plusMonths(2))
        assertEquals(LocalDate(2026, 6, 1), LocalDate(2025, 12, 1).plusMonths(6))
    }

    @Test
    fun plusMonths_klipAkhirBulan() {
        // 31 Jan + 1 bulan = 28 Feb (2026 bukan kabisat), bukan 31 Feb.
        assertEquals(LocalDate(2026, 2, 28), LocalDate(2026, 1, 31).plusMonths(1))
        assertEquals(LocalDate(2026, 2, 28), LocalDate(2026, 3, 31).minusMonths(1))
    }

    @Test
    fun plusMonths_nolTidakBerubah() {
        val d = LocalDate(2026, 11, 14)
        assertEquals(d, d.plusMonths(0))
    }
}
