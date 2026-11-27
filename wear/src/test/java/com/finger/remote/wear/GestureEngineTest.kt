package com.finger.remote.wear

import com.finger.remote.wear.GestureEngine.Gesture
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sin

class GestureEngineTest {

    private fun engine(out: MutableList<Gesture>) = GestureEngine { out += it }

    /** 100Hz로 정지 상태(중력만) 샘플 */
    private fun still(e: GestureEngine, from: Long, to: Long) {
        var t = from
        while (t < to) { e.onAccel(t, 0f, 0f, 9.81f); e.onGyro(t, 0f, 0f, 0f); t += 10 }
    }

    private fun tap(e: GestureEngine, t: Long, strength: Float = 6f) {
        e.onAccel(t, strength, 0f, 9.81f); e.onGyro(t, 0.1f, 0f, 0f)
        e.onAccel(t + 10, -strength * 0.5f, 0f, 9.81f); e.onGyro(t + 10, 0f, 0f, 0f)
    }

    @Test fun doublePinchDetected() {
        val out = mutableListOf<Gesture>(); val e = engine(out)
        still(e, 0, 1000); tap(e, 1000); still(e, 1020, 1250); tap(e, 1250); still(e, 1270, 2000)
        assertEquals(listOf(Gesture.DOUBLE_PINCH), out)
    }

    @Test fun singlePinchIgnored() {
        val out = mutableListOf<Gesture>(); val e = engine(out)
        still(e, 0, 1000); tap(e, 1000); still(e, 1020, 3000)
        assertEquals(emptyList<Gesture>(), out)
    }

    @Test fun tapsTooFarApartIgnored() {
        val out = mutableListOf<Gesture>(); val e = engine(out)
        still(e, 0, 1000); tap(e, 1000); still(e, 1020, 1800); tap(e, 1800); still(e, 1820, 3000)
        assertEquals(emptyList<Gesture>(), out)
    }

    @Test fun walkingShakeIgnored() {
        // 계속 흔들리는 상태(걷기/뛰기)에서는 감지하지 않아야 함
        val out = mutableListOf<Gesture>(); val e = engine(out)
        still(e, 0, 500)
        var t = 500L
        while (t < 5000) {
            val v = 6f * sin(t / 1000.0 * 2 * Math.PI * 4).toFloat() // 4Hz 흔들림
            e.onAccel(t, v, v * 0.5f, 9.81f); e.onGyro(t, 0.3f, 0.2f, 0f); t += 10
        }
        assertEquals(emptyList<Gesture>(), out)
    }

    @Test fun pinchIgnoredWhileArmSwinging() {
        val out = mutableListOf<Gesture>(); val e = engine(out)
        e.flickEnabled = false
        still(e, 0, 1000)
        e.onGyro(995, 0f, 3f, 0f); tap(e, 1000); e.onGyro(1240, 0f, 3f, 0f); tap(e, 1250); still(e, 1270, 2000)
        assertEquals(emptyList<Gesture>(), out)
    }

    @Test fun flickDirections() {
        val out = mutableListOf<Gesture>(); val e = engine(out)
        still(e, 0, 500)
        e.onGyro(500, 8f, 0f, 0f); e.onGyro(510, -7f, 0f, 0f) // 튕기고 되돌아옴 → 한 번만
        still(e, 520, 2000)
        e.onGyro(2000, -8f, 0f, 0f); still(e, 2010, 3000)
        assertEquals(listOf(Gesture.FLICK_OUT, Gesture.FLICK_IN), out)
    }

    @Test fun flickInvert() {
        val out = mutableListOf<Gesture>(); val e = engine(out)
        e.invertFlick = true
        still(e, 0, 500); e.onGyro(500, 8f, 0f, 0f); still(e, 510, 1500)
        assertEquals(listOf(Gesture.FLICK_IN), out)
    }

    @Test fun disabledPinch() {
        val out = mutableListOf<Gesture>(); val e = engine(out)
        e.pinchEnabled = false
        still(e, 0, 1000); tap(e, 1000); still(e, 1020, 1250); tap(e, 1250); still(e, 1270, 2000)
        assertEquals(emptyList<Gesture>(), out)
    }

    @Test fun triplePinchIgnored() {
        val out = mutableListOf<Gesture>(); val e = engine(out)
        still(e, 0, 1000); tap(e, 1000); still(e, 1020, 1200); tap(e, 1200); still(e, 1220, 1350)
        tap(e, 1350); still(e, 1370, 2500)
        assertEquals(emptyList<Gesture>(), out)
    }

    @Test fun twoDoublePinchesInARow() {
        val out = mutableListOf<Gesture>(); val e = engine(out)
        still(e, 0, 1000); tap(e, 1000); still(e, 1020, 1200); tap(e, 1200); still(e, 1220, 2500)
        tap(e, 2500); still(e, 2520, 2700); tap(e, 2700); still(e, 2720, 3500)
        assertEquals(listOf(Gesture.DOUBLE_PINCH, Gesture.DOUBLE_PINCH), out)
    }
}
