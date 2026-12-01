package com.naai.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.naai.app.data.AppDb
import com.naai.app.data.Prefs
import com.naai.app.overlay.FloatingService
import com.naai.app.ui.Str
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class NaAiApp : Application() {
    lateinit var prefs: Prefs
    lateinit var db: AppDb

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        db = AppDb.get(this)
        PDFBoxResourceLoader.init(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(FloatingService.CHANNEL, Str.t(prefs.lang.value, "g_float"), NotificationManager.IMPORTANCE_LOW)
        )
    }
}
