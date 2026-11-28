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
            android.view.View.MeasureSpec.makeMeasureSpec(v.width.coerceAtLeast(780), android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(v.height.coerceAtLeast(1688), android.view.View.MeasureSpec.EXACTLY))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val b = Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun mainLightPink() { theme("light", "pink"); shot(MainActivity::class.java, "main_light_pink") }
    @Test fun mainDarkBlue() { theme("dark", "blue"); shot(MainActivity::class.java, "main_dark_blue") }
    @Test fun controllerLightGreen() { theme("light", "green"); shot(ControllerActivity::class.java, "controller_connect_light_green") }
    @Test fun controllerDarkPurple() {
        theme("dark", "purple")
        shot(ControllerActivity::class.java, "controller_control_dark_purple") {
            it.findViewById<android.view.View>(R.id.panelConnect).visibility = android.view.View.GONE
            it.findViewById<android.view.View>(R.id.panelControl).visibility = android.view.View.VISIBLE
            it.findViewById<android.widget.TextView>(R.id.txtDevice).text = "● SM-P613 에 연결됨"
        }
    }
    @Test fun buttonsLightOrange() {
        theme("light", "orange")
        shot(ControllerActivity::class.java, "controller_buttons_light_orange") {
            it.findViewById<android.view.View>(R.id.panelConnect).visibility = android.view.View.GONE
            it.findViewById<android.view.View>(R.id.panelControl).visibility = android.view.View.VISIBLE
            it.findViewById<com.google.android.material.button.MaterialButtonToggleGroup>(R.id.modeGroup).check(R.id.btnModeButtons)
        }
    }
    @Test fun settingsDarkMono() { theme("dark", "mono"); shot(SettingsActivity::class.java, "settings_dark_mono") }
    @Test fun receiverLightBlue() { theme("light", "blue"); shot(ReceiverActivity::class.java, "receiver_light_blue") }
}
