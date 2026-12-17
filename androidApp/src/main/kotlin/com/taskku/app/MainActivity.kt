package com.taskku.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import com.taskku.App
import com.taskku.data.AndroidDatabase
import com.taskku.data.ReminderScheduler
import com.taskku.data.UpdateCenter

class MainActivity : ComponentActivity() {

    /** Callback dialog izin yang sedang berjalan, diisi oleh ReminderScheduler. */
    private var izinCallback: ((Boolean) -> Unit)? = null

    private val mintaIzinNotifikasi =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            izinCallback?.invoke(granted)
            izinCallback = null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Driver SQLite (TaskKu) butuh context — wajib sebelum App() dirender.
        AndroidDatabase.appContext = applicationContext
        // Permintaan izin notifikasi butuh Activity, jadi diserahkan dari sini.
        ReminderScheduler.izinRequester = { callback ->
            val perluDialog = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            if (perluDialog) {
                izinCallback = callback
                mintaIzinNotifikasi.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                callback(ReminderScheduler.isPermissionGranted())
            }
        }
        setContent {
            App()
        }
    }

    override fun onResume() {
        super.onResume()
        // Dua alasan: (1) pengguna baru kembali dari layar izin "pasang aplikasi
        // tidak dikenal", (2) dialog konfirmasi pemasangan tertunda karena
        // Android membatasi startActivity dari background (receiver).
        UpdateCenter.resumePendingInstall()
    }

    override fun onDestroy() {
        // Hindari Activity bocor lewat callback statis.
        ReminderScheduler.izinRequester = null
        super.onDestroy()
    }
}
