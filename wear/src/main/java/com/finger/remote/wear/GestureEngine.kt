package com.finger.remote.wear

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 시계 센서로 손동작 감지 (안드로이드 의존성 없는 순수 로직 → 단위 테스트 가능)
 *
 * 1) 두 번 집기(검지·엄지를 톡톡 두 번 맞대기)
 *    손가락이 부딪힐 때 손목에 짧은 진동(가속도 스파이크)이 생김.
 *    중력 성분을 빼고(고역 통과) 크기가 임계값을 넘는 짧은 피크가 0.09~0.5초 간격으로 2번 → 감지.
 *    팔 전체를 움직이는 중(자이로 큼)이거나 걷기처럼 계속 흔들리는 중이면 무시 → 오작동 감소.
 *
 * 2) 손목 돌리기(빠르게 손목을 바깥/안쪽으로 튕기기)
 *    시계의 X축(팔 방향) 회전 속도가 임계값을 넘으면 감지. 방향에 따라 다음/이전.
 */
class GestureEngine(private val onGesture: (Gesture) -> Unit) {

    enum class Gesture { DOUBLE_PINCH, FLICK_OUT, FLICK_IN }

    var pinchEnabled = true
    var flickEnabled = true
    var invertFlick = false
    /** m/s². 작을수록 민감 */
    var pinchThreshold = 2.5f
    /** rad/s. 작을수록 민감 */
    var flickThreshold = 6f

    /** 화면 표시용 최근 값 */
    var lastAccelMag = 0f; private set
    var lastGyroX = 0f; private set

    private var gx = 0f; private var gy = 0f; private var gz = 0f
    private var gravityInit = false
    private val peaks = ArrayDeque<Long>()
    private var candidateMs = -1L
    private var lastGyroBusyMs = -10_000L
    private var lastActionMs = -10_000L

    fun onAccel(tMs: Long, x: Float, y: Float, z: Float) {
        if (!gravityInit) { gx = x; gy = y; gz = z; gravityInit = true; return }
        // 저역 통과로 중력 추정 → 빼면 순간 진동만 남음
        val a = 0.1f
        gx += a * (x - gx); gy += a * (y - gy); gz += a * (z - gz)
        val hx = x - gx; val hy = y - gy; val hz = z - gz
        val mag = sqrt(hx * hx + hy * hy + hz * hz)
        lastAccelMag = mag
        if (!pinchEnabled) return

        while (peaks.isNotEmpty() && tMs - peaks.first() > 1500) peaks.removeFirst()

        // 피크 검출 (한 번 톡 = 하나의 피크, 70ms 안의 진동은 같은 톡으로 봄)
        val last = peaks.lastOrNull() ?: -10_000L
        if (mag > pinchThreshold && tMs - last > 70) {
            val armMoving = tMs - lastGyroBusyMs < 150
            peaks.addLast(tMs)
            if (armMoving) { candidateMs = -1; return }
            if (candidateMs > 0) { candidateMs = -1; return } // 3번째 피크 → 흔들림으로 보고 취소
            val n = peaks.size
            if (n >= 2) {
                val p1 = peaks.elementAt(n - 2)
                val gap = tMs - p1
                val before = if (n >= 3) peaks.elementAt(n - 3) else -10_000L
                // 두 톡 간격 0.09~0.5초, 첫 톡 전 0.3초는 조용해야 함
                if (gap in 90..500 && p1 - before > 300) candidateMs = tMs
            }
        }
        // 두 번째 톡 뒤 0.2초 동안 추가 진동이 없으면 확정
        if (candidateMs > 0 && tMs - candidateMs >= 200) {
            candidateMs = -1
            if (tMs - lastActionMs > 600) fire(tMs, Gesture.DOUBLE_PINCH)
        }
    }

    fun onGyro(tMs: Long, x: Float, y: Float, z: Float) {
        lastGyroX = x
        val mag = sqrt(x * x + y * y + z * z)
        if (mag > 1.5f) lastGyroBusyMs = tMs
        if (!flickEnabled || tMs - lastActionMs < 800) return
        if (abs(x) > flickThreshold) {
            val out = (x > 0) != invertFlick
            candidateMs = -1
            fire(tMs, if (out) Gesture.FLICK_OUT else Gesture.FLICK_IN)
        }
    }

    private fun fire(tMs: Long, g: Gesture) {
        lastActionMs = tMs
        onGesture(g)
    }
}
