package com.musefid.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder

// Layanan latar depan agar Android tidak mudah mematikan proses akun
open class KeepService : Service() {
    protected open val slot = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("keep", "Jaga akun", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "keep")
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        val open = packageManager.getLaunchIntentForPackage(packageName)
        val notification = builder
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("MultiAI menjaga akun (slot ${slot + 1})")
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .build()
        startForeground(slot + 1, notification)
        return START_NOT_STICKY
    }
}

class Keep1Service : KeepService() { override val slot = 1 }
class Keep2Service : KeepService() { override val slot = 2 }
class Keep3Service : KeepService() { override val slot = 3 }
