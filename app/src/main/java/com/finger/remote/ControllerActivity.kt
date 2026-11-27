package com.finger.remote

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.switchmaterial.SwitchMaterial

class ControllerActivity : AppCompatActivity(), RemoteClient.Listener, TouchPadView.Callback, MousePadView.Callback {

    private val client get() = RemoteHub.client
    private lateinit var discovery: PadDiscovery
    private val main = Handler(Looper.getMainLooper())

    private lateinit var panelConnect: View
    private lateinit var panelControl: View
    private lateinit var listPads: LinearLayout
    private lateinit var txtSearching: TextView
    private lateinit var editHost: EditText
    private lateinit var editPin: EditText
    private lateinit var btnConnect: MaterialButton
    private lateinit var txtConnMsg: TextView
    private lateinit var txtDevice: TextView
    private lateinit var touchContainer: View
    private lateinit var buttonContainer: ScrollView
    private lateinit var swAuto: SwitchMaterial
    private lateinit var txtAuto: TextView
    private lateinit var seekAuto: SeekBar
    private lateinit var swVolume: SwitchMaterial
    private lateinit var mouseContainer: View
    private lateinit var mousePadRef: MousePadView
    private val txtSens by lazy { findViewById<TextView>(R.id.txtSens) }
    private var mouseMode = false

    private lateinit var listBt: LinearLayout

