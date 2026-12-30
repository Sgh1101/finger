package com.finger.remote.wear

import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 둥근 화면에서 버튼이 잘리지 않는지 확인하고 build/screens 에 그림을 남김 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w226dp-h226dp-round-watch-xhdpi")
class WatchScreenshotTest {
    @Test fun watch() {
        val a = Robolectric.buildActivity(WatchActivity::class.java).setup().get()
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/screens").mkdirs()
        File("build/screens/watch.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val s = a.findViewById<android.view.View>(R.id.btnSettings)
        assertTrue(s.bottom <= a.findViewById<android.view.View>(R.id.root).height)
    }
}
