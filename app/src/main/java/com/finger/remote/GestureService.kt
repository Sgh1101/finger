package com.finger.remote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Path
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageView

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
        // 블루투스를 나중에 켜도 자동으로 블루투스 서버 시작
        registerReceiver(btReceiver, android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED))
    }

    private val btReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: android.content.Intent) {
            val st = i.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, -1)
            if (st == android.bluetooth.BluetoothAdapter.STATE_ON) main.postDelayed({ server?.startBluetooth() }, 1000)
        }
    }

    fun startBluetooth() = server?.startBluetooth()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        hideCursor()
        runCatching { unregisterReceiver(btReceiver) }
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
                // ----- 마우스 모드 -----
                "CURSOR" -> if (t[1] == "ON") showCursor() else hideCursor()
                "MOVE" -> moveCursor(t[1].toFloat(), t[2].toFloat())
                "CENTER" -> { val s = screen(); cx = s.x / 2f; cy = s.y / 2f; showCursor() }
                "CLICK" -> { showCursor(); tapPx(cx, cy) }
                "DCLICK" -> { showCursor(); doubleTapPx(cx, cy) }
                "LCLICK" -> { showCursor(); dispatch(GestureDescription.Builder().addStroke(strokeAt(cx, cy, 0, t[1].toLong().coerceIn(500, 10_000))).build()) }
                "CSWIPE" -> cursorSwipe(t[1].toLong(), t[2].toFloat(), t[3].toFloat())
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

    // ================= 마우스 커서 =================
    private var cursorView: ImageView? = null
    private var cursorParams: WindowManager.LayoutParams? = null
    private var cx = -1f
    private var cy = -1f
    private val autoHide = Runnable { hideCursor() }

    private fun showCursor() {
        val s = screen()
        if (cx < 0) { cx = s.x / 2f; cy = s.y / 2f }
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (cursorView == null) {
            val v = ImageView(this).apply { setImageResource(R.drawable.cursor) }
            val size = (36 * resources.displayMetrics.density).toInt()
            val p = WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                // 터치를 가로채지 않음 → 커서 아래 앱에 클릭이 그대로 전달됨
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= 28) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            try {
                wm.addView(v, p)
                cursorView = v; cursorParams = p
            } catch (e: Exception) {
                Log.w(TAG, "cursor overlay failed", e); return
            }
        }
        cursorParams?.let {
            // 화살표 끝(이미지 왼쪽 위 약간 안쪽)이 실제 클릭 지점이 되도록 보정
            val off = 1.5f * resources.displayMetrics.density
            it.x = (cx - off).toInt(); it.y = (cy - off).toInt()
            runCatching { wm.updateViewLayout(cursorView, it) }
        }
        main.removeCallbacks(autoHide)
        main.postDelayed(autoHide, 20_000)
    }

    private fun hideCursor() {
        main.removeCallbacks(autoHide)
        cursorView?.let {
            runCatching { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) }
        }
        cursorView = null; cursorParams = null
    }

    /** dx, dy: 폰 패드 너비 기준 비율 → 이 화면의 짧은 변 길이로 환산 (가로/세로 같은 비율로 움직임) */
    private fun moveCursor(dx: Float, dy: Float) {
        val s = screen()
        if (cx < 0) { cx = s.x / 2f; cy = s.y / 2f }
        val unit = minOf(s.x, s.y).toFloat()
        cx = (cx + dx * unit).coerceIn(0f, s.x - 1f)
        cy = (cy + dy * unit).coerceIn(0f, s.y - 1f)
        showCursor()
    }

    /** 두 손가락 스크롤 = 커서 위치에서 같은 방향으로 스와이프 */
    private fun cursorSwipe(ms: Long, dx: Float, dy: Float) {
        showCursor()
        val s = screen()
        val unit = minOf(s.x, s.y) * 1.5f
        val ex = (cx + dx * unit).coerceIn(0f, s.x - 1f)
        val ey = (cy + dy * unit).coerceIn(0f, s.y - 1f)
        val path = Path().apply { moveTo(cx, cy); lineTo(ex, ey) }
        dispatch(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, ms.coerceIn(60, 1500))).build())
    }

    private fun strokeAt(x: Float, y: Float, start: Long, dur: Long) =
        GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, start, dur)

    private fun tapPx(x: Float, y: Float) =
        dispatch(GestureDescription.Builder().addStroke(strokeAt(x, y, 0, 40)).build())

    private fun doubleTapPx(x: Float, y: Float) =
        dispatch(GestureDescription.Builder().addStroke(strokeAt(x, y, 0, 40)).addStroke(strokeAt(x, y, 130, 40)).build())

    private fun dispatch(g: GestureDescription) {
        val ok = dispatchGesture(g, null, null)
        if (!ok) Log.w(TAG, "dispatchGesture rejected")
    }

    companion object {
        private const val TAG = "GestureService"
        @Volatile var instance: GestureService? = null
    }
}
