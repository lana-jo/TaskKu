package com.taskku.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taskku.data.AppVersion
import com.taskku.data.ReminderScheduler
import com.taskku.data.TaskStats
import com.taskku.data.UpdateCenter
import com.taskku.data.UpdatePlatform
import com.taskku.data.UpdateStatus
import com.taskku.data.UserSession
import com.taskku.theme.LocalTaskKuColors
import com.taskku.theme.TaskKuShapes
import com.taskku.theme.LocalTaskKuText
import com.taskku.ui.DockBar
import com.taskku.ui.OutlineButton
import com.taskku.ui.PrimaryButton
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    tab: String,
    onTabChange: (String) -> Unit,
    darkOverride: Boolean?,
    onDarkOverrideChange: (Boolean?) -> Unit,
    notificationsEnabled: Boolean,
    onNotificationsEnabledChange: (Boolean) -> Unit,
    onLogout: () -> Unit = {},
) {
    val colors = LocalTaskKuColors.current
    val txt = LocalTaskKuText.current
    val scope = rememberCoroutineScope()
    var confirmLogout by remember { mutableStateOf(false) }
    // Status izin notifikasi; diperbarui setelah dialog sistem dijawab.
    // Dicek ulang saat layar dibuka karena di iOS nilai sinkron bisa basi.
    var izinNotif by remember { mutableStateOf(ReminderScheduler.isPermissionGranted()) }
    LaunchedEffect(Unit) {
        ReminderScheduler.checkPermission { granted -> izinNotif = granted }
    }
    val userName = UserSession.userName ?: "Pengguna"
    val initials = userName.split(" ").mapNotNull { it.firstOrNull() }.take(2).joinToString("")
    // Satu lintasan untuk ketiga angka; membaca TaskRepository.tasks di sini
    // membuat layar ikut recompose saat daftar task berubah.
    val stats = TaskStats.snapshot()

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, top = 8.dp, end = 24.dp, bottom = 112.dp),
        ) {
            Text("Profil", style = txt.section.copy(fontSize = 19.sp), color = colors.text)
            Surface(shape = TaskKuShapes.hero, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .background(colors.gradient)
                        .padding(20.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(60.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.18f)),
                    ) {
                        Text(initials, style = txt.section.copy(fontSize = 20.sp), color = Color.White)
                    }
                    Text(userName, style = txt.section.copy(fontSize = 17.sp), color = Color.White)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StatTile("${stats.totalDone}", "SELESAI", Modifier.weight(1f))
                StatTile("${stats.streak}", "HARI STREAK", Modifier.weight(1f))
                StatTile("${stats.focusScore}", "SKOR FOKUS", Modifier.weight(1f))
            }
            Text("Pengaturan", style = txt.section, color = colors.text)
            Surface(shape = TaskKuShapes.card, color = colors.surface, shadowElevation = 4.dp) {
                Column {
                    SettingRow("Notifikasi", Icons.Rounded.Notifications) {
                        Switch(
                            checked = notificationsEnabled,
                            onCheckedChange = onNotificationsEnabledChange,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = colors.primary,
                                checkedThumbColor = Color.White,
                                uncheckedTrackColor = colors.border,
                                uncheckedThumbColor = Color.White,
                            ),
                        )
                    }
                    if (notificationsEnabled) {
                        SettingDivider()
                        // Status jujur per platform: di desktop dan web tidak ada
                        // penjadwal, jadi jangan tampilkan tombol yang bunyinya palsu.
                        SettingRow(
                            label = if (!ReminderScheduler.available) {
                                "Pengingat tidak tersedia di perangkat ini"
                            } else if (izinNotif) {
                                "Izin notifikasi aktif"
                            } else {
                                "Izinkan notifikasi"
                            },
                            icon = Icons.Rounded.Notifications,
                            onClick = if (ReminderScheduler.available && !izinNotif) {
                                {
                                    ReminderScheduler.requestPermission { granted ->
                                        izinNotif = granted
                                    }
                                }
                            } else {
                                null
                            },
                        ) {
                            if (ReminderScheduler.available && !izinNotif) {
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    SettingDivider()
                    SettingRow("Tema Gelap", Icons.Rounded.DarkMode) {
                        Switch(
                            checked = darkOverride == true,
                            onCheckedChange = { onDarkOverrideChange(if (it) true else null) },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = colors.primary,
                                checkedThumbColor = Color.White,
                                uncheckedTrackColor = colors.border,
                                uncheckedThumbColor = Color.White,
                            ),
                        )
                    }
                    SettingDivider()
                    // Belum ada fitur sinkronisasi; baris ini read-only.
                    SettingRow("Sinkronisasi", Icons.Rounded.Tune) {}
                    SettingDivider()
                    // Belum ada kanal bantuan; baris ini read-only.
                    SettingRow("Bantuan & Masukan", Icons.Rounded.MoreVert) {}
                    if (UpdatePlatform.supported) {
                        SettingDivider()
                        val status = UpdateCenter.status
                        SettingRow(
                            label = when (status) {
                                is UpdateStatus.Checking -> "Memeriksa pembaruan…"
                                is UpdateStatus.UpToDate -> "Versi ${AppVersion.name} (terbaru)"
                                is UpdateStatus.Available -> "Pembaruan ${status.info.versionName} tersedia"
                                is UpdateStatus.Failed -> "Cek pembaruan gagal"
                                else -> "Cek pembaruan"
                            },
                            icon = Icons.Rounded.SystemUpdate,
                            // Membuka dialog bila pembaruan sudah diketahui,
                            // memeriksa ulang bila belum.
                            onClick = when (status) {
                                is UpdateStatus.Checking -> null
                                is UpdateStatus.Available -> ({ UpdateCenter.showDialog() })
                                else -> ({ scope.launch { UpdateCenter.check(manual = true) } })
                            },
                        ) {
                            when {
                                status is UpdateStatus.Checking -> CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = colors.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                status is UpdateStatus.Available -> Icon(
                                    Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                else -> Text("v${AppVersion.name}", style = txt.small, color = colors.textMuted)
                            }
                        }
                    }
                }
            }
            OutlineButton(
                label = "Keluar",
                icon = Icons.Rounded.Logout,
                onClick = { confirmLogout = true },
                modifier = Modifier.fillMaxWidth(),
                strokeColor = colors.danger,
                textColor = colors.danger,
            )
        }
        if (confirmLogout) {
            // Scrim + dialog konfirmasi keluar
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.4f))
                    .clickable { confirmLogout = false },
            )
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = colors.surface,
                shadowElevation = 16.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 40.dp)
                    .fillMaxWidth(),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text("Keluar dari TaskKu?", style = txt.section, color = colors.text)
                    Text(
                        "Tugasmu tetap tersimpan di perangkat ini.",
                        style = txt.small,
                        color = colors.textMuted,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlineButton(
                            label = "Batal",
                            onClick = { confirmLogout = false },
                            modifier = Modifier.weight(1f),
                            height = 46.dp,
                        )
                        com.taskku.ui.PrimaryButton(
                            label = "Keluar",
                            onClick = {
                                confirmLogout = false
                                onLogout()
                            },
                            modifier = Modifier.weight(1f),
                            height = 46.dp,
                        )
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
    }
}

@Composable
private fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    val colors = LocalTaskKuColors.current
    val txt = LocalTaskKuText.current
    Surface(shape = TaskKuShapes.card, color = colors.surface, shadowElevation = 4.dp, modifier = modifier) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(vertical = 14.dp).fillMaxWidth(),
        ) {
            Text(value, style = txt.value.copy(fontSize = 19.sp), color = colors.primary)
            Text(label, style = txt.micro.copy(fontSize = 9.sp), color = colors.textMuted)
        }
    }
}

@Composable
private fun SettingRow(
    label: String,
    icon: ImageVector,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit,
) {
    val colors = LocalTaskKuColors.current
    val txt = LocalTaskKuText.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(colors.surface2),
        ) {
            Icon(icon, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(label, style = txt.body, color = colors.text, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun SettingDivider() {
    val colors = LocalTaskKuColors.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(colors.border),
    )
}
