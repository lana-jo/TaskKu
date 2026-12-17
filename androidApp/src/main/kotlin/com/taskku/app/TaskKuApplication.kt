package com.taskku.app

import android.app.Application
import com.taskku.data.AndroidDatabase

/**
 * Dipasang di manifest, sehingga [AndroidDatabase.appContext] sudah terisi
 * sebelum komponen apa pun berjalan.
 *
 * Ini wajib: ReminderReceiver dijalankan sistem saat aplikasi sedang tidak
 * hidup (mis. alarm berbunyi), dan pada jalur itu MainActivity.onCreate tidak
 * pernah dipanggil. Tanpa Application, receiver melihat context null dan
 * pengingat tidak pernah muncul, tepat pada skenario yang dijanjikan.
 */
class TaskKuApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidDatabase.appContext = applicationContext
    }
}
