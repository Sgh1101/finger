package com.finger.remote

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 디자인 확인용 화면 캡처 (기능 테스트가 아님). 결과: app/build/screens 폴더의 png 파일
 * 실기기와 글꼴(특히 이모지)은 다를 수 있음.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xhdpi")
class ScreenshotTest {

    private val out = File("build/screens").apply { mkdirs() }

    private fun theme(mode: String, accent: String) {
        val c = ApplicationProvider.getApplicationContext<Context>()
        c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
            .putString("ui_mode", mode).putString("ui_accent", accent).commit()
        RuntimeEnvironment.setQualifiers(if (mode == "dark") "+night" else "+notnight")
    }

    private fun <T : Activity> shot(cls: Class<T>, name: String, prep: (T) -> Unit = {}) {
        val a = Robolectric.buildActivity(cls).setup().get()
        prep(a)
        val v = a.window.decorView
        v.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(v.width, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(v.height, android.view.View.MeasureSpec.EXACTLY))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val b = Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun connected(a: ControllerActivity, name: String, mode: Int) {
        a.onConnected(name)
        a.findViewById<SegmentedGroup>(R.id.modeGroup).select(mode)
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()
    }

    @Test fun mainLight() { theme("light", "pink"); shot(MainActivity::class.java, "1_main_light") }
    @Test fun mainResumeDark() {
        theme("dark", "blue")
        val c = ApplicationProvider.getApplicationContext<Context>()
        Prefs.saveTarget(c, "tcp", "192.168.0.23:47123", "1234"); Prefs.saveTargetName(c, "SM-P613")
        shot(MainActivity::class.java, "2_main_resume_dark")
    }
    @Test fun connectPad() { theme("light", "pink"); shot(ControllerActivity::class.java, "3_connect_pad") {
        it.renderPads(listOf(PadDiscovery.Pad("SM-P613", "192.168.0.23", 47123), PadDiscovery.Pad("PC DESKTOP", "192.168.0.5", 47123))) } }
    @Test fun connectPc() { theme("dark", "pink"); shot(ControllerActivity::class.java, "4_connect_pc") {
        it.renderPads(listOf(PadDiscovery.Pad("PC DESKTOP", "192.168.0.5", 47123)))
        it.findViewById<SegmentedGroup>(R.id.targetGroup).select(R.id.btnTargetPc) } }
    @Test fun connectFail() { theme("light", "pink"); shot(ControllerActivity::class.java, "5_connect_empty_open") {
        it.findViewById<android.view.View>(R.id.foldManual).performClick() } }
    @Test fun touch() { theme("dark", "pink"); shot(ControllerActivity::class.java, "6_touch_dark") { connected(it, "SM-P613", R.id.btnModeTouch) } }
    @Test fun mouse() { theme("light", "blue"); shot(ControllerActivity::class.java, "7_mouse_pc") { connected(it, "PC_DESKTOP", R.id.btnModeMouse) } }
    @Test fun buttons() { theme("light", "pink"); shot(ControllerActivity::class.java, "8_buttons") { connected(it, "SM-P613", R.id.btnModeButtons) } }
    @Test fun webtoon() { theme("light", "purple"); shot(ControllerActivity::class.java, "8_webtoon") {
        connected(it, "SM-P613", R.id.btnModeButtons); it.findViewById<SegmentedGroup>(R.id.profileGroup).select(R.id.btnProfileToon) } }
    @Test fun settings() { theme("light", "green"); shot(SettingsActivity::class.java, "9_settings") }
    @Test fun settingsDark() { theme("dark", "orange"); shot(SettingsActivity::class.java, "9_settings_dark") }
    @Test fun receiverOff() { theme("light", "pink"); shot(ReceiverActivity::class.java, "a_receiver_off") }
    @Test fun receiverOn() { theme("dark", "pink"); shot(ReceiverActivity::class.java, "a_receiver_on") {
        it.findViewById<android.view.View>(R.id.boxSetup).visibility = android.view.View.GONE
        it.findViewById<android.view.View>(R.id.boxReady).visibility = android.view.View.VISIBLE } }
    @Test @Config(qualifiers = "sw800dp-w800dp-h1280dp-mdpi") fun tabletMain() { theme("light", "pink"); shot(MainActivity::class.java, "t_main") }
    @Test @Config(qualifiers = "sw320dp-w320dp-h568dp-xhdpi", fontScale = 1.3f) fun smallBigFont() {
        theme("light", "pink"); shot(ControllerActivity::class.java, "s_buttons") { connected(it, "SM-P613", R.id.btnModeButtons) } }
}
