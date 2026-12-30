package com.finger.remote

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.wearable.Wearable

/**
 * 폰 쪽 연결을 앱 전체에서 하나로 관리.
 *  - 리모컨 화면을 닫아도, 앱을 최근 앱에서 지워도 연결 유지(포그라운드 서비스)
 *  - 예기치 않게 끊기면 자동 재연결(1→2→3→5→10→15초 간격으로 계속 시도)
 *  - 재연결 중에 누른 명령(시계 등)은 다시 연결되면 보냄(5초 이내 것만)
 *  - 앱 프로세스가 죽어도 서비스가 다시 살아나면 마지막 패드로 자동 재접속
 */
object RemoteHub : RemoteClient.Listener, HidMouse.Events {
    private lateinit var app: Context
    lateinit var client: RemoteClient
        private set
    private val main = Handler(Looper.getMainLooper())

    @Volatile var deviceName: String? = null
        private set
    @Volatile var reconnecting = false
        private set
    var uiListener: RemoteClient.Listener? = null

    private var attempts = 0
    private var pending: Pair<String, Long>? = null
    private val delays = longArrayOf(1000, 2000, 3000, 5000, 10_000, 15_000)

    fun init(c: Context) {
        app = c.applicationContext
        client = RemoteClient(this)
        HidMouse.init(app)
        HidMouse.events = this
    }

    /** 블루투스 마우스(HID)로 컴퓨터에 연결된 상태인지 */
    val isHid get() = HidMouse.connected

    /** 상대 앱의 기능 버전 (블루투스 마우스는 컴퓨터에 앱이 없으므로 확인 불필요) */
    val peerVersion get() = if (HidMouse.connected) 99 else client.padVersion

    var hidStatus: ((String) -> Unit)? = null

    val connected get() = client.connected || HidMouse.connected

    // ---------- 연결 시작 / 종료 ----------
    fun connectTcp(host: String, port: Int, pin: String) {
        Prefs.saveTarget(app, "tcp", "$host:$port", pin)
        start()
    }

    /** 블루투스 마우스로 컴퓨터에 연결 */
    fun connectHid(address: String) {
        Prefs.saveTarget(app, "hid", address, "")
        start()
    }

    fun connectBt(address: String, pin: String) {
        Prefs.saveTarget(app, "bt", address, pin)
        start()
    }

    private fun start() {
        main.removeCallbacks(retry)
        attempts = 0
        reconnecting = false
        Prefs.setAutoReconnect(app, true)
        dial()
    }

    /** 첫 화면의 '이어서 연결': 마지막 기기에 다시 연결 */
    fun resume() {
        if (connected || Prefs.targetType(app).isEmpty()) return
        start()
    }

    /** 사용자가 직접 끊을 때만 호출 → 자동 재연결 중지 */
    fun stop() {
        Prefs.setAutoReconnect(app, false)
        main.removeCallbacks(retry)
        reconnecting = false
        pending = null
        client.disconnect()
        val wasHid = HidMouse.connected
        HidMouse.disconnect()
        if (wasHid) onDisconnected("연결 해제됨")
        app.stopService(Intent(app, KeepAliveService::class.java))
    }

    /** 앱/서비스가 다시 살아났을 때: 마지막으로 연결했던 패드에 자동 재접속 */
    fun restoreIfNeeded() {
        if (connected || reconnecting) return
        if (!Prefs.autoReconnect(app) || Prefs.targetType(app).isEmpty()) return
        reconnecting = true
        startKeepAlive()
        dial()
    }

