package com.taskku.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.taskku.data.InstallState
import com.taskku.data.UpdateInfo
import com.taskku.data.UpdateStatus
import com.taskku.data.Updates
import com.taskku.theme.LocalTaskKuColors
import com.taskku.theme.LocalTaskKuText

/**
 * Dialog "ada versi baru". Hanya ditampilkan saat [UpdateCenter] menemukan
 * manifest dengan versionCode lebih tinggi dari yang terpasang.
 *
 * Di Android, APK diunduh dan dipasang di dalam aplikasi ([InstallSection]
 * menampilkan progres dan pesan gagalnya); platform lain membuka halaman
 * unduhan di browser. Pemasangan selalu berakhir di dialog konfirmasi Android,
 * karena itulah batas yang diberikan OS.
 *
 * Memakai [Dialog] Compose, bukan Box overlay: tombol Back Android dan klik di
 * luar dialog ditangani oleh framework, dan konten di belakangnya tidak bisa
 * menerima sentuhan.
 */
@Composable
fun UpdateDialog(
    status: UpdateStatus,
    currentVersionName: String,
    installState: InstallState,
    canInstallInApp: Boolean,
    canInstall: Boolean,
    onInstall: () -> Unit,
    onPermission: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
) {
    val info = (status as? UpdateStatus.Available)?.info ?: return
    val colors = LocalTaskKuColors.current
    val txt = LocalTaskKuText.current
    val poin = Updates.bulletLines(info.notes)

    Dialog(
        onDismissRequest = { if (!info.mandatory) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = colors.surface,
            shadowElevation = 20.dp,
            modifier = Modifier
                .padding(horizontal = 28.dp)
                .fillMaxWidth(),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(22.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(colors.primarySoft),
                    ) {
                        Icon(
                            Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    Column {
                        Text("Versi baru tersedia", style = txt.section, color = colors.text)
                        Text(
                            "$currentVersionName → ${info.versionName}",
                            style = txt.small,
                            color = colors.textMuted,
                        )
                    }
                }

                if (poin.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        poin.forEach { baris ->
                            Row {
                                Text("•", style = txt.body, color = colors.primary)
                                Spacer(Modifier.size(8.dp))
                                Text(baris, style = txt.body, color = colors.text)
                            }
                        }
                    }
                } else {
                    Text(
                        "Versi terbaru TaskKu sudah bisa dipasang.",
                        style = txt.body,
                        color = colors.textMuted,
                    )
                }

                if (info.publishedAt != null) {
                    Text(
                        "Dirilis ${info.publishedAt.substringBefore('T')}",
                        style = txt.small,
                        color = colors.textMuted,
                    )
                }

                Spacer(Modifier.height(2.dp))
                InstallSection(
                    info = info,
                    state = installState,
                    canInstallInApp = canInstallInApp,
                    canInstall = canInstall,
                    onInstall = onInstall,
                    onPermission = onPermission,
                    onCancel = onCancel,
                    onDownload = onDownload,
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

/**
 * Bagian aksi dialog, dipisah karena cabangnya banyak: unduh di dalam app,
 * minta izin pemasangan, progres, gagal, atau (platform tanpa pemasangan)
 * membuka halaman unduhan.
 */
@Composable
private fun InstallSection(
    info: UpdateInfo,
    state: InstallState,
    canInstallInApp: Boolean,
    canInstall: Boolean,
    onInstall: () -> Unit,
    onPermission: () -> Unit,
    onCancel: () -> Unit,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalTaskKuColors.current
    val txt = LocalTaskKuText.current
    val bisaTutup = !info.mandatory || info.downloadUrl.isBlank()

    when {
        // Progres: tombol aksi diganti status, plus Batal selama masih mengunduh.
        state is InstallState.Downloading || state is InstallState.Verifying -> {
            val persen = (state as? InstallState.Downloading)?.percent
            if (persen != null) {
                LinearProgressIndicator(
                    progress = { persen / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.primary,
                    trackColor = colors.surface2,
                )
                Text(
                    "Mengunduh… $persen%",
                    style = txt.small,
                    color = colors.textMuted,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.primary,
                    trackColor = colors.surface2,
                )
                Text("Mengunduh…", style = txt.small, color = colors.textMuted)
            }
            if (state is InstallState.Verifying) {
                Text("Memeriksa paket…", style = txt.small, color = colors.textMuted)
            } else {
                OutlineButton(
                    label = "Batal",
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth(),
                    height = 46.dp,
                )
            }
        }

        state is InstallState.AwaitingUser -> {
            Text(
                "Selesaikan pemasangan di dialog Android.",
                style = txt.body,
                color = colors.text,
            )
            // Selalu ada jalan keluar: kalau dialog sistem tidak muncul (mis.
            // proses aplikasi sempat dibunuh), pengguna tidak terjebak.
            OutlineButton(
                label = "Batal",
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
                height = 46.dp,
            )
        }

        state is InstallState.Installed -> {
            Text(
                "Pembaruan terpasang. Buka ulang TaskKu untuk memakai versi baru.",
                style = txt.body,
                color = colors.success,
            )
            PrimaryButton(
                label = "Tutup",
                modifier = Modifier.fillMaxWidth(),
                height = 48.dp,
                onClick = onDismiss,
            )
        }

        // Gagal: pesan spesifik + tombol coba lagi, jangan hanya diam.
        state is InstallState.Failed -> {
            Text(state.message, style = txt.body, color = colors.danger)
            if (info.downloadUrl.isNotBlank()) {
                PrimaryButton(
                    label = "Coba lagi",
                    modifier = Modifier.fillMaxWidth(),
                    height = 48.dp,
                    onClick = if (canInstall) onInstall else onPermission,
                )
            }
            if (bisaTutup) {
                OutlineButton(
                    label = "Nanti",
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    height = 46.dp,
                )
            }
        }

        // Belum mulai.
        else -> {
            if (info.downloadUrl.isNotBlank()) {
                PrimaryButton(
                    label = when {
                        canInstallInApp && !canInstall -> "Izinkan & pasang"
                        canInstallInApp -> "Unduh & pasang"
                        else -> "Unduh pembaruan"
                    },
                    modifier = Modifier.fillMaxWidth(),
                    height = 48.dp,
                    onClick = when {
                        !canInstallInApp -> onDownload
                        !canInstall -> onPermission
                        else -> onInstall
                    },
                )
            }
            if (bisaTutup) {
                OutlineButton(
                    label = "Nanti",
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    height = 46.dp,
                )
            }
        }
    }
}
