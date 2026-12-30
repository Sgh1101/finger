package com.finger.remote

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.Closeable
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

/** 폰(리모컨)에서 패드로 명령을 보내는 클라이언트. Wi-Fi(TCP) 또는 블루투스(RFCOMM) */
class RemoteClient(private val listener: Listener) {

    interface Listener {
        fun onConnected(deviceName: String)
        fun onDisconnected(reason: String)
        /** 패드가 보낸 알림 (예: 동작 실패) */
        fun onPadMessage(msg: String) {}
    }

    /** 연결된 패드 앱의 기능 버전 (예전 앱은 0) */
    @Volatile var padVersion = 0
        private set

    private class Conn(val input: InputStream, val output: OutputStream, val closer: Closeable)

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var conn: Closeable? = null
    @Volatile private var writer: PrintWriter? = null
    @Volatile var connected = false
        private set

    private val pinger = object : Runnable {
        override fun run() {
            if (connected) {
                send("PING")
                main.postDelayed(this, 5000)
            }
        }
    }

    fun connect(host: String, port: Int, pin: String) = open(pin) {
        val s = Socket()
        s.connect(InetSocketAddress(host, port), 4000)
        s.tcpNoDelay = true
        s.soTimeout = 30_000
        Conn(s.getInputStream(), s.getOutputStream(), s)
    }

    @SuppressLint("MissingPermission")
    fun connectBluetooth(device: BluetoothDevice, pin: String) = open(pin) {
        val bs = device.createRfcommSocketToServiceRecord(Protocol.BT_UUID)
        bs.connect()
        Conn(bs.inputStream, bs.outputStream, bs)
    }

    private fun open(pin: String, opener: () -> Conn) {
        disconnect(silent = true)
        Thread({
            var c: Conn? = null
            try {
                c = opener()
                val r = BufferedReader(InputStreamReader(c.input, Charsets.UTF_8))
                val w = PrintWriter(c.output, true)
                w.println("HELLO $pin")
                val resp = r.readLine()
                if (resp == null || !resp.startsWith("OK")) {
                    c.closer.close()
                    post { listener.onDisconnected(if (resp == "DENY") "PIN이 달라요" else "태블릿이 응답하지 않아요") }
                    return@Thread
                }
                conn = c.closer
                writer = w
                connected = true
                val parts = resp.split(" ")
                val name = parts.getOrElse(1) { "태블릿" }.replace('_', ' ')
                padVersion = parts.getOrNull(2)?.removePrefix("V")?.toIntOrNull() ?: 0
                post {
                    listener.onConnected(name)
                    main.postDelayed(pinger, 5000)
                }
                while (true) {
                    val line = r.readLine() ?: break // 끊김 감지
                    if (line.startsWith("FAIL")) post { listener.onPadMessage(line.removePrefix("FAIL").trim()) }
                }
                if (connected) dropped("연결이 끊겼어요")
            } catch (e: Exception) {
                if (connected) dropped("연결이 끊겼어요")
                else {
                    runCatching { c?.closer?.close() }
                    post { listener.onDisconnected(explain(e)) }
                }
            }
        }, "remote-client").start()
    }

    /** 흔한 오류를 사용자가 이해할 수 있는 말로 */
    private fun explain(e: Exception): String {
        val m = e.message ?: e.javaClass.simpleName
        return when {
            m.contains("EHOSTUNREACH") || m.contains("No route", true) || m.contains("timed out", true) ->
                "기기에 닿지 않아요. 두 기기가 같은 Wi-Fi인지 확인하고, 게스트 Wi-Fi라면 폰 핫스팟이나 블루투스로 연결해 보세요."
            m.contains("ECONNREFUSED") || m.contains("refused", true) ->
                "기기가 준비되지 않았어요. 태블릿은 접근성이 켜져 있는지, 컴퓨터는 프로그램이 켜져 있는지 확인해 주세요."
            e is SecurityException -> "블루투스 권한이 필요해요"
            m.contains("read failed", true) || m.contains("socket might closed", true) ->
                "태블릿의 접근성과 블루투스가 켜져 있는지, 두 기기가 페어링돼 있는지 확인해 주세요."
            else -> "연결하지 못했어요 ($m)"
        }
    }

    private fun dropped(reason: String) {
        connected = false
        runCatching { conn?.close() }
        conn = null
        writer = null
        post { listener.onDisconnected(reason) }
    }

    fun send(cmd: String) {
        val w = writer ?: return
        io.execute {
            w.println(cmd)
            if (w.checkError() && connected) dropped("연결이 끊겼어요")
        }
    }

    fun disconnect(silent: Boolean = false) {
        val was = connected
        connected = false
        main.removeCallbacks(pinger)
        val c = conn
        conn = null
        writer = null
        io.execute { runCatching { c?.close() } }
        if (was && !silent) post { listener.onDisconnected("연결 해제됨") }
    }

    private fun post(r: () -> Unit) = main.post(r)
}
