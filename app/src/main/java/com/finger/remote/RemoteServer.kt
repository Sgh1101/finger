package com.finger.remote

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import java.io.BufferedReader
import java.io.Closeable
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.PrintWriter
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 패드에서 동작하는 TCP 서버. 같은 Wi-Fi의 폰이 접속해 명령을 보냅니다.
 * NSD(mDNS)로 자신을 광고하므로 폰에서 IP를 몰라도 자동으로 찾을 수 있습니다.
 */
class RemoteServer(
    private val context: Context,
    private val pinProvider: () -> String,
    /** 반환값이 있으면 폰으로 그대로 회신 (예: "FAIL ...") */
    private val onCommand: (String) -> String?,
) {
    private var serverSocket: ServerSocket? = null
    private val clients = CopyOnWriteArrayList<Closeable>()
    private var btServer: BluetoothServerSocket? = null
    private var nsd: NsdManager? = null
    private var regListener: NsdManager.RegistrationListener? = null
    @Volatile private var running = false

    var port: Int = 0
        private set

    fun start() {
        if (running) return
        running = true
        Thread({
            try {
                val ss = try {
                    ServerSocket(Protocol.DEFAULT_PORT)
                } catch (e: Exception) {
                    ServerSocket(0) // 기본 포트 사용 중이면 임의 포트
                }
                ss.reuseAddress = true
                serverSocket = ss
                port = ss.localPort
                ReceiverState.update { it.copy(serverPort = port, serverRunning = true) }
                registerNsd(port)
                while (running) {
                    val s = ss.accept()
                    Thread({ handle(s) }, "client").start()
                }
            } catch (e: Exception) {
                if (running) Log.e(TAG, "server error", e)
            } finally {
                ReceiverState.update { it.copy(serverRunning = false) }
            }
        }, "remote-server").start()
        startBluetooth()
    }

    /** 블루투스(RFCOMM) 서버: 공유기가 기기 간 통신을 막아도 동작 (기기끼리 미리 페어링 필요) */
    @SuppressLint("MissingPermission")
    fun startBluetooth() {
        if (btServer != null) return
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            ReceiverState.update { it.copy(btRunning = false) }
            return
        }
        val ss = try {
            adapter.listenUsingRfcommWithServiceRecord("FingerRemote", Protocol.BT_UUID)
        } catch (e: SecurityException) {
            Log.w(TAG, "no BLUETOOTH_CONNECT permission"); null
        } catch (e: Exception) {
            Log.w(TAG, "bt listen failed", e); null
        } ?: run { ReceiverState.update { it.copy(btRunning = false) }; return }
        btServer = ss
        ReceiverState.update { it.copy(btRunning = true) }
        Thread({
            try {
                while (running) {
                    val bs = ss.accept()
                    val who = "BT:" + (runCatching { bs.remoteDevice.name }.getOrNull() ?: "?")
                    Thread({ serve(bs.inputStream, bs.outputStream, who, bs) }, "bt-client").start()
                }
            } catch (e: Exception) {
                Log.d(TAG, "bt server end: ${e.message}")
            } finally {
                btServer = null
                ReceiverState.update { it.copy(btRunning = false) }
            }
        }, "bt-server").start()
    }

    private fun handle(s: Socket) {
        val who = s.inetAddress?.hostAddress ?: "?"
        try {
            s.tcpNoDelay = true
            s.soTimeout = 90_000 // 폰이 5초마다 PING → 90초 무응답이면 끊김 처리(폰 절전 지연 여유)
            s.keepAlive = true
        } catch (_: Exception) {}
        serve(s.getInputStream(), s.getOutputStream(), who, s)
    }

    private fun serve(input: InputStream, output: OutputStream, who: String, conn: Closeable) {
        try {
            val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
            val writer = PrintWriter(output, true)

            val hello = reader.readLine() ?: return
            val parts = hello.trim().split(" ")
            if (parts.size < 2 || parts[0] != "HELLO" || parts[1] != pinProvider()) {
                writer.println("DENY")
                return
            }
            // 앱 버전도 함께 알려줌 → 폰이 패드 앱이 오래됐는지 확인 가능
            writer.println("OK " + Build.MODEL.replace(' ', '_') + " V" + Protocol.VERSION)
            clients.add(conn)
            ReceiverState.update { it.copy(clients = clients.size, lastEvent = "연결됨: $who") }

            while (running) {
                val line = reader.readLine() ?: break
                val cmd = line.trim()
                if (cmd.isEmpty()) continue
                if (cmd == "PING") {
                    writer.println("PONG")
                    continue
                }
                onCommand(cmd)?.let { writer.println(it) }
                ReceiverState.update { it.copy(lastEvent = cmd.substringBefore(' ')) }
            }
        } catch (e: Exception) {
            Log.d(TAG, "client $who closed: ${e.message}")
        } finally {
            clients.remove(conn)
            runCatching { conn.close() }
            ReceiverState.update { it.copy(clients = clients.size, lastEvent = "연결 끊김: $who") }
        }
    }

    private fun registerNsd(port: Int) {
        try {
            val info = NsdServiceInfo().apply {
                serviceName = "FingerPad-" + Build.MODEL
                serviceType = Protocol.SERVICE_TYPE
                setPort(port)
            }
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo) {}
                override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) {
                    Log.w(TAG, "NSD register failed $code")
                }
                override fun onServiceUnregistered(i: NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) {}
            }
            nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
            nsd?.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
            regListener = l
        } catch (e: Exception) {
            Log.w(TAG, "NSD unavailable", e)
        }
    }

    fun stop() {
        running = false
        runCatching { regListener?.let { nsd?.unregisterService(it) } }
        regListener = null
        clients.forEach { runCatching { it.close() } }
        clients.clear()
        runCatching { serverSocket?.close() }
        runCatching { btServer?.close() }
        btServer = null
        serverSocket = null
        ReceiverState.update { it.copy(serverRunning = false, clients = 0) }
    }

    companion object { private const val TAG = "RemoteServer" }
}
