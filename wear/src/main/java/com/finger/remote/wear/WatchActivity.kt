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
    private val gestureBtn by lazy { findViewById<android.widget.Button>(R.id.btnSettings) }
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
        findViewById<View>(R.id.btnSettings).setOnClickListener {
            startActivity(android.content.Intent(this, SettingsActivity::class.java))
        }
        // 손동작이 켜져 있었으면 (앱 재설치/강제종료 후에도) 다시 시작
        if (WatchPrefs.gestures(this) && !GestureWatchService.running) GestureWatchService.start(this)
        if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)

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
        sendToPhone(PhoneLink.PATH_CMD, cmd)
    }

    private fun sendToPhone(path: String, text: String) =
        PhoneLink.send(this, path, text) { runOnUiThread { txtStatus.text = "⚠ 폰과 연결 안 됨" } }

    /** Wear OS 손목 제스처 / 접근성 제스처가 보내는 키 */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        when (keyCode) {
            android.view.KeyEvent.KEYCODE_NAVIGATE_NEXT -> { send("NEXT"); return true }
            android.view.KeyEvent.KEYCODE_NAVIGATE_PREVIOUS -> { send("PREV"); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onMessageReceived(e: MessageEvent) {
        if (e.path != PhoneLink.PATH_STATUS) return
        val msg = String(e.data)
        runOnUiThread {
            when {
                msg.startsWith("CONNECTED") -> {
                    txtStatus.text = "● " + msg.removePrefix("CONNECTED").trim().ifEmpty { "패드" }
                    txtStatus.setTextColor(0xFF3DDC84.toInt())
                }
                msg.startsWith("RECONNECTING") -> {
                    txtStatus.text = "⟳ 재연결 중…"
                    txtStatus.setTextColor(0xFFFFC107.toInt())
                }
                else -> {
                    txtStatus.text = "⚠ 폰 앱에서 패드에 먼저 연결하세요"
                    txtStatus.setTextColor(0xFFFF5252.toInt())
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Wearable.getMessageClient(this).addListener(this)
        sendToPhone(PhoneLink.PATH_HELLO, "")
        root.requestFocus() // 베젤 입력 받기
        gestureBtn.text = if (GestureWatchService.running) "✋ 켜짐" else "✋ 꺼짐"
    }

    override fun onPause() {
        super.onPause()
        Wearable.getMessageClient(this).removeListener(this)
    }

}
