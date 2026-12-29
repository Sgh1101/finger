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
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

class ReceiverActivity : ThemedActivity() {

    private lateinit var txtSub: TextView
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
        txtSub = findViewById(R.id.txtStatusSub)
        txtPin = findViewById(R.id.txtPin)
        txtAddr = findViewById(R.id.txtAddr)
        txtStatus = findViewById(R.id.txtStatus)
        txtBt = findViewById(R.id.txtBt)
        btnBtPerm = findViewById(R.id.btnBtPerm)
        btnBtPerm.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 31) requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
        }

        findViewById<View>(R.id.btnUp).setOnClickListener { finish() }
        setupFold(findViewById(R.id.foldRestricted), findViewById(R.id.foldRestrictedBody))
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
        // 켜기 전에는 켜는 방법만, 켠 뒤에는 PIN만 보여 줌
        findViewById<View>(R.id.boxSetup).visibility = if (on) View.GONE else View.VISIBLE
        findViewById<View>(R.id.boxReady).visibility = if (on) View.VISIBLE else View.GONE

        txtPin.text = Prefs.pin(this)
        txtPin.contentDescription = "PIN " + Prefs.pin(this).toCharArray().joinToString(" ")
        val port = if (s.serverPort > 0) s.serverPort else Protocol.DEFAULT_PORT
        val ip = Protocol.wifiIpv4()
        txtAddr.text = if (ip == null) "Wi-Fi에 연결돼 있지 않아요" else "주소 $ip:$port"

        btnBtPerm.visibility = if (btPermOk()) View.GONE else View.VISIBLE
        txtBt.text = when {
            !btPermOk() -> "Wi-Fi가 없을 때 쓰려면 권한을 허용해 주세요."
            s.btRunning -> "페어링한 폰의 연결을 기다리고 있어요."
            else -> "Wi-Fi가 없을 때 쓰려면 블루투스를 켜 주세요."
        }

        val (title, sub, color) = when {
            !on -> Triple("한 가지만 켜면 돼요", "켜고 나면 폰에 넣을 PIN이 나와요.", R.color.warn)
            !s.serverRunning -> Triple("준비하고 있어요", "잠시만 기다려 주세요.", R.color.warn)
            s.clients == 0 -> Triple("폰을 기다리고 있어요", "폰에서 [리모컨]을 고르고 이 태블릿을 눌러 주세요.", R.color.warn)
            else -> Triple("폰 ${s.clients}대와 연결됐어요", if (s.lastEvent.isNotEmpty()) "최근 동작: ${s.lastEvent}" else "이제 폰으로 넘겨 보세요.", R.color.ok)
        }
        txtStatus.text = title
        txtSub.text = sub
        findViewById<View>(R.id.dotStatus).background.mutate().setTint(ContextCompat.getColor(this, color))
    }
}
