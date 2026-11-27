package com.taskku.data

import kotlin.math.roundToInt
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/**
 * Statistik turunan dari daftar task: streak harian, jumlah selesai,
 * dan skor fokus. Inti fungsinya murni (menerima `tasks`), sehingga bisa
 * diuji tanpa menyentuh [TaskRepository]; [streak] dan [snapshot] punya
 * overload yang membaca [TaskRepository.tasks] untuk dipakai dari UI.
 */
object TaskStats {

    /**
     * Streak: hari beruntun (berakhir hari ini atau kemarin) dengan minimal
     * satu task selesai. Hari ini yang belum selesai tidak memutus streak;
     * satu hari kosong sebelumnya menghentikan hitungan. Task masa depan
     * tidak bisa memperpanjang streak karena hitungan berjalan mundur.
     */
    fun streak(tasks: List<Task>, today: LocalDate = today()): Int {
        val doneDays = HashSet<LocalDate>()
        for (task in tasks) {
            if (task.isDone) doneDays.add(task.date)
        }
        return streakOfDays(doneDays, today)
    }

    fun streak(today: LocalDate = today()): Int = streak(TaskRepository.tasks, today)

    /** Jumlah task selesai (semua tanggal). */
    fun totalDone(tasks: List<Task>): Int = tasks.count { it.isDone }

    /** Jumlah task yang jatuh pada [today] dan sudah selesai. */
    fun todayDone(tasks: List<Task>, today: LocalDate = today()): Int =
        tasks.count { it.date == today && it.isDone }

    /**
     * Skor fokus 0–100: proporsi task selesai hari ini dan proporsi task
     * selesai keseluruhan, bobot setara (masing-masing 50%). Bila hari ini
     * tidak punya task sama sekali, skor memakai proporsi keseluruhan saja
     * (tidak dihukum karena hari libur); daftar kosong bernilai 0.
     */
    fun focusScore(tasks: List<Task>, today: LocalDate = today()): Int {
        if (tasks.isEmpty()) return 0
        var done = 0
        var todayTotal = 0
        var todayDone = 0
        for (task in tasks) {
            if (task.isDone) done++
            if (task.date == today) {
                todayTotal++
                if (task.isDone) todayDone++
            }
        }
        return focusScoreOf(done, tasks.size, todayDone, todayTotal)
    }

    /**
     * Ketiga angka sekaligus dalam satu lintasan, dipakai satu layar
     * (Profil) agar tidak melakukan tiga kali iterasi atas daftar yang sama.
     */
    fun snapshot(tasks: List<Task> = TaskRepository.tasks, today: LocalDate = today()): TaskStatsSnapshot {
        var done = 0
        var todayTotal = 0
        var todayDone = 0
        val doneDays = HashSet<LocalDate>()
        for (task in tasks) {
            if (task.isDone) {
                done++
                doneDays.add(task.date)
            }
            if (task.date == today) {
                todayTotal++
                if (task.isDone) todayDone++
            }
        }
        return TaskStatsSnapshot(
            totalDone = done,
            streak = streakOfDays(doneDays, today),
            focusScore = focusScoreOf(done, tasks.size, todayDone, todayTotal),
        )
    }

    private fun streakOfDays(doneDays: Set<LocalDate>, today: LocalDate): Int {
        if (doneDays.isEmpty()) return 0
        // Mulai dari hari ini; bila hari ini belum ada yang selesai,
        // streak masih dihitung dari kemarin (belum putus).
        var cursor = if (today in doneDays) today else today.plus(DatePeriod(days = -1))
        if (cursor !in doneDays) return 0
        var streak = 0
        while (cursor in doneDays) {
            streak++
            cursor = cursor.plus(DatePeriod(days = -1))
        }
        return streak
    }

    private fun focusScoreOf(done: Int, total: Int, todayDone: Int, todayTotal: Int): Int {
        if (total == 0) return 0
        val overallRatio = done.toDouble() / total
        // Hari tanpa task: pakai proporsi keseluruhan, jangan dihukum.
        if (todayTotal == 0) return (overallRatio * 100).roundToInt()
        val todayRatio = todayDone.toDouble() / todayTotal
        return ((todayRatio * 0.5 + overallRatio * 0.5) * 100).roundToInt()
    }
}

data class TaskStatsSnapshot(
    val totalDone: Int,
    val streak: Int,
    val focusScore: Int,
)
