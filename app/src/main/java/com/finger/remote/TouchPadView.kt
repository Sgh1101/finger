package com.finger.remote

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * 폰의 터치패드. 여기서 한 스와이프·탭·더블탭·길게누르기를
 * 0~1 정규화 좌표로 바꿔 패드 화면에 그대로 재생합니다.
 * 스와이프는 손가락 궤적 + 실제 걸린 시간을 보내므로 "빠르게 튕기기"의 속도감까지 재현됩니다.
 */
class TouchPadView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Callback {
        fun onSwipe(points: List<Pair<Float, Float>>, durationMs: Long)
        fun onTap(x: Float, y: Float)
        fun onDoubleTap(x: Float, y: Float)
        fun onLongPress(x: Float, y: Float, durationMs: Long)
    }

    var callback: Callback? = null

    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 1.5f
    private val pts = ArrayList<Triple<Float, Float, Long>>()
    private var downTime = 0L
    private var longPressing = false
    private val trail = Path()
    private var trailAlpha = 0

    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 14f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#FF3D6E")
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4D8BFF") }
    private var dotX = -1f
    private var dotY = -1f
    private var dotAlpha = 0

    private val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            callback?.onTap(nx(e.x), ny(e.y)); flash(e.x, e.y); return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            callback?.onDoubleTap(nx(e.x), ny(e.y)); flash(e.x, e.y); return true
        }
        override fun onLongPress(e: MotionEvent) {
            longPressing = true
            performHapticFeedback(HAPTIC_FEEDBACK_ENABLED)
        }
    })

    private fun nx(x: Float) = (x / width).coerceIn(0f, 1f)
    private fun ny(y: Float) = (y / height).coerceIn(0f, 1f)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        detector.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pts.clear(); longPressing = false
                downTime = e.eventTime
                pts.add(Triple(e.x, e.y, e.eventTime))
                trail.reset(); trail.moveTo(e.x, e.y); trailAlpha = 255
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                for (h in 0 until e.historySize) {
                    pts.add(Triple(e.getHistoricalX(h), e.getHistoricalY(h), e.getHistoricalEventTime(h)))
                }
                pts.add(Triple(e.x, e.y, e.eventTime))
                trail.lineTo(e.x, e.y)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                pts.add(Triple(e.x, e.y, e.eventTime))
                val first = pts.first()
                val moved = pts.maxOf { hypot(it.first - first.first, it.second - first.second) }
                val dur = e.eventTime - downTime
                if (moved > slop) {
                    callback?.onSwipe(sample(pts), dur)
                } else if (longPressing) {
                    callback?.onLongPress(nx(first.first), ny(first.second), dur)
                    flash(first.first, first.second)
                }
                // 탭/더블탭은 GestureDetector가 처리
                fadeTrail()
            }
            MotionEvent.ACTION_CANCEL -> { pts.clear(); fadeTrail() }
        }
        return true
    }

    /** 궤적을 최대 16개 점으로 줄여서 전송(시간 기준 균등 샘플링) */
    private fun sample(src: List<Triple<Float, Float, Long>>): List<Pair<Float, Float>> {
        if (src.size <= 16) return src.map { nx(it.first) to ny(it.second) }
        val out = ArrayList<Pair<Float, Float>>()
        val step = (src.size - 1) / 15f
        for (i in 0 until 16) {
            val p = src[(i * step).toInt().coerceAtMost(src.size - 1)]
            out.add(nx(p.first) to ny(p.second))
        }
        val last = src.last()
        out[out.size - 1] = nx(last.first) to ny(last.second)
        return out
    }

    private fun flash(x: Float, y: Float) {
        dotX = x; dotY = y; dotAlpha = 255
        invalidate()
    }

    private fun fadeTrail() {
        postOnAnimation(object : Runnable {
            override fun run() {
                trailAlpha = (trailAlpha - 25).coerceAtLeast(0)
                invalidate()
                if (trailAlpha > 0) postOnAnimation(this)
            }
        })
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (trailAlpha > 0) {
            trailPaint.alpha = trailAlpha
            c.drawPath(trail, trailPaint)
        }
        if (dotAlpha > 0) {
            dotPaint.alpha = dotAlpha
            c.drawCircle(dotX, dotY, 48f, dotPaint)
            dotAlpha = (dotAlpha - 20).coerceAtLeast(0)
            postInvalidateOnAnimation()
        }
    }
}
