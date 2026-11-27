package com.finger.remote

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

class ReceiverActivity : AppCompatActivity() {

    private lateinit var txtService: TextView
    private lateinit var txtPin: TextView
    private lateinit var txtAddr: TextView
    private lateinit var txtStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_receiver)
        txtService = findViewById(R.id.txtService)
        txtPin = findViewById(R.id.txtPin)
        txtAddr = findViewById(R.id.txtAddr)
        txtStatus = findViewById(R.id.txtStatus)

        findViewById<MaterialButton>(R.id.btnAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<MaterialButton>(R.id.btnAppInfo).setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        }
        findViewById<MaterialButton>(R.id.btnNewPin).setOnClickListener {
            Prefs.newPin(this)
            render(ReceiverState.state)
        }
    }

    override fun onResume() {
        super.onResume()
        ReceiverState.listener = { render(it) }
        render(ReceiverState.state)
    }

    override fun onPause() {
        super.onPause()
        ReceiverState.listener = null
    }

    /** 시스템 설정에서 실제로 우리 접근성 서비스가 켜져 있는지 확인 */
    private fun accessibilityEnabled(): Boolean {
        val me = ComponentName(this, GestureService::class.java).flattenToString()
        val list = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return list.split(':').any { it.equals(me, ignoreCase = true) }
    }

    private fun render(s: ReceiverState.State) {
        val on = accessibilityEnabled() && GestureService.instance != null
        txtService.text = if (on) "✅ 켜짐 – 준비 완료" else "❌ 꺼짐 – 아래 버튼으로 켜주세요"
        txtService.setTextColor(ContextCompat.getColor(this, if (on) R.color.ok else R.color.bad))

        txtPin.text = Prefs.pin(this)
        val port = if (s.serverPort > 0) s.serverPort else Protocol.DEFAULT_PORT
        val ips = Protocol.localIpv4()
        txtAddr.text = if (ips.isEmpty()) "Wi-Fi에 연결되어 있지 않습니다"
        else "주소: " + ips.joinToString("  /  ") { "$it:$port" }

        txtStatus.text = when {
            !on -> "접근성을 켜면 서버가 시작됩니다"
            !s.serverRunning -> "서버 시작 중…"
            s.clients == 0 -> "🟡 폰 연결 대기 중"
            else -> "🟢 폰 ${s.clients}대 연결됨" + if (s.lastEvent.isNotEmpty()) "\n최근: ${s.lastEvent}" else ""
        }
    }
}
