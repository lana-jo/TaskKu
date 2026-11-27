package com.taskku.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taskku.data.Categories
import com.taskku.data.Task
import com.taskku.data.TaskRepository
import com.taskku.data.TaskStats
import com.taskku.data.minusMonths
import com.taskku.data.monthShortId
import com.taskku.data.plusMonths
import com.taskku.data.startOfWeek
import com.taskku.data.today
import com.taskku.data.weekdayIndex
import com.taskku.data.weekdayShortId
import com.taskku.theme.LocalTaskKuColors
import com.taskku.theme.TaskKuShapes
import com.taskku.theme.LocalTaskKuText
import com.taskku.ui.DockBar
import com.taskku.ui.FabButton
import com.taskku.ui.MicroLabel
import com.taskku.ui.Ring
import com.taskku.ui.TaskKuChip
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

// Rentang grafik aktivitas; label dipakai chip, title dipakai judul kartu.
private enum class Rentang(val label: String, val title: String) {
    HARIAN("Harian", "Aktivitas 7 Hari"),
    MINGGUAN("Mingguan", "Aktivitas 4 Minggu"),
    BULANAN("Bulanan", "Aktivitas 6 Bulan"),
}

// Hasil olahan grafik: label tiap batang, nilai, dan indeks batang yang disorot.
private data class ActivityBars(val labels: List<String>, val values: List<Int>, val highlight: Int)

// Dihitung ulang setiap recomposition agar perubahan task langsung terlihat.
private fun activityBars(rentang: Rentang, todayDate: LocalDate, tasks: List<Task>): ActivityBars =
    when (rentang) {
        // Harian: Senin..Minggu pada minggu berjalan.
        Rentang.HARIAN -> {
            val weekStart = todayDate.startOfWeek()
            val days = (0..6).map { weekStart.plus(DatePeriod(days = it)) }
            ActivityBars(
                labels = days.map { weekdayShortId(it.dayOfWeek) },
                values = days.map { day -> tasks.count { it.date == day } },
                highlight = todayDate.weekdayIndex(),
            )
        }
        // Mingguan: 4 minggu terakhir, minggu berjalan di batang terakhir.
        Rentang.MINGGUAN -> {
            val currentWeekStart = todayDate.startOfWeek()
            val starts = (3 downTo 0).map { back -> currentWeekStart.minus(DatePeriod(days = back * 7)) }
            ActivityBars(
                labels = starts.indices.map { "M${it + 1}" },
                values = starts.map { start ->
                    val end = start.plus(DatePeriod(days = 7))
                    tasks.count { it.date >= start && it.date < end }
                },
                highlight = starts.lastIndex,
            )
        }
        // Bulanan: 6 bulan terakhir, bulan berjalan di batang terakhir.
        Rentang.BULANAN -> {
            val firstOfMonth = LocalDate(todayDate.year, todayDate.month, 1)
            val starts = (5 downTo 0).map { back -> firstOfMonth.minusMonths(back) }
            ActivityBars(
                labels = starts.map { monthShortId(it.month).take(3) },
                values = starts.map { start ->
                    val end = start.plusMonths(1)
                    tasks.count { it.date >= start && it.date < end }
                },
                highlight = starts.lastIndex,
            )
        }
    }

