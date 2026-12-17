package com.taskku.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/**
 * Logika pengingat diuji murni: tanpa OS, tanpa jam sistem nyata. Waktu acuan
 * dipatok supaya hasilnya deterministik.
 */
class RemindersTest {

    private val zona = TimeZone.UTC
    private val tugasHari = LocalDate(2026, 11, 28)

    /** 2026-11-28 00:00:00 UTC. */
    private val awalHari = 1_795_824_000_000L

    private fun task(
        id: Int = 7,
        time: String = "09:00",
        date: LocalDate = tugasHari,
        reminder: Boolean = true,
        isDone: Boolean = false,
        title: String = "Rapat sprint",
    ) = Task(
        id = id,
        title = title,
        category = Categories.Pekerjaan,
        priority = Priorities.Tinggi,
        time = time,
        section = "Hari Ini",
        isDone = isDone,
        reminder = reminder,
        date = date,
    )

    @Test
    fun parseTime_validDanTidakValid() {
        assertEquals(9, Reminders.parseTime("09:00")?.hour)
        assertEquals(0, Reminders.parseTime("00:00")?.hour)
        assertEquals(23, Reminders.parseTime("23:59")?.hour)
        assertNull(Reminders.parseTime("24:00"))
        assertNull(Reminders.parseTime("12:60"))
        assertNull(Reminders.parseTime("9"))
        assertNull(Reminders.parseTime("abc"))
        assertNull(Reminders.parseTime(""))
    }

    @Test
    fun trigger_sepuluhMenitSebelumJamTugas() {
        val trigger = Reminders.triggerAtMillis(task(), awalHari, zona)
        // 09:00 - 10 menit = 08:50 UTC.
        assertEquals(awalHari + 8 * 3600_000L + 50 * 60_000L, trigger)
    }

    @Test
    fun trigger_nullBilaPengingatMati() {
        assertNull(Reminders.triggerAtMillis(task(reminder = false), awalHari, zona))
    }

    @Test
    fun trigger_nullBilaSudahSelesai() {
        assertNull(Reminders.triggerAtMillis(task(isDone = true), awalHari, zona))
    }

    @Test
    fun trigger_nullBilaWaktuSudahLewat() {
        // Sekarang 09:05, trigger 08:50 sudah lewat.
        val sekarang = awalHari + 9 * 3600_000L + 5 * 60_000L
        assertNull(Reminders.triggerAtMillis(task(), sekarang, zona))
    }

    @Test
    fun trigger_nullBilaJamTidakValid() {
        assertNull(Reminders.triggerAtMillis(task(time = "99:99"), awalHari, zona))
    }

    @Test
    fun sync_menjadwalkanHanyaYangLayak() {
        val fake = FakeScheduler()
        val daftar = listOf(
            task(id = 1, time = "09:00"),
            task(id = 2, time = "10:00", reminder = false),
            task(id = 3, time = "11:00", isDone = true),
        )
        Reminders.sync(daftar, enabled = true, nowMillis = awalHari, scheduler = fake)
        assertEquals(setOf(1), fake.dijadwalkan.keys)
        assertEquals(setOf(2, 3), fake.dibatalkan.toSet())
        // Yang tidak layak dibatalkan agar sisa jadwal lama hilang.
        assertEquals(2, fake.dibatalkan.size)
    }

    @Test
    fun sync_pengingatDimatikanMembatalkanSemua() {
        val fake = FakeScheduler()
        Reminders.sync(listOf(task()), enabled = false, nowMillis = awalHari, scheduler = fake)
        assertEquals(0, fake.dijadwalkan.size)
        assertEquals(1, fake.batalSemua)
    }

    @Test
    fun sync_platformTanpaDukunganMembatalkanSemua() {
        val fake = FakeScheduler(available = false)
        Reminders.sync(listOf(task()), enabled = true, nowMillis = awalHari, scheduler = fake)
        assertEquals(0, fake.dijadwalkan.size)
        assertEquals(1, fake.batalSemua)
    }

    @Test
    fun syncOne_taskSelesaiMembatalkan() {
        val fake = FakeScheduler()
        Reminders.syncOne(task(isDone = true), enabled = true, nowMillis = awalHari, scheduler = fake)
        assertEquals(listOf(7), fake.dibatalkan)
    }

    @Test
    fun cancelOne_mendelegasikan() {
        val fake = FakeScheduler()
        Reminders.cancelOne(42, fake)
        assertEquals(listOf(42), fake.dibatalkan)
    }

    private class FakeScheduler(override val available: Boolean = true) : ReminderSchedulerContract {
        val dijadwalkan = LinkedHashMap<Int, Long>()
        val dibatalkan = mutableListOf<Int>()
        var batalSemua = 0

        override fun schedule(taskId: Int, title: String, triggerAtMillis: Long) {
            dijadwalkan[taskId] = triggerAtMillis
        }

        override fun cancel(taskId: Int) {
            dibatalkan.add(taskId)
        }

        override fun cancelAll() {
            batalSemua++
        }
    }
}
