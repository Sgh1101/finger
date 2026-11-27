package com.finger.remote

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.google.android.gms.wearable.Wearable

/**
 * 폰 쪽 연결을 앱 전체에서 하나로 관리.
 * 리모컨 화면이 닫혀도, 시계에서 온 명령도 같은 연결로 패드에 보냅니다.
 */
object RemoteHub : RemoteClient.Listener {
    private lateinit var app: Context
    lateinit var client: RemoteClient
        private set
    @Volatile var deviceName: String? = null
        private set
    var uiListener: RemoteClient.Listener? = null

    fun init(c: Context) {
        app = c.applicationContext
        client = RemoteClient(this)
    }

    val connected get() = client.connected

    fun send(cmd: String) = client.send(cmd)

    override fun onConnected(deviceName: String) {
        this.deviceName = deviceName
        startKeepAlive()
        uiListener?.onConnected(deviceName)
        notifyWatch()
    }

    override fun onDisconnected(reason: String) {
        deviceName = null
        app.stopService(Intent(app, KeepAliveService::class.java))
        uiListener?.onDisconnected(reason)
        notifyWatch()
    }

    private fun startKeepAlive() {
        val i = Intent(app, KeepAliveService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i) else app.startService(i)
        } catch (e: Exception) {
            Log.w("RemoteHub", "keep-alive service not started", e)
        }
    }

    /** 연결 상태를 시계에 알림 (시계 앱이 없으면 아무 일도 안 함) */
    fun notifyWatch(targetNode: String? = null) {
        val msg = (if (connected) "CONNECTED " + (deviceName ?: "") else "DISCONNECTED").toByteArray()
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
}

object WearPaths {
    const val CMD = "/finger/cmd"
    const val HELLO = "/finger/hello"
    const val STATUS = "/finger/status"
}
