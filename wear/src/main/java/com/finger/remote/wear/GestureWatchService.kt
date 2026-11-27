package com.finger.remote.wear

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * 시계 화면이 꺼져 있어도 손동작을 감지하는 포그라운드 서비스.
 * 두 번 집기 = 다음, 손목 바깥으로 튕기기 = 다음, 안쪽으로 = 이전
 */
class GestureWatchService : Service(), SensorEventListener {

    private lateinit var sm: SensorManager
    private var wake: PowerManager.WakeLock? = null
    private val engine = GestureEngine { onGesture(it) }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        running = true
        sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        // 화면이 꺼지면 CPU가 잠들어 센서 값이 안 들어옴 → CPU만 깨워둠
        wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "finger:gesture").apply { acquire() }
        applySettings()
        val period = 10_000 // 100Hz: 짧은 '톡' 진동을 놓치지 않도록
        sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(this, it, period) }
        sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sm.registerListener(this, it, period) }
    }

    fun applySettings() {
        engine.pinchEnabled = WatchPrefs.pinch(this)
        engine.flickEnabled = WatchPrefs.flick(this)
        engine.invertFlick = WatchPrefs.invert(this)
        engine.pinchThreshold = WatchPrefs.pinchThreshold(this)
        engine.flickThreshold = WatchPrefs.flickThreshold(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            WatchPrefs.setGestures(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        applySettings()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "손동작 감지", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, WatchActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, GestureWatchService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val n: Notification = Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("손동작 감지 중")
            .setContentText("두 번 집기 = 다음 · 손목 튕기기")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "끄기", stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        return START_STICKY // 시스템이 죽여도 다시 시작
    }

    override fun onSensorChanged(e: SensorEvent) {
        val t = e.timestamp / 1_000_000
        when (e.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> engine.onAccel(t, e.values[0], e.values[1], e.values[2])
            Sensor.TYPE_GYROSCOPE -> engine.onGyro(t, e.values[0], e.values[1], e.values[2])
        }
        meter?.invoke(engine.lastAccelMag, engine.lastGyroX)
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    private fun onGesture(g: GestureEngine.Gesture) {
        val cmd = when (g) {
            GestureEngine.Gesture.DOUBLE_PINCH -> "NEXT"
            GestureEngine.Gesture.FLICK_OUT -> "NEXT"
            GestureEngine.Gesture.FLICK_IN -> "PREV"
        }
        PhoneLink.cmd(this, cmd)
        vibrate(if (cmd == "NEXT") 40 else 80)
        detected?.invoke(g)
    }

    private fun vibrate(ms: Long) {
        @Suppress("DEPRECATION")
        val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        runCatching { v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)) }
    }

    override fun onDestroy() {
        running = false
        sm.unregisterListener(this)
        runCatching { wake?.release() }
        super.onDestroy()
    }

    companion object {
        private const val CH = "gesture"
        private const val ACTION_STOP = "stop"
        @Volatile var running = false
            private set
        /** 설정 화면에서 실시간 값/감지 표시용 */
        var meter: ((Float, Float) -> Unit)? = null
        var detected: ((GestureEngine.Gesture) -> Unit)? = null

        fun start(c: Context) {
            WatchPrefs.setGestures(c, true)
            c.startForegroundService(Intent(c, GestureWatchService::class.java))
        }

        fun stop(c: Context) {
            WatchPrefs.setGestures(c, false)
            c.stopService(Intent(c, GestureWatchService::class.java))
        }

        /** 설정 변경 반영 */
        fun reload(c: Context) {
            if (running) c.startForegroundService(Intent(c, GestureWatchService::class.java))
        }
    }
}
