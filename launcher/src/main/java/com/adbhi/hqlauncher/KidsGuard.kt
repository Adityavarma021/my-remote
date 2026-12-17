package com.adbhi.hqlauncher

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process

/**
 * Runs while kids mode is on. Every few seconds it counts TV time, and if time is up
 * (or it's bedtime) or a blocked app is open, it brings the launcher back to the front.
 * It needs two one-time grants from the install script: usage access and "display over other apps".
 */
class KidsGuard : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var lastTick = 0L

    private val tick = object : Runnable {
        override fun run() {
            check()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(applicationContext)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Kids mode", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, CH)
            .setContentTitle("Kids mode is on")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        lastTick = System.currentTimeMillis()
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    private fun check() {
        if (!Store.kidsActive) { stopSelf(); return }
        val now = System.currentTimeMillis()
        val elapsed = ((now - lastTick) / 1000).toInt().coerceIn(0, 30)
        lastTick = now
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isInteractive) return
        Store.addUsage(elapsed)

        val fg = foregroundApp(this) ?: return
        if (fg == packageName || fg in ALWAYS_OK) return
        if (Store.isLocked() || fg !in Store.kidsApps) bringHome()
    }

    private fun bringHome() {
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try { startActivity(i) } catch (e: Throwable) { }
    }

    companion object {
        private const val CH = "kids"
        private const val TICK_MS = 4000L
        private val ALWAYS_OK = setOf("com.android.systemui", "android")

        fun start(ctx: Context) {
            val i = Intent(ctx, KidsGuard::class.java)
            try { ctx.startForegroundService(i) } catch (e: Throwable) { }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, KidsGuard::class.java))
        }

        fun hasUsageAccess(ctx: Context): Boolean {
            val ops = ctx.getSystemService(AppOpsManager::class.java)
            @Suppress("DEPRECATION")
            val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
            return mode == AppOpsManager.MODE_ALLOWED
        }

        /** The app on screen right now, from the last "moved to front" event. */
        private var lastFg: String? = null
        private var lastQuery = 0L

        fun foregroundApp(ctx: Context): String? {
            val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return null
            val end = System.currentTimeMillis()
            val start = if (lastQuery == 0L) end - 6 * 60 * 60 * 1000L else lastQuery - 2000
            val events = try { usm.queryEvents(start, end) } catch (e: Throwable) { return lastFg }
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                @Suppress("DEPRECATION")
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) lastFg = e.packageName
            }
            lastQuery = end
            return lastFg
        }
    }
}
