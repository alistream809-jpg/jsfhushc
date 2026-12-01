package com.naai.app.overlay

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.naai.app.MainActivity
import com.naai.app.NaAiApp
import com.naai.app.R
import com.naai.app.data.Prefs
import com.naai.app.ui.Str
import kotlin.math.hypot

/**
 * Foreground service that owns the system overlay (TYPE_APPLICATION_OVERLAY) floating button.
 * Requires the SYSTEM_ALERT_WINDOW ("Display over other apps") permission granted by the user.
 */
class FloatingService : Service() {
    companion object {
        const val CHANNEL = "naai_float"
        const val ACTION_STOP = "com.naai.app.STOP_FLOAT"
        @Volatile private var instance: FloatingService? = null

        fun isRunning() = instance != null
        fun start(c: Context) {
            ContextCompat.startForegroundService(c, Intent(c, FloatingService::class.java))
        }
        fun stop(c: Context) {
            c.stopService(Intent(c, FloatingService::class.java))
        }
        /** Re-applies size / opacity / icon / animation / position settings to the live button. */
        fun refresh() { instance?.applyPrefs() }
    }

    private lateinit var prefs: Prefs
    private lateinit var wm: WindowManager
    private var orb: OrbView? = null
    private lateinit var lp: WindowManager.LayoutParams

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = (application as NaAiApp).prefs
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try {
            val ch = NotificationChannel(CHANNEL, Str.t(prefs.lang.value, "g_float"), NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(1, notif(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(1, notif())
            }
        } catch (e: Exception) {
            stopSelf()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            // Honest behaviour: no permission, no overlay.
            prefs.floatOn.value = false
            stopSelf()
            return
        }
        addOrb()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            prefs.floatOn.value = false
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun notif(): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("from_overlay", true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, FloatingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val l = prefs.lang.value
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("NaAi")
            .setContentText(Str.t(l, "notif_text"))
            .setContentIntent(open)
            .addAction(0, Str.t(l, "notif_hide"), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun px(dp: Int) = (dp * resources.displayMetrics.density).toInt()
    private fun sw() = resources.displayMetrics.widthPixels
    private fun sh() = resources.displayMetrics.heightPixels

    private fun addOrb() {
        val size = px(prefs.floatSize.value)
        lp = WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.LEFT
        placeDefaultIfNeeded(size)
        val v = OrbView(this)
        v.contentDescription = "NaAi"
        v.pack = prefs.iconPack.value
        v.speed = prefs.animSpeed.value
        v.alpha = prefs.floatOpacity.value
        v.scaleX = 0f
        v.scaleY = 0f
        v.setOnTouchListener(touch())
        wm.addView(v, lp)
        v.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(OvershootInterpolator()).start()
        orb = v
    }

    private fun placeDefaultIfNeeded(size: Int) {
        if (prefs.floatX.value < 0 || prefs.floatY.value < 0) {
            prefs.floatX.value = sw() - size - px(6)
            prefs.floatY.value = sh() / 3
        }
        lp.x = prefs.floatX.value.coerceIn(0, (sw() - size).coerceAtLeast(0))
        lp.y = prefs.floatY.value.coerceIn(0, (sh() - size).coerceAtLeast(0))
    }

    fun applyPrefs() {
        val v = orb ?: return
        val size = px(prefs.floatSize.value)
        lp.width = size
        lp.height = size
        placeDefaultIfNeeded(size)
        v.pack = prefs.iconPack.value
        v.speed = prefs.animSpeed.value
        v.alpha = prefs.floatOpacity.value
        try { wm.updateViewLayout(v, lp) } catch (ignored: Exception) { }
    }

    private fun touch() = object : View.OnTouchListener {
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        val slop = ViewConfiguration.get(this@FloatingService).scaledTouchSlop
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false
                    v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx
                    val dy = e.rawY - sy
                    if (!moved && hypot(dx, dy) > slop) moved = true
                    if (moved) {
                        lp.x = (ox + dx).toInt().coerceIn(0, (sw() - lp.width).coerceAtLeast(0))
                        lp.y = (oy + dy).toInt().coerceIn(0, (sh() - lp.height).coerceAtLeast(0))
                        try { wm.updateViewLayout(v, lp) } catch (ignored: Exception) { }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    if (moved) snap(v) else openChat()
                }
                MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }
            return true
        }
    }

    private fun snap(v: View) {
        val margin = px(4)
        val target = if (lp.x + lp.width / 2 < sw() / 2) margin else sw() - lp.width - margin
        ValueAnimator.ofInt(lp.x, target).apply {
            duration = 220
            addUpdateListener {
                lp.x = it.animatedValue as Int
                try { wm.updateViewLayout(v, lp) } catch (ignored: Exception) { }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    prefs.floatX.value = lp.x
                    prefs.floatY.value = lp.y
                }
            })
            start()
        }
    }

    private fun openChat() {
        // Allowed from the background because the app holds the overlay permission and shows an overlay window.
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra("from_overlay", true)
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        orb?.post { applyPrefs() }
    }

    override fun onDestroy() {
        orb?.let { try { wm.removeView(it) } catch (ignored: Exception) { } }
        orb = null
        instance = null
        super.onDestroy()
    }
}
