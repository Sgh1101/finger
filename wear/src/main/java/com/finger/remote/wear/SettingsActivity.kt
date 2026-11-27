package com.finger.remote.wear

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** 손동작 설정 (둥근 화면용 단순 세로 목록, 베젤로 스크롤) */
class SettingsActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var meterText: TextView
    private lateinit var detectText: TextView
    private lateinit var mainSwitch: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (resources.displayMetrics.widthPixels * 0.12f).toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 2)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        fun label(t: String, size: Float = 13f, color: Int = Color.WHITE) = TextView(this).apply {
            text = t; textSize = size; setTextColor(color); gravity = Gravity.CENTER
        }.also { col.addView(it) }
        fun switch(t: String, v: Boolean, on: (Boolean) -> Unit) = Switch(this).apply {
            text = t; textSize = 13f; isChecked = v
            setOnCheckedChangeListener { _, b -> on(b); GestureWatchService.reload(this@SettingsActivity) }
        }.also { col.addView(it) }
        fun seek(t: String, v: Int, on: (Int) -> Unit) {
            label(t, 11f, Color.LTGRAY)
            col.addView(SeekBar(this).apply {
                max = 9; progress = v - 1
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) { on(p + 1) }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) { GestureWatchService.reload(this@SettingsActivity) }
                })
            })
        }

        label("✋ 손동작", 16f)
        mainSwitch = switch("손동작 사용", GestureWatchService.running) { on ->
            if (on) GestureWatchService.start(this) else GestureWatchService.stop(this)
        }
        label("화면이 꺼져 있어도 동작\n(배터리 사용 늘어남)", 10f, Color.GRAY)
        switch("두 번 집기 → 다음", WatchPrefs.pinch(this)) { WatchPrefs.setPinch(this, it) }
        seek("집기 민감도", WatchPrefs.pinchSens(this)) { WatchPrefs.setPinchSens(this, it) }
        switch("손목 튕기기 → 다음/이전", WatchPrefs.flick(this)) { WatchPrefs.setFlick(this, it) }
        seek("손목 민감도", WatchPrefs.flickSens(this)) { WatchPrefs.setFlickSens(this, it) }
        switch("손목 방향 반대로", WatchPrefs.invert(this)) { WatchPrefs.setInvert(this, it) }

        label("— 테스트 —", 12f, Color.GRAY)
        meterText = label("", 11f, Color.LTGRAY)
        detectText = label("손동작을 해보세요", 14f, Color.parseColor("#FF3D6E"))
        label("두 번 집기: 검지와 엄지를\n'톡톡' 빠르게 두 번 맞대기\n\n손목 튕기기: 손목을 바깥쪽\n(또는 안쪽)으로 빠르게 돌렸다 복귀", 10f, Color.GRAY)
        col.addView(Button(this).apply { text = "닫기"; setOnClickListener { finish() } })

        setContentView(ScrollView(this).apply { addView(col); setBackgroundColor(Color.BLACK) })
    }

    override fun onResume() {
        super.onResume()
        mainSwitch.isChecked = GestureWatchService.running
        GestureWatchService.meter = { a, g ->
            main.post { meterText.text = "진동 %.1f · 회전 %.1f".format(a, g) }
        }
        GestureWatchService.detected = { g ->
            main.post {
                detectText.text = when (g) {
                    GestureEngine.Gesture.DOUBLE_PINCH -> "✅ 두 번 집기 → 다음"
                    GestureEngine.Gesture.FLICK_OUT -> "✅ 손목 바깥 → 다음"
                    GestureEngine.Gesture.FLICK_IN -> "✅ 손목 안쪽 → 이전"
                }
                main.removeCallbacksAndMessages("clr")
                main.postDelayed({ detectText.text = "손동작을 해보세요" }, 1500)
            }
        }
        if (!GestureWatchService.running) meterText.text = "손동작 사용을 켜면 표시됩니다"
    }

    override fun onPause() {
        super.onPause()
        GestureWatchService.meter = null
        GestureWatchService.detected = null
    }
}
