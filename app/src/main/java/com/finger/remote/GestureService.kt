package com.finger.remote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Point
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * 패드(수신기)의 핵심. 접근성 서비스의 dispatchGesture()로
 * 인스타 릴스 / 유튜브 쇼츠 / 틱톡 등 "어떤 앱 위에서든" 실제 손가락처럼 스와이프·탭을 실행합니다.
 */
class GestureService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var server: RemoteServer? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ReceiverState.update { it.copy(serviceOn = true) }
        server = RemoteServer(this, { Prefs.pin(this) }) { cmd -> main.post { execute(cmd) } }
            .also { it.start() }
    }

    fun startBluetooth() = server?.startBluetooth()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        server?.stop()
        server = null
        instance = null
        ReceiverState.update { it.copy(serviceOn = false) }
        super.onDestroy()
    }

    /** 실제 전체 화면 크기(내비게이션 바 포함) */
    private fun screen(): Point {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val p = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealSize(p)
        return p
    }

    private fun px(nx: Float, ny: Float): Pair<Float, Float> {
        val s = screen()
        return (nx.coerceIn(0f, 1f) * (s.x - 1)) to (ny.coerceIn(0f, 1f) * (s.y - 1))
    }

    fun execute(cmd: String) {
        val t = cmd.split(" ").filter { it.isNotEmpty() }
        if (t.isEmpty()) return
        try {
            when (t[0]) {
                "NEXT" -> swipe(listOf(0.5f to 0.75f, 0.5f to 0.25f), 220)
                "PREV" -> swipe(listOf(0.5f to 0.25f, 0.5f to 0.75f), 220)
                "TAP" -> tap(t[1].toFloat(), t[2].toFloat())
                "DTAP" -> doubleTap(t[1].toFloat(), t[2].toFloat())
                "LONG" -> longPress(t[1].toFloat(), t[2].toFloat(), t[3].toLong())
                "SWIPE" -> {
                    val dur = t[1].toLong()
                    val pts = t.drop(2).map {
                        val (x, y) = it.split(",")
                        x.toFloat() to y.toFloat()
                    }
                    if (pts.size >= 2) swipe(pts, dur)
                }
                "BACK" -> performGlobalAction(GLOBAL_ACTION_BACK)
                "HOME" -> performGlobalAction(GLOBAL_ACTION_HOME)
            }
        } catch (e: Exception) {
            Log.w(TAG, "bad command: $cmd", e)
        }
    }

    private fun swipe(points: List<Pair<Float, Float>>, durationMs: Long) {
        val path = Path()
        points.forEachIndexed { i, (x, y) ->
            val (px, py) = px(x, y)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        val d = durationMs.coerceIn(40, 1500)
        dispatch(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, d)).build())
    }

    private fun tapStroke(x: Float, y: Float, start: Long, dur: Long): GestureDescription.StrokeDescription {
        val (px, py) = px(x, y)
        val p = Path().apply { moveTo(px, py) }
        return GestureDescription.StrokeDescription(p, start, dur)
    }

    private fun tap(x: Float, y: Float) =
        dispatch(GestureDescription.Builder().addStroke(tapStroke(x, y, 0, 40)).build())

    /** 더블탭 = 좋아요(릴스/틱톡). 한 제스처 안에 탭 2번을 넣어 네트워크 지연과 무관하게 정확한 간격 보장 */
    private fun doubleTap(x: Float, y: Float) =
        dispatch(
            GestureDescription.Builder()
                .addStroke(tapStroke(x, y, 0, 40))
                .addStroke(tapStroke(x, y, 130, 40))
                .build()
        )

    private fun longPress(x: Float, y: Float, ms: Long) =
        dispatch(GestureDescription.Builder().addStroke(tapStroke(x, y, 0, ms.coerceIn(500, 10_000))).build())

    private fun dispatch(g: GestureDescription) {
        val ok = dispatchGesture(g, null, null)
        if (!ok) Log.w(TAG, "dispatchGesture rejected")
    }

    companion object {
        private const val TAG = "GestureService"
        @Volatile var instance: GestureService? = null
    }
}
