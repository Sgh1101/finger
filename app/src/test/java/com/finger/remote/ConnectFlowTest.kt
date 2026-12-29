package com.finger.remote

import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** 태블릿 고르기 → PIN → 연결/실패/취소 흐름 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConnectFlowTest {
    private val app get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun open() = Robolectric.buildActivity(ControllerActivity::class.java).setup().get()
    private val pad = PadDiscovery.Pad("SM-P613", "127.0.0.1", 1)
    private fun ControllerActivity.vis(id: Int) = findViewById<View>(id).visibility == View.VISIBLE
    private fun tapPad(a: ControllerActivity) { a.renderPads(listOf(pad)); a.findViewById<LinearLayout>(R.id.listPads).getChildAt(0).performClick() }
    private fun edits(v: View): List<EditText> = when (v) {
        is EditText -> listOf(v)
        is android.view.ViewGroup -> (0 until v.childCount).flatMap { edits(v.getChildAt(it)) }
        else -> emptyList()
    }
    private fun typePin(p: String) = edits(ShadowDialog.getLatestDialog().window!!.decorView).first().setText(p)

    @Test fun pinIsAskedOnceThenRemembered() {
        val a = open(); tapPad(a)
        assertTrue(ShadowDialog.getLatestDialog().isShowing)
        typePin("1234")
        assertFalse(ShadowDialog.getLatestDialog().isShowing)
        assertTrue(a.vis(R.id.boxTrying))
        assertEquals("", Prefs.pinFor(app, "SM-P613")) // 성공하기 전에는 기억하지 않음
        a.onConnected("SM-P613")
        assertEquals("1234", Prefs.pinFor(app, "SM-P613"))
        assertTrue(a.vis(R.id.panelControl))
    }

    @Test fun wrongPinAsksAgain() {
        Prefs.savePinFor(app, "SM-P613", "9999")
        val a = open(); tapPad(a)
        assertTrue(a.vis(R.id.boxTrying))
        a.onDisconnected("PIN이 달라요")
        assertEquals("", Prefs.pinFor(app, "SM-P613"))
        assertTrue(ShadowDialog.getLatestDialog().isShowing)
    }

    @Test fun cancelReturnsQuietly() {
        Prefs.savePinFor(app, "SM-P613", "1234")
        val a = open(); tapPad(a)
        a.findViewById<View>(R.id.btnCancelTry).performClick()
        a.onDisconnected("연결하지 못했어요") // 취소 뒤 늦게 온 실패
        assertFalse(a.vis(R.id.boxTrying)); assertFalse(a.vis(R.id.txtConnMsg))
        assertFalse(Prefs.autoReconnect(app))
    }

    @Test fun disconnectWhileReconnectingGoesBack() {
        val a = open(); a.onConnected("SM-P613")
        a.findViewById<View>(R.id.btnDisconnect).performClick()
        assertTrue(a.vis(R.id.panelConnect)); assertFalse(a.vis(R.id.panelControl))
    }

    @Test fun pcStartsInMouseMode() {
        val a = open(); a.onConnected("PC DESKTOP")
        assertEquals(R.id.btnModeMouse, a.findViewById<SegmentedGroup>(R.id.modeGroup).checkedId)
        assertTrue(a.vis(R.id.mouseContainer)); assertTrue(a.vis(R.id.btnKeyboard)); assertFalse(a.vis(R.id.profileGroup))
        assertEquals("DESKTOP", a.findViewById<TextView>(R.id.txtDevice).text.toString())
    }
}
