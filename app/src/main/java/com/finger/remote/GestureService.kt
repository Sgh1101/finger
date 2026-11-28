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
        server = RemoteServer(this, { Prefs.pin(this) }) { cmd ->
            // 홈·볼륨 같은 시스템 동작은 바로 실행하고 결과를 폰에 알려줌
            if (cmd.startsWith("SYS ") || cmd.startsWith("VOL ")) runSystemNow(cmd)
            else { main.post { execute(cmd) }; null }
        }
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
                "NEXT" -> { stopToonAuto(); navSwipe(forward = true) }
                "PREV" -> { stopToonAuto(); navSwipe(forward = false) }
                "LIKE" -> doubleTap(cfgF("t_x", 0.5f), cfgF("t_y", 0.5f))
                "PAUSE" -> tap(cfgF("t_x", 0.5f), cfgF("t_y", 0.5f))
                "CFG" -> setCfg(t[1], t.getOrElse(2) { "" })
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
                "RCLICK" -> { showCursor(); dispatch(GestureDescription.Builder().addStroke(strokeAt(cx, cy, 0, 700)).build()) } // 패드: 우클릭 = 길게 누르기
                "LCLICK" -> { showCursor(); dispatch(GestureDescription.Builder().addStroke(strokeAt(cx, cy, 0, t[1].toLong().coerceIn(500, 10_000))).build()) }
                "CSWIPE" -> cursorSwipe(t[1].toLong(), t[2].toFloat(), t[3].toFloat())
                "BACK" -> performGlobalAction(GLOBAL_ACTION_BACK)
                "HOME" -> performGlobalAction(GLOBAL_ACTION_HOME)
                // ----- 시스템 -----
                "SYS" -> system(t[1])
                "VOL" -> volume(t[1])
                // ----- 웹툰 -----
                "WAUTO" -> if (t[1] == "ON") startToonAuto() else stopToonAuto()
            }
        } catch (e: Exception) {
            Log.w(TAG, "bad command: $cmd", e)
        }
    }

    // ================= 패드 설정 (폰에서 CFG로 전송, 여기 저장) =================
    private val cfg by lazy { getSharedPreferences("padcfg", Context.MODE_PRIVATE) }
    private fun cfgF(k: String, d: Float) = cfg.getString(k, null)?.toFloatOrNull() ?: d
    private fun cfgS(k: String, d: String) = cfg.getString(k, null) ?: d

    private fun setCfg(k: String, v: String) {
        cfg.edit().putString(k, v).apply()
        if (k.startsWith("c_") && cursorView != null) { hideCursor(); showCursor() } // 커서 모양 즉시 반영
    }

    private var lastNavMs = 0L

    /** 다음/이전: 설정된 방향·길이·시간·위치로 스와이프 */
    private fun navSwipe(forward: Boolean) {
        // 연속 넘김 방지: 짧은 시간에 여러 번 들어오면 첫 번째만 실행
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastNavMs < cfgF("n_cool", 400f).toLong()) return
        lastNavMs = now
        if (cfgS("n_profile", "video") == "webtoon") { toonStep(forward); return }
        val drag = cfgS("n_mode", "fling") == "drag"
        val len = cfgF("n_len", 0.5f).coerceIn(0.1f, 0.9f)
        val ms = cfgF("n_ms", 220f).toLong()
        val c = cfgF("n_cross", 0.5f)
        val a = 0.5f + len / 2; val b = 0.5f - len / 2
        // 'up' = 손가락을 위로 쓸어서 다음 영상
        val (from, to) = when (cfgS("n_dir", "up")) {
            "left" -> (a to c) to (b to c)
            "right" -> (b to c) to (a to c)
            "down" -> (c to b) to (c to a)
            else -> (c to a) to (c to b)
        }
        val pts = if (forward) listOf(from, to) else listOf(to, from)
        if (drag) dragNoFling(pts[0], pts[1], ms) else swipe(pts, ms)
    }

    // ================= 시스템 / 볼륨 =================
    /** 결과를 돌려주는 시스템 명령 실행 (실패 시 "FAIL 이유" → 폰에 표시) */
    private fun runSystemNow(cmd: String): String? {
        val t = cmd.split(" ")
        val err = try {
            if (t[0] == "SYS") system(t[1]) else volume(t[1])
        } catch (e: Exception) {
            "${e.javaClass.simpleName}: ${e.message}"
        }
        ReceiverState.update { it.copy(lastEvent = cmd + if (err == null) " ✓" else " ✗") }
        return err?.let { "FAIL $cmd | $it" }
    }

    /** @return 실패 이유, 성공이면 null */
    private fun system(what: String): String? {
        val a = when (what) {
            "HOME" -> GLOBAL_ACTION_HOME
            "BACK" -> GLOBAL_ACTION_BACK
            "RECENTS" -> GLOBAL_ACTION_RECENTS
            "NOTIF" -> GLOBAL_ACTION_NOTIFICATIONS
            "QS" -> GLOBAL_ACTION_QUICK_SETTINGS
            "POWER" -> GLOBAL_ACTION_POWER_DIALOG
            "LOCK" -> if (Build.VERSION.SDK_INT >= 28) GLOBAL_ACTION_LOCK_SCREEN else return "Android 9 이상 필요"
            "SHOT" -> if (Build.VERSION.SDK_INT >= 28) GLOBAL_ACTION_TAKE_SCREENSHOT else return "Android 9 이상 필요"
            else -> return "모르는 명령"
        }
        return if (performGlobalAction(a)) null else "시스템이 거부함 (접근성 권한을 껐다 켜 보세요)"
    }

    /** @return 실패 이유, 성공이면 null */
    private fun volume(what: String): String? {
        val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val dir = when (what) {
            "UP" -> android.media.AudioManager.ADJUST_RAISE
            "DOWN" -> android.media.AudioManager.ADJUST_LOWER
            "MUTE" -> android.media.AudioManager.ADJUST_TOGGLE_MUTE
            else -> return "모르는 명령"
        }
        // 패드 화면에 볼륨 표시줄도 띄움. 방해 금지 모드 등에서는 SecurityException 가능 → 이유를 폰에 표시
        return try {
            am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, dir, android.media.AudioManager.FLAG_SHOW_UI)
            null
        } catch (e: SecurityException) {
            "볼륨 변경이 막혀 있음 (방해 금지 모드 확인): ${e.message}"
        }
    }

    // ================= 웹툰 =================
    /** 한 화면씩: 정해진 양만큼 관성 없이 내리거나 올림 */
    private fun toonStep(forward: Boolean) {
        val len = cfgF("w_len", 0.7f).coerceIn(0.1f, 0.9f)
        val ms = cfgF("w_ms", 400f).toLong()
        val x = cfgF("n_cross", 0.5f)
        val a = 0.5f + len / 2; val b = 0.5f - len / 2
        // 손가락을 위로 끌면 아래 내용이 올라옴 = 다음
        if (forward) dragNoFling(x to a, x to b, ms) else dragNoFling(x to b, x to a, ms)
    }

    private var toonAuto = false

    private fun startToonAuto() {
        if (toonAuto) return
        toonAuto = true
        toonCycle()
    }

    private fun stopToonAuto() { toonAuto = false }

    /**
     * 자동 스크롤: 아래(85%)에서 위(15%)로 일정 속도로 끌고, 끝에서 잠깐 멈췄다 떼고, 다시 반복.
     * 패드를 손으로 만지면 제스처가 취소됨 → 자동 스크롤 멈춤(설정에 따라).
     */
    private fun toonCycle() {
        if (!toonAuto) return
        val speed = cfgF("w_speed", 0.08f).coerceIn(0.01f, 1f)       // 화면/초
        val dist = 0.7f
        val dur = (dist / speed * 1000).toLong().coerceIn(200, 55_000)
        val x = cfgF("n_cross", 0.5f)
        val (ax, ay) = px(x, 0.85f)
        val (bx, by) = px(x, 0.15f)
        val again = { main.postDelayed({ toonCycle() }, 60) }
        val cancelled = {
            if (cfgS("w_tap_stop", "true") == "true") toonAuto = false else again()
        }
        if (Build.VERSION.SDK_INT < 26) {
            dispatchGesture(GestureDescription.Builder().addStroke(
                GestureDescription.StrokeDescription(Path().apply { moveTo(ax, ay); lineTo(bx, by) }, 0, dur)).build(),
                object : GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) { again() }
                    override fun onCancelled(g: GestureDescription?) { cancelled() }
                }, null)
            return
        }
        val move = GestureDescription.StrokeDescription(Path().apply { moveTo(ax, ay); lineTo(bx, by) }, 0, dur, true)
        dispatchGesture(GestureDescription.Builder().addStroke(move).build(), object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) {
                if (!toonAuto) {
                    // 꺼졌으면 그 자리에서 손가락만 뗌
                    dispatchGesture(GestureDescription.Builder().addStroke(
                        move.continueStroke(Path().apply { moveTo(bx, by) }, 0, 100, false)).build(), null, null)
                    return
                }
                val hold = move.continueStroke(Path().apply { moveTo(bx, by) }, 0, 120, false)
                dispatchGesture(GestureDescription.Builder().addStroke(hold).build(), object : GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) { again() }
                    override fun onCancelled(g: GestureDescription?) { cancelled() }
                }, null)
            }
            override fun onCancelled(g: GestureDescription?) { cancelled() }
        }, null)
    }

    /**
     * 관성 없는 끌기: 이동한 뒤 끝에서 손가락을 200ms 멈췄다가 뗌 → 떼는 순간 속도가 0이라
     * 일반 스크롤 화면이 끝까지 밀려가지 않고 끈 만큼만 움직임. (Android 8.0+ 이어지는 터치 사용)
     */
    private fun dragNoFling(from: Pair<Float, Float>, to: Pair<Float, Float>, ms: Long) {
        val (ax, ay) = px(from.first, from.second)
        val (bx, by) = px(to.first, to.second)
        val d = ms.coerceIn(100, 1500)
        if (Build.VERSION.SDK_INT < 26) { swipe(listOf(from, to), d * 2); return }
        val move = GestureDescription.StrokeDescription(Path().apply { moveTo(ax, ay); lineTo(bx, by) }, 0, d, true)
        dispatchGesture(GestureDescription.Builder().addStroke(move).build(), object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) {
                val hold = move.continueStroke(Path().apply { moveTo(bx, by) }, 0, 200, false)
                dispatchGesture(GestureDescription.Builder().addStroke(hold).build(), null, null)
            }
        }, null)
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

    private val tapMs get() = cfgF("t_tap_ms", 40f).toLong().coerceIn(10, 300)
    private val dgap get() = cfgF("t_dgap", 130f).toLong().coerceIn(40, 400)

    private fun tap(x: Float, y: Float) =
        dispatch(GestureDescription.Builder().addStroke(tapStroke(x, y, 0, tapMs)).build())

    /** 더블탭 = 좋아요(릴스/틱톡). 한 제스처 안에 탭 2번을 넣어 네트워크 지연과 무관하게 정확한 간격 보장 */
    private fun doubleTap(x: Float, y: Float) =
        dispatch(
            GestureDescription.Builder()
                .addStroke(tapStroke(x, y, 0, tapMs))
                .addStroke(tapStroke(x, y, tapMs + dgap, tapMs))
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
            val tint = when (cfgS("c_color", "white")) {
                "black" -> 0xFF111111.toInt(); "red" -> 0xFFFF3B3B.toInt(); "yellow" -> 0xFFFFE03B.toInt()
                "blue" -> 0xFF3B8BFF.toInt(); "green" -> 0xFF3DDC84.toInt(); else -> 0
            }
            val v = ImageView(this).apply {
                setImageResource(R.drawable.cursor)
                if (tint != 0) setColorFilter(tint, android.graphics.PorterDuff.Mode.MULTIPLY)
                alpha = cfgF("c_alpha", 1f).coerceIn(0.2f, 1f)
            }
            val size = (cfgF("c_size", 36f) * resources.displayMetrics.density).toInt()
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
        val hide = cfgF("c_hide", 20f)
        if (hide > 0) main.postDelayed(autoHide, (hide * 1000).toLong())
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
        dispatch(GestureDescription.Builder().addStroke(strokeAt(x, y, 0, tapMs)).build())

    private fun doubleTapPx(x: Float, y: Float) =
        dispatch(GestureDescription.Builder().addStroke(strokeAt(x, y, 0, tapMs)).addStroke(strokeAt(x, y, tapMs + dgap, tapMs)).build())

    private fun dispatch(g: GestureDescription) {
        val ok = dispatchGesture(g, null, null)
        if (!ok) Log.w(TAG, "dispatchGesture rejected")
    }

    companion object {
        private const val TAG = "GestureService"
        @Volatile var instance: GestureService? = null
    }
}
