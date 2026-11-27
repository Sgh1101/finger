package com.finger.remote

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

/**
 * 폰 화면이 꺼져도 / 앱을 닫아도 패드 연결을 유지하는 포그라운드 서비스.
 *  - CPU 잠금(Partial WakeLock): 화면 꺼진 동안에도 PING·명령 전송이 늦어지지 않게
 *  - Wi-Fi 잠금: 화면 꺼지면 Wi-Fi 절전으로 지연(수백 ms~수 초)이 생기는 것 방지
 *  - START_STICKY: 시스템이 앱을 죽여도 서비스가 다시 시작되면 마지막 패드로 재접속
 */
class KeepAliveService : Service() {

    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "finger:conn").apply { acquire() }
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(mode, "finger:wifi").apply { setReferenceCounted(false); acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            RemoteHub.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_NEXT) RemoteHub.send("NEXT")
        startForegroundCompat(build())
        // intent == null → 시스템이 서비스를 재시작한 경우: 자동 재접속
        if (intent == null || intent.action == null) RemoteHub.restoreIfNeeded()
        return START_STICKY
    }

    /** 최근 앱 목록에서 앱을 지워도 연결 유지 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        runCatching { wake?.release() }
        runCatching { wifi?.release() }
        super.onDestroy()
    }

    private fun build(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CH, "패드 연결", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, ControllerActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, KeepAliveService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val next = PendingIntent.getService(
            this, 2, Intent(this, KeepAliveService::class.java).setAction(ACTION_NEXT), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("핑거 리모컨: " + RemoteHub.statusText())
            .setContentText("화면을 꺼도 시계·폰으로 조작할 수 있습니다")
            .setContentIntent(open)
            .addAction(0, "⬆ 다음", next)
            .addAction(0, "연결 해제", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun startForegroundCompat(n: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID, n)
        }
    }

    companion object {
        private const val CH = "conn"
        private const val ID = 1
        private const val ACTION_STOP = "stop"
        const val ACTION_NEXT = "next"

        /** 알림 문구(연결됨/재연결 중) 갱신 */
        fun refresh(c: Context) {
            val i = Intent(c, KeepAliveService::class.java).setAction("refresh")
            runCatching {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
            }
        }
    }
}
