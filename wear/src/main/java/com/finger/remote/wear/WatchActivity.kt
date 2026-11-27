package com.finger.remote.wear

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import kotlin.math.abs

/**
 * 시계 리모컨. 명령을 폰(핑거 리모컨 앱)으로 보내면 폰이 패드로 전달합니다.
 *  - 큰 버튼 = 다음, 작은 버튼 = 이전 / 좋아요 / 정지
 *  - 화면 위아래로 쓸기 = 다음/이전
 *  - 회전 베젤·크라운 돌리기 = 다음/이전
 */
class WatchActivity : Activity(), MessageClient.OnMessageReceivedListener {

    private lateinit var root: View
    private lateinit var txtStatus: TextView
    private var rotaryAcc = 0f
    private var lastRotarySend = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_watch)
        root = findViewById(R.id.root)
        txtStatus = findViewById(R.id.txtStatus)

        findViewById<View>(R.id.btnNext).setOnClickListener { send("NEXT") }
        findViewById<View>(R.id.btnPrev).setOnClickListener { send("PREV") }
        findViewById<View>(R.id.btnLike).setOnClickListener { send("DTAP 0.5000 0.5000") }
        findViewById<View>(R.id.btnPause).setOnClickListener { send("TAP 0.5000 0.5000") }

        val swipe = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (abs(vy) > abs(vx) && abs(vy) > 400) {
                    send(if (vy < 0) "NEXT" else "PREV"); return true
                }
                return false
            }
        })
        root.setOnTouchListener { _, e -> swipe.onTouchEvent(e) }
    }

    /** 회전 베젤 / 크라운 */
    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_SCROLL && e.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            rotaryAcc += -e.getAxisValue(MotionEvent.AXIS_SCROLL)
            val now = SystemClock.uptimeMillis()
            if (abs(rotaryAcc) >= 0.5f && now - lastRotarySend > 350) {
                send(if (rotaryAcc > 0) "NEXT" else "PREV")
                lastRotarySend = now
                rotaryAcc = 0f
            }
            return true
        }
        return super.onGenericMotionEvent(e)
    }

    private fun send(cmd: String) {
        root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        sendToPhone(PATH_CMD, cmd)
    }

    private fun sendToPhone(path: String, text: String) {
        val mc = Wearable.getMessageClient(this)
        Wearable.getNodeClient(this).connectedNodes
            .addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) txtStatus.text = "⚠ 폰과 연결 안 됨"
                nodes.forEach { mc.sendMessage(it.id, path, text.toByteArray()) }
            }
            .addOnFailureListener { txtStatus.text = "⚠ 폰 통신 실패" }
    }

    override fun onMessageReceived(e: MessageEvent) {
        if (e.path != PATH_STATUS) return
        val msg = String(e.data)
        runOnUiThread {
            txtStatus.text = if (msg.startsWith("CONNECTED")) "● " + msg.removePrefix("CONNECTED").trim().ifEmpty { "패드" }
            else "⚠ 폰 앱에서 패드에 먼저 연결하세요"
            txtStatus.setTextColor(if (msg.startsWith("CONNECTED")) 0xFF3DDC84.toInt() else 0xFFFF5252.toInt())
        }
    }

    override fun onResume() {
        super.onResume()
        Wearable.getMessageClient(this).addListener(this)
        sendToPhone(PATH_HELLO, "")
        root.requestFocus() // 베젤 입력 받기
    }

    override fun onPause() {
        super.onPause()
        Wearable.getMessageClient(this).removeListener(this)
    }

    companion object {
        const val PATH_CMD = "/finger/cmd"
        const val PATH_HELLO = "/finger/hello"
        const val PATH_STATUS = "/finger/status"
    }
}