    private val autoNext = object : Runnable {
        override fun run() {
            if (client.connected && swAuto.isChecked) {
                client.send("NEXT")
                main.postDelayed(this, autoMs())
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_controller)

        RemoteHub.uiListener = this
        discovery = PadDiscovery(this) { renderPads(it) }

        panelConnect = findViewById(R.id.panelConnect)
        panelControl = findViewById(R.id.panelControl)
        listPads = findViewById(R.id.listPads)
        txtSearching = findViewById(R.id.txtSearching)
        editHost = findViewById(R.id.editHost)
        editPin = findViewById(R.id.editPin)
        btnConnect = findViewById(R.id.btnConnect)
        txtConnMsg = findViewById(R.id.txtConnMsg)
        txtDevice = findViewById(R.id.txtDevice)
        touchContainer = findViewById(R.id.touchContainer)
        buttonContainer = findViewById(R.id.buttonContainer)
        swAuto = findViewById(R.id.swAuto)
        txtAuto = findViewById(R.id.txtAuto)
        seekAuto = findViewById(R.id.seekAuto)
        swVolume = findViewById(R.id.swVolume)
        mouseContainer = findViewById(R.id.mouseContainer)

        editHost.setText(Prefs.lastHost(this))
        editPin.setText(Prefs.lastPin(this))
        btnConnect.setOnClickListener { connectFromForm() }
        listBt = findViewById(R.id.listBt)
        findViewById<MaterialButton>(R.id.btnBtList).setOnClickListener { showBonded() }

        findViewById<TouchPadView>(R.id.touchPad).callback = this

        findViewById<MaterialButtonToggleGroup>(R.id.modeGroup).addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            touchContainer.visibility = if (id == R.id.btnModeTouch) View.VISIBLE else View.GONE
            mouseContainer.visibility = if (id == R.id.btnModeMouse) View.VISIBLE else View.GONE
            buttonContainer.visibility = if (id == R.id.btnModeButtons) View.VISIBLE else View.GONE
            val m = id == R.id.btnModeMouse
            if (m != mouseMode) { mouseMode = m; client.send(if (m) "CURSOR ON" else "CURSOR OFF") }
        }

        // 마우스 모드
        val mousePad = findViewById<MousePadView>(R.id.mousePad)
        mousePad.callback = this
        mousePadRef = mousePad
        // 빠른 속도 조절 (자세한 건 설정 화면) – 0.2 ~ 5.0
        val seekSens = findViewById<SeekBar>(R.id.seekSens)
        seekSens.max = 48
        seekSens.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                val v = 0.2f + p * 0.1f
                Settings.setF(this@ControllerActivity, "m_speed", v); mousePad.sensitivity = v
                txtSens.text = String.format(java.util.Locale.US, "속도 ×%.1f", v)
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        bind(R.id.btnClick) { send("CLICK") }
        bind(R.id.btnDClick) { send("DCLICK") }
        bind(R.id.btnCenter) { send("CENTER") }

        bind(R.id.btnNext) { send("NEXT") }
        bind(R.id.btnPrev) { send("PREV") }
        bind(R.id.btnLike) { send("LIKE") }
        bind(R.id.btnPause) { send("PAUSE") }
        bind(R.id.btnSettings) { startActivity(android.content.Intent(this, SettingsActivity::class.java)) }
        bind(R.id.btnSettings2) { startActivity(android.content.Intent(this, SettingsActivity::class.java)) }
        bind(R.id.btnBack) { send("BACK") }
        findViewById<MaterialButton>(R.id.btnDisconnect).setOnClickListener {
            RemoteHub.stop()
        }

        // 자동 넘기기: 3~60초
        seekAuto.max = 117
        seekAuto.progress = Settings.f(this, "g_auto").toInt() - 3
        updateAutoLabel()
        seekAuto.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) Settings.setF(this@ControllerActivity, "g_auto", (p + 3).toFloat()); updateAutoLabel()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) { restartAuto() }
        })
        swAuto.setOnCheckedChangeListener { _, _ -> restartAuto() }

        swVolume.isChecked = Settings.b(this, "g_vol")
        swVolume.setOnCheckedChangeListener { _, v -> Settings.setB(this, "g_vol", v) }

        // 이미 연결된 상태로 다시 열었으면 바로 조작 화면
        if (RemoteHub.connected) onConnected(RemoteHub.deviceName ?: "패드")
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 9)
        }
    }

    private fun updateAutoLabel() {
        txtAuto.text = "${Settings.f(this, "g_auto").toInt()}초마다 다음 영상으로 넘김"
    }

    private fun restartAuto() {
        main.removeCallbacks(autoNext)
        if (swAuto.isChecked && client.connected) {
            main.postDelayed(autoNext, autoMs())
        }
    }

    private fun autoMs() = (Settings.f(this, "g_auto") * 1000).toLong()

    /** 설정 화면에서 돌아올 때마다 최신 설정 반영 */
    private fun applySettings() {
        mousePadRef.sensitivity = Settings.f(this, "m_speed")
        mousePadRef.accel = Settings.f(this, "m_accel")
        mousePadRef.accelMax = Settings.f(this, "m_accel_max")
        mousePadRef.smoothing = Settings.f(this, "m_smooth")
        mousePadRef.tapClick = Settings.b(this, "m_tap_click")
        findViewById<SeekBar>(R.id.seekSens).progress = ((Settings.f(this, "m_speed") - 0.2f) / 0.1f).toInt()
        txtSens.text = String.format(java.util.Locale.US, "속도 ×%.1f", Settings.f(this, "m_speed"))
        swVolume.isChecked = Settings.b(this, "g_vol")
        seekAuto.progress = Settings.f(this, "g_auto").toInt() - 3
        updateAutoLabel()
        if (Settings.b(this, "g_screen_on")) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun bind(id: Int, action: () -> Unit) {
        findViewById<View>(id).setOnClickListener { action() }
    }

    private fun send(cmd: String, haptic: Boolean = true) {
        if (!client.connected && !RemoteHub.reconnecting) return
        RemoteHub.send(cmd) // 재연결 중이면 보관했다가 연결되면 전송
        if (haptic && Settings.b(this, "g_haptic")) window.decorView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        // 수동으로 넘겼으면 자동 넘기기 타이머를 다시 시작
        if (cmd == "NEXT" || cmd == "PREV") restartAuto()
    }

    // ---------- 연결 ----------
    private fun connectFromForm() {
        val raw = editHost.text.toString().trim()
        val pin = editPin.text.toString().trim()
        if (raw.isEmpty()) { txtConnMsg.text = "패드 주소를 입력하거나 목록에서 선택하세요"; return }
        if (pin.length != 4) { txtConnMsg.text = "PIN 4자리를 입력하세요"; return }
        val host = raw.substringBefore(':')
        val port = raw.substringAfter(':', "").toIntOrNull() ?: Protocol.DEFAULT_PORT

        Prefs.saveLast(this, raw, pin)
        txtConnMsg.text = ""
        btnConnect.isEnabled = false
        btnConnect.text = "연결 중…"
        RemoteHub.connectTcp(host, port, pin)
    }

    override fun onConnected(deviceName: String) {
        btnConnect.isEnabled = true
        btnConnect.text = "연결"
        txtDevice.text = "● $deviceName 에 연결됨"
        panelConnect.visibility = View.GONE
        panelControl.visibility = View.VISIBLE
        discovery.stop()
        restartAuto()
        if (mouseMode) client.send("CURSOR ON")
        txtDevice.setTextColor(getColor(R.color.ok))
        askBatteryExemption()
    }

    /** 배터리 최적화(삼성 '절전 앱')에서 빼야 백그라운드에서 끊기지 않음 → 한 번만 안내 */
    @SuppressLint("BatteryLife")
    private fun askBatteryExemption() {
        val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName) || Prefs.askedBattery(this)) return
        Prefs.setAskedBattery(this)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("백그라운드 연결 유지")
            .setMessage("화면을 끄거나 앱을 닫아도 패드 연결이 끊기지 않게 하려면 이 앱을 배터리 최적화에서 제외해야 합니다.\n\n다음 화면에서 '허용'을 눌러주세요.")
            .setPositiveButton("설정") { _, _ ->
                runCatching {
                    startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        android.net.Uri.parse("package:$packageName")))
                }
            }
            .setNegativeButton("나중에", null)
            .show()
    }

    override fun onDisconnected(reason: String) {
        btnConnect.isEnabled = true
        btnConnect.text = "연결"
        if (RemoteHub.reconnecting) {
            // 자동 재연결 중에는 조작 화면을 그대로 두고 상태만 표시
            txtDevice.text = "⟳ " + RemoteHub.statusText()
            txtDevice.setTextColor(getColor(R.color.sub))
            return
        }
        main.removeCallbacks(autoNext)
        swAuto.isChecked = false
        panelControl.visibility = View.GONE
        panelConnect.visibility = View.VISIBLE
        txtConnMsg.text = reason
        discovery.start()
    }

    // ---------- 블루투스 ----------
    private fun btPermOk() = Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(rc: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(rc, perms, res)
        if (rc == REQ_BT && btPermOk()) showBonded()
    }

    @SuppressLint("MissingPermission")
    private fun showBonded() {
        if (!btPermOk()) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT)
            return
        }
        listBt.removeAllViews()
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter == null) { txtConnMsg.text = "이 기기는 블루투스를 지원하지 않습니다"; return }
        if (!adapter.isEnabled) { txtConnMsg.text = "폰의 블루투스를 켜주세요"; return }
        val devices = adapter.bondedDevices.orEmpty()
        if (devices.isEmpty()) {
            txtConnMsg.text = "페어링된 기기가 없습니다. 설정 › 블루투스에서 패드와 먼저 페어링하세요"
            return
        }
        txtConnMsg.text = ""
        devices.forEach { d ->
            listBt.addView(MaterialButton(this).apply {
                text = "🔵 ${d.name ?: d.address}"
                isAllCaps = false
                setOnClickListener { connectBt(d) }
            })
        }
    }

    private fun connectBt(d: BluetoothDevice) {
        val pin = editPin.text.toString().trim()
        if (pin.length != 4) { txtConnMsg.text = "PIN 4자리를 먼저 입력하세요"; editPin.requestFocus(); return }
        txtConnMsg.text = "블루투스 연결 중…"
        RemoteHub.connectBt(d.address, pin)
    }

    private fun renderPads(pads: List<PadDiscovery.Pad>) {
        listPads.removeAllViews()
        txtSearching.visibility = if (pads.isEmpty()) View.VISIBLE else View.GONE
        pads.forEach { pad ->
            val b = MaterialButton(this).apply {
                text = "📲 ${pad.name}   (${pad.host})"
                isAllCaps = false
                setOnClickListener {
                    editHost.setText("${pad.host}:${pad.port}")
                    if (editPin.text.length == 4) connectFromForm() else editPin.requestFocus()
                }
            }
            listPads.addView(b)
        }
    }

    // ---------- 터치패드 콜백 ----------
    override fun onSwipe(points: List<Pair<Float, Float>>, durationMs: Long) {
        val lenK = Settings.f(this, "s_len")
        val spd = Settings.f(this, "s_speed")
        val (x0, y0) = points.first()
        val sb = StringBuilder("SWIPE ").append((durationMs / spd).toLong().coerceIn(40, 1500))
        points.forEach { (x, y) ->
            // 시작점 기준으로 거리 배율 적용
            sb.append(' ').append(Protocol.fmt(x0 + (x - x0) * lenK)).append(',').append(Protocol.fmt(y0 + (y - y0) * lenK))
        }
        send(sb.toString())
    }

    override fun onTap(x: Float, y: Float) = send("TAP ${Protocol.fmt(x)} ${Protocol.fmt(y)}")
    override fun onDoubleTap(x: Float, y: Float) = send("DTAP ${Protocol.fmt(x)} ${Protocol.fmt(y)}")
    override fun onLongPress(x: Float, y: Float, durationMs: Long) =
        send("LONG ${Protocol.fmt(x)} ${Protocol.fmt(y)} $durationMs")

    // ---------- 마우스패드 콜백 ----------
    override fun onMove(dx: Float, dy: Float) = send("MOVE ${"%.5f".format(java.util.Locale.US, dx)} ${"%.5f".format(java.util.Locale.US, dy)}", haptic = false)
    override fun onClick() = send("CLICK")
    override fun onDoubleClick() = send("DCLICK")
    override fun onLongClick(ms: Long) = send("LCLICK $ms")
    override fun onScroll(durationMs: Long, dx: Float, dy: Float) {
        val k = Settings.f(this, "m_scroll") * if (Settings.b(this, "m_scroll_invert")) -1 else 1
        val ms = (durationMs / Settings.f(this, "m_scroll_speed")).toLong()
        send("CSWIPE $ms ${"%.4f".format(java.util.Locale.US, dx * k)} ${"%.4f".format(java.util.Locale.US, dy * k)}")
    }

    // ---------- 볼륨키: 아래 = 다음, 위 = 이전 ----------
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (client.connected && swVolume.isChecked) {
            if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) &&
                event.repeatCount > 0) return true // 누르고 있는 동안 반복 입력은 무시 → 한 번 누름 = 한 개
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> { send(if (Settings.b(this, "g_vol_invert")) "PREV" else "NEXT"); return true }
                KeyEvent.KEYCODE_VOLUME_UP -> { send(if (Settings.b(this, "g_vol_invert")) "NEXT" else "PREV"); return true }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (client.connected && swVolume.isChecked &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)) return true
        return super.onKeyUp(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        applySettings()
        if (!client.connected) discovery.start()
    }

    override fun onPause() {
        super.onPause()
        discovery.stop()
    }

    companion object { private const val REQ_BT = 7 }

    override fun onDestroy() {
        // 화면을 닫아도 연결은 유지 (시계 조작용). 해제는 '연결 해제' 버튼 또는 알림에서.
        main.removeCallbacksAndMessages(null)
        if (RemoteHub.uiListener === this) RemoteHub.uiListener = null
        if (mouseMode) client.send("CURSOR OFF")
        super.onDestroy()
    }
}
