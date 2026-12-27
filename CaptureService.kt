package com.chesscoach

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder

class CaptureService : Service() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("capture", "屏幕采集", NotificationManager.IMPORTANCE_LOW))
        }
        val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "capture") else Notification.Builder(this)
        startForeground(1, notification.setContentTitle("金铲铲 AI 教练").setContentText("屏幕授权测试服务运行中").setSmallIcon(android.R.drawable.ic_menu_view).build())
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