    @SuppressLint("MissingPermission")
    private fun dial() {
        val type = Prefs.targetType(app)
        val addr = Prefs.targetAddr(app)
        val pin = Prefs.targetPin(app)
        try {
            if (type == "hid") {
                HidMouse.connect(addr)
            } else if (type == "bt") {
                val adapter = (app.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
                client.connectBluetooth(adapter.getRemoteDevice(addr), pin)
            } else {
                val host = addr.substringBeforeLast(':')
                val port = addr.substringAfterLast(':').toIntOrNull() ?: Protocol.DEFAULT_PORT
                client.connect(host, port, pin)
            }
        } catch (e: Exception) {
            Log.w(TAG, "dial failed", e)
            onDisconnected("연결 실패: ${e.message}")
        }
    }

    private val retry = Runnable { if (!connected && Prefs.autoReconnect(app)) dial() }

    fun send(cmd: String) {
        if (HidMouse.connected) {
            HidMouse.handle(cmd)
        } else if (connected) {
            client.send(cmd)
        } else {
            // 재연결 중이면 잠깐 보관했다가 연결되면 전송
            if (cmd != "PING") pending = cmd to SystemClock.elapsedRealtime()
            restoreIfNeeded()
        }
    }

    // ---------- RemoteClient 콜백 ----------
    override fun onConnected(deviceName: String) {
        if (!Prefs.autoReconnect(app)) { client.disconnect(silent = true); return } // 연결되기 직전에 취소한 경우
        this.deviceName = deviceName
        Prefs.saveTargetName(app, deviceName)
        reconnecting = false
        attempts = 0
        startKeepAlive()
        Settings.pushAll(app) // 패드에 최신 설정 전송
        pending?.let { (cmd, t) ->
            if (SystemClock.elapsedRealtime() - t < 5000) send(cmd)
        }
        pending = null
        uiListener?.onConnected(deviceName)
        KeepAliveService.refresh(app)
        notifyWatch()
    }

    // ---------- 블루투스 마우스 콜백 ----------
    override fun onHidConnected(device: android.bluetooth.BluetoothDevice, name: String) {
        // 컴퓨터 쪽에서 먼저 연결해 온 경우도 다음에 자동 재연결되도록 저장
        Prefs.saveTarget(app, "hid", device.address, "")
        Prefs.setAutoReconnect(app, true)
        onConnected("PC (블루투스) $name")
    }

    override fun onHidDisconnected(reason: String) {
        if (Prefs.targetType(app) == "hid") onDisconnected(reason)
    }

    override fun onHidStatus(msg: String) {
        hidStatus?.invoke(msg)
    }

    override fun onPadMessage(msg: String) {
        uiListener?.onPadMessage(msg)
    }

    override fun onDisconnected(reason: String) {
        deviceName = null
        // PIN이 틀린 경우는 재시도해도 소용없음
        val retryable = Prefs.autoReconnect(app) && !reason.contains("PIN")
        if (retryable) {
            reconnecting = true
            val d = delays[minOf(attempts, delays.size - 1)]
            attempts++
            main.removeCallbacks(retry)
            main.postDelayed(retry, d)
            KeepAliveService.refresh(app)
        } else {
            reconnecting = false
            app.stopService(Intent(app, KeepAliveService::class.java))
        }
        uiListener?.onDisconnected(reason)
        notifyWatch()
    }

    private fun startKeepAlive() {
        val i = Intent(app, KeepAliveService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i) else app.startService(i)
        } catch (e: Exception) {
            Log.w(TAG, "keep-alive service not started", e)
        }
    }

    fun statusText(): String = when {
        connected -> "${prettyName(deviceName ?: "태블릿")} 연결됨"
        reconnecting -> "다시 연결하는 중 (${attempts}번째)"
        else -> "연결 안 됨"
    }

    /** 연결 상태를 시계에 알림 (시계 앱이 없으면 아무 일도 안 함) */
    fun notifyWatch(targetNode: String? = null) {
        val msg = when {
            connected -> "CONNECTED " + (deviceName ?: "")
            reconnecting -> "RECONNECTING"
            else -> "DISCONNECTED"
        }.toByteArray()
        try {
            val mc = Wearable.getMessageClient(app)
            if (targetNode != null) {
                mc.sendMessage(targetNode, WearPaths.STATUS, msg)
            } else {
                Wearable.getNodeClient(app).connectedNodes.addOnSuccessListener { nodes ->
                    nodes.forEach { mc.sendMessage(it.id, WearPaths.STATUS, msg) }
                }
            }
        } catch (e: Exception) {
            // Google Play 서비스가 없는 기기 등
        }
    }

    private const val TAG = "RemoteHub"
}

object WearPaths {
    const val CMD = "/finger/cmd"
    const val HELLO = "/finger/hello"
    const val STATUS = "/finger/status"
}
