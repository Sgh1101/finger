package com.finger.remote

import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

/** 폰(리모컨)에서 패드로 명령을 보내는 TCP 클라이언트 */
class RemoteClient(private val listener: Listener) {

    interface Listener {
        fun onConnected(deviceName: String)
        fun onDisconnected(reason: String)
    }

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var socket: Socket? = null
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

    fun connect(host: String, port: Int, pin: String) {
        disconnect(silent = true)
        Thread({
            try {
                val s = Socket()
                s.connect(InetSocketAddress(host, port), 4000)
                s.tcpNoDelay = true
                s.soTimeout = 20_000
                val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val w = PrintWriter(s.getOutputStream(), true)
                w.println("HELLO $pin")
                val resp = r.readLine()
                if (resp == null || !resp.startsWith("OK")) {
                    s.close()
                    post { listener.onDisconnected(if (resp == "DENY") "PIN이 틀렸습니다" else "응답 없음") }
                    return@Thread
                }
                socket = s
                writer = w
                connected = true
                val name = resp.removePrefix("OK").trim().replace('_', ' ')
                post {
                    listener.onConnected(name)
                    main.postDelayed(pinger, 5000)
                }
                // 수신 루프: 끊김 감지용
                while (true) {
                    r.readLine() ?: break
                }
                if (connected) dropped("패드와 연결이 끊어졌습니다")
            } catch (e: Exception) {
                if (socket == null) post { listener.onDisconnected("연결 실패: ${e.message ?: "알 수 없음"}") }
                else if (connected) dropped("연결 끊김: ${e.message ?: ""}")
            }
        }, "remote-client").start()
    }

    private fun dropped(reason: String) {
        connected = false
        runCatching { socket?.close() }
        socket = null
        writer = null
        post { listener.onDisconnected(reason) }
    }

    fun send(cmd: String) {
        val w = writer ?: return
        io.execute {
            w.println(cmd)
            if (w.checkError() && connected) dropped("전송 실패 – 연결이 끊어졌습니다")
        }
    }

    fun disconnect(silent: Boolean = false) {
        val was = connected
        connected = false
        main.removeCallbacks(pinger)
        val s = socket
        socket = null
        writer = null
        io.execute { runCatching { s?.close() } }
        if (was && !silent) post { listener.onDisconnected("연결 해제됨") }
    }

    private fun post(r: () -> Unit) = main.post(r)
}
