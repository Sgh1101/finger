package com.finger.remote

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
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
    private lateinit var txtBt: TextView
    private lateinit var btnBtPerm: MaterialButton

    private fun btPermOk() = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_receiver)
        txtService = findViewById(R.id.txtService)
        txtPin = findViewById(R.id.txtPin)
        txtAddr = findViewById(R.id.txtAddr)
        txtStatus = findViewById(R.id.txtStatus)
        txtBt = findViewById(R.id.txtBt)
        btnBtPerm = findViewById(R.id.btnBtPerm)
        btnBtPerm.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 31) requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
        }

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
        if (btPermOk()) GestureService.instance?.startBluetooth() // 블루투스를 나중에 켰을 때도 시작
        render(ReceiverState.state)
    }

    override fun onRequestPermissionsResult(rc: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(rc, perms, res)
        if (btPermOk()) GestureService.instance?.startBluetooth()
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

        btnBtPerm.visibility = if (btPermOk()) android.view.View.GONE else android.view.View.VISIBLE
        txtBt.text = when {
            !btPermOk() -> "🔵 블루투스: 권한 필요 (아래 버튼)"
            s.btRunning -> "🔵 블루투스 연결 대기 중 (폰과 페어링 필요)"
            else -> "🔵 블루투스: 꺼져 있음 (Wi-Fi가 안 되면 블루투스를 켜세요)"
        }

        txtStatus.text = when {
            !on -> "접근성을 켜면 서버가 시작됩니다"
            !s.serverRunning -> "서버 시작 중…"
            s.clients == 0 -> "🟡 폰 연결 대기 중"
            else -> "🟢 폰 ${s.clients}대 연결됨" + if (s.lastEvent.isNotEmpty()) "\n최근: ${s.lastEvent}" else ""
        }
    }
}