@Composable
fun StatisticsScreen(
    tab: String,
    onTabChange: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val colors = LocalTaskKuColors.current
    val txt = LocalTaskKuText.current
    val todayDate = remember { today() }
    // Rentang aktif untuk grafik aktivitas dan angka ringkasannya.
    // rememberSaveable: pilihan bertahan saat rotasi/konfigurasi berubah.
    var rentangNama by rememberSaveable { mutableStateOf(Rentang.HARIAN.name) }
    val rentang = Rentang.entries.firstOrNull { it.name == rentangNama } ?: Rentang.HARIAN
    // Tanpa remember: daftar task berubah harus langsung terlihat di grafik.
    val bars = activityBars(rentang, todayDate, TaskRepository.tasks)
    val totalRange = bars.values.sum()
    val todayTasks = TaskRepository.tasks.filter { it.date == todayDate }
    val doneToday = TaskStats.todayDone(TaskRepository.tasks, todayDate)
    val pct = if (todayTasks.isEmpty()) 0 else (doneToday * 100 / todayTasks.size)
    val byCategory = Categories.all.map { cat -> cat to TaskRepository.tasks.count { it.category.label == cat.label } }
    val maxCategory = byCategory.maxOf { it.second }.coerceAtLeast(1)

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, top = 8.dp, end = 24.dp, bottom = 112.dp),
        ) {
            Text("Statistik", style = txt.section.copy(fontSize = 19.sp), color = colors.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Rentang.entries.forEach { opsi ->
                    TaskKuChip(
                        label = opsi.label,
                        selected = rentang == opsi,
                        onClick = { rentangNama = opsi.name },
                    )
                }
            }
            Surface2 {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                    Ring(pct, 92.dp, labelSize = 15.sp)
                    Spacer(Modifier.width(18.dp))
                    Column {
                        MicroLabel("Progres hari ini")
                        Spacer(Modifier.height(5.dp))
                        Text("$doneToday dari ${todayTasks.size} tugas", style = txt.section.copy(fontSize = 17.sp), color = colors.text)
                        Spacer(Modifier.height(3.dp))
                        // "Kemarin" harus benar-benar kemarin; menghitung dari
                        // indeks minggu membuat hari Senin menampilkan hari ini.
                        val prevDay = todayDate.minus(DatePeriod(days = 1))
                        val prevDone = TaskRepository.tasks.count { it.date == prevDay && it.isDone }
                        Text(
                            "Kemarin: $prevDone selesai",
                            style = txt.small.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.success,
                        )
                    }
                }
            }
            Surface2 {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(rentang.title, style = txt.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.text, modifier = Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.primarySoft)
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                        ) {
                            Text("$totalRange tugas", style = txt.small.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = colors.primary)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().height(118.dp), verticalAlignment = Alignment.Bottom) {
                        // Skala relatif terhadap batang tertinggi agar rentang
                        // mingguan/bulanan tidak menumpuk di plafon yang sama.
                        val nilaiMaks = bars.values.maxOrNull() ?: 0
                        bars.values.forEachIndexed { index, value ->
                            val tinggi = if (nilaiMaks == 0) 0.dp else (value.toFloat() / nilaiMaks * 118f).dp
                            Box(contentAlignment = Alignment.BottomCenter, modifier = Modifier.weight(1f).height(118.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(tinggi)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (index == bars.highlight) colors.primary else colors.primarySoft),
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        bars.labels.forEachIndexed { index, label ->
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Text(
                                    label,
                                    style = txt.micro.copy(fontSize = 9.sp, letterSpacing = 0.4.sp),
                                    color = if (index == bars.highlight) colors.primary else colors.textMuted,
                                )
                            }
                        }
                    }
                }
            }
            Surface2 {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Berdasarkan Kategori", style = txt.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.text, modifier = Modifier.weight(1f))
                    Text("Bulan ini", style = txt.small.copy(fontSize = 11.sp), color = colors.textMuted)
                    }
                    byCategory.forEach { (cat, count) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
                            Box(Modifier.size(9.dp).clip(CircleShape).background(cat.color))
                            Text(cat.label, style = txt.body.copy(fontSize = 13.5.sp), color = colors.text)
                            Spacer(Modifier.weight(1f))
                            Box(
                                modifier = Modifier
                                    .width(72.dp)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(colors.surface2),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(count.toFloat() / maxCategory)
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(cat.color),
                                )
                            }
                            Text("$count", style = txt.small.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = colors.textMuted)
                        }
                    }
                }
            }
        }
        DockBar(
            active = tab,
            onSelect = onTabChange,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        )
        FabButton(
            onClick = onAdd,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 90.dp),
        )
    }
}

@Composable
private fun Surface2(content: @Composable () -> Unit) {
    val colors = LocalTaskKuColors.current
    androidx.compose.material3.Surface(shape = TaskKuShapes.card, color = colors.surface, shadowElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
        content()
    }
}
