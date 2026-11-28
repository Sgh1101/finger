package com.finger.remote

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.min

/**
 * 노트북 터치패드처럼 동작하는 뷰.
 *  - 한 손가락 이동 = 커서 이동 (빠르게 움직일수록 더 멀리: 가속)
 *  - 탭 = 클릭, 두 번 탭 = 더블클릭, 길게 누르기 = 길게 클릭
 *  - 두 손가락으로 쓸기 = 커서 위치에서 스크롤(스와이프)
 */
class MousePadView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Callback {
        fun onMove(dx: Float, dy: Float)
        fun onClick()
        fun onDoubleClick()
        fun onLongClick(ms: Long)
        fun onScroll(durationMs: Long, dx: Float, dy: Float)
        /** 두 손가락 쓰는 중 실시간 이동량 (PC 휠 스크롤용) */
        fun onScrollDelta(dx: Float, dy: Float)
        /** 두 손가락 탭 = 우클릭 (노트북 터치패드와 같음) */
        fun onRightClick()
    }

    var callback: Callback? = null
    /** 커서 속도 배율 */
    var sensitivity = 1.2f
    /** 가속 강도 (0 = 가속 없음) */
    var accel = 1f
    /** 최대 가속 배수 */
    var accelMax = 3.5f
    /** 떨림 보정 0~0.8 (지수 이동 평균 가중치) */
    var smoothing = 0f
    /** 패드 탭으로 클릭할지 */
    var tapClick = true
    private var smX = 0f
    private var smY = 0f

    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var lastX = 0f
    private var lastY = 0f
    private var lastT = 0L
    private var downT = 0L
    private var travel = 0f
    private var twoFinger = false
    private var longPressing = false
    private var sx = 0f
    private var sy = 0f
    private var scrollStartT = 0L
    private var lastCx = 0f
    private var lastCy = 0f
    private var scrollMoved = 0f
    private var scrollAccX = 0f
    private var scrollAccY = 0f
    private var accX = 0f
    private var accY = 0f
    private var lastSend = 0L

    private val fingerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ThemeUtil.primary(context); alpha = 70 }
    private var fx = -1f
    private var fy = -1f

    private val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (!twoFinger && tapClick) callback?.onClick(); return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (!twoFinger && tapClick) callback?.onDoubleClick(); return true
        }
        override fun onLongPress(e: MotionEvent) {
            if (!twoFinger && travel < slop * 2) {
                longPressing = true
                performHapticFeedback(HAPTIC_FEEDBACK_ENABLED)
            }
        }
    }).apply { setIsLongpressEnabled(true) }

    private fun cx(e: MotionEvent): Float { var s = 0f; for (i in 0 until e.pointerCount) s += e.getX(i); return s / e.pointerCount }
    private fun cy(e: MotionEvent): Float { var s = 0f; for (i in 0 until e.pointerCount) s += e.getY(i); return s / e.pointerCount }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        detector.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y; lastT = e.eventTime; downT = e.eventTime
                travel = 0f; twoFinger = false; longPressing = false
                accX = 0f; accY = 0f; smX = 0f; smY = 0f
                fx = e.x; fy = e.y; invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.pointerCount == 2) {
                    twoFinger = true
                    flush()
                    sx = cx(e); sy = cy(e); scrollStartT = e.eventTime
                    lastCx = sx; lastCy = sy; scrollMoved = 0f
                    scrollAccX = 0f; scrollAccY = 0f
                }
            }
            MotionEvent.ACTION_MOVE -> {
                fx = e.x; fy = e.y; invalidate()
                if (twoFinger) {
                    if (e.pointerCount >= 2) {
                        val ncx = cx(e); val ncy = cy(e)
                        scrollAccX += (ncx - lastCx) / width; scrollAccY += (ncy - lastCy) / width
                        scrollMoved += hypot(ncx - lastCx, ncy - lastCy)
                        lastCx = ncx; lastCy = ncy
                        val now = SystemClock.uptimeMillis()
                        if (now - lastSend >= 30 && (scrollAccX != 0f || scrollAccY != 0f)) {
                            callback?.onScrollDelta(scrollAccX, scrollAccY)
                            scrollAccX = 0f; scrollAccY = 0f; lastSend = now
                        }
                    }
                    return true
                }
                val dx = e.x - lastX
                val dy = e.y - lastY
                val dt = (e.eventTime - lastT).coerceAtLeast(1)
                travel += hypot(dx, dy)
                // 가속: 천천히 = 정밀, 빠르게 = 멀리
                val speed = hypot(dx, dy) / dt          // px/ms
                val gain = min(1f + speed * 0.6f * accel, accelMax.coerceAtLeast(1f))
                val k = sensitivity * gain / width
                // 떨림 보정: 이전 움직임과 섞어서 부드럽게
                smX = smX * smoothing + dx * (1 - smoothing)
                smY = smY * smoothing + dy * (1 - smoothing)
                accX += smX * k; accY += smY * k
                lastX = e.x; lastY = e.y; lastT = e.eventTime
                val now = SystemClock.uptimeMillis()
                if (now - lastSend >= 16) flush()       // 최대 약 60회/초
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (twoFinger && e.pointerCount == 2) {
                    val ex = cx(e); val ey = cy(e)
                    val dx = (ex - sx) / width
                    val dy = (ey - sy) / width
                    if (hypot(dx, dy) > 0.03f) callback?.onScroll(e.eventTime - scrollStartT, dx, dy)
                    else if (scrollMoved < slop * 2 && e.eventTime - scrollStartT < 350) {
                        callback?.onRightClick()
                        performHapticFeedback(HAPTIC_FEEDBACK_ENABLED)
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                flush()
                if (longPressing && !twoFinger) callback?.onLongClick(e.eventTime - downT)
                fx = -1f; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { fx = -1f; invalidate() }
        }
        return true
    }

    private fun flush() {
        if (accX != 0f || accY != 0f) {
            callback?.onMove(accX, accY)
            accX = 0f; accY = 0f
        }
        lastSend = SystemClock.uptimeMillis()
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (fx >= 0) c.drawCircle(fx, fy, 70f, fingerPaint)
    }
}
