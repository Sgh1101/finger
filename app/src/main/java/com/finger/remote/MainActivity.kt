package com.finger.remote

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

class MainActivity : ThemedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val controller = findViewById<View>(R.id.btnController)
        val receiver = findViewById<View>(R.id.btnReceiver)
        controller.setOnClickListener { startActivity(Intent(this, ControllerActivity::class.java)) }
        receiver.setOnClickListener { startActivity(Intent(this, ReceiverActivity::class.java)) }
        findViewById<View>(R.id.btnTheme).setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        findViewById<View>(R.id.btnResume).setOnClickListener {
            startActivity(Intent(this, ControllerActivity::class.java).putExtra(ControllerActivity.EXTRA_RESUME, true))
        }

        // 기기 크기에 맞는 역할을 위에
        val tablet = resources.configuration.smallestScreenWidthDp >= 600
        findViewById<View>(if (tablet) R.id.badgeReceiver else R.id.badgeController).visibility = View.VISIBLE
        if (tablet) (receiver.parent as ViewGroup).let { it.removeView(receiver); it.addView(receiver, 0) }

        runCatching {
            val v = packageManager.getPackageInfo(packageName, 0).versionName
            findViewById<TextView>(R.id.txtVersion).text = "버전 $v"
        }
    }

    override fun onResume() {
        super.onResume()
        // 전에 연결한 기기가 있으면 한 번에 이어서
        val name = RemoteHub.deviceName ?: Prefs.targetName(this)
        val has = Prefs.targetType(this).isNotEmpty() && name.isNotEmpty()
        findViewById<View>(R.id.btnResume).visibility = if (has) View.VISIBLE else View.GONE
        if (!has) return
        findViewById<TextView>(R.id.txtResume).text = prettyName(name)
        findViewById<TextView>(R.id.txtResumeSub).text = when {
            RemoteHub.connected -> "연결돼 있어요. 눌러서 조작하기"
            RemoteHub.reconnecting -> "다시 연결하는 중이에요"
            else -> "눌러서 바로 연결하기"
        }
    }
}

/** "PC_DESKTOP" → "DESKTOP", "SM-P613" → 그대로 */
fun prettyName(raw: String): String =
    raw.removePrefix("PC (블루투스) ").removePrefix("PC_").removePrefix("PC ").replace('_', ' ').trim().ifEmpty { raw }
