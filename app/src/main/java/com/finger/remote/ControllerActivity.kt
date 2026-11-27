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

class ControllerActivity : AppCompatActivity(), RemoteClient.Listener, TouchPadView.Callback {

    private lateinit var client: RemoteClient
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

    private var userDisconnected = false
    private var lastHost = ""
    private var lastPort = Protocol.DEFAULT_PORT
    private var lastPin = ""
    private var lastBt: BluetoothDevice? = null
    private lateinit var listBt: LinearLayout

    private val autoNext = object : Runnable {
        override fun run() {
            if (client.connected && swAuto.isChecked) {
                client.send("NEXT")
                main.postDelayed(this, Prefs.autoSec(this@ControllerActivity) * 1000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_controller)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        client = RemoteClient(this)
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

        editHost.setText(Prefs.lastHost(this))
        editPin.setText(Prefs.lastPin(this))
        btnConnect.setOnClickListener { connectFromForm() }
        listBt = findViewById(R.id.listBt)
        findViewById<MaterialButton>(R.id.btnBtList).setOnClickListener { showBonded() }

        findViewById<TouchPadView>(R.id.touchPad).callback = this

        findViewById<MaterialButtonToggleGroup>(R.id.modeGroup).addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val touch = id == R.id.btnModeTouch
            touchContainer.visibility = if (touch) View.VISIBLE else View.GONE
            buttonContainer.visibility = if (touch) View.GONE else View.VISIBLE
        }

        bind(R.id.btnNext) { send("NEXT") }
        bind(R.id.btnPrev) { send("PREV") }
        bind(R.id.btnLike) { send("DTAP 0.5000 0.5000") }
        bind(R.id.btnPause) { send("TAP 0.5000 0.5000") }
        bind(R.id.btnBack) { send("BACK") }
        findViewById<MaterialButton>(R.id.btnDisconnect).setOnClickListener {
            userDisconnected = true
            client.disconnect()
        }

        // 자동 넘기기: 3~60초
        seekAuto.progress = Prefs.autoSec(this) - 3
        updateAutoLabel()
        seekAuto.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                Prefs.setAutoSec(this@ControllerActivity, p + 3); updateAutoLabel()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) { restartAuto() }
        })
        swAuto.setOnCheckedChangeListener { _, _ -> restartAuto() }

        swVolume.isChecked = Prefs.volumeKeys(this)
        swVolume.setOnCheckedChangeListener { _, v -> Prefs.setVolumeKeys(this, v) }
    }

    private fun updateAutoLabel() {
        txtAuto.text = "${Prefs.autoSec(this)}초마다 다음 영상으로 넘김"
    }

    private fun restartAuto() {
        main.removeCallbacks(autoNext)
        if (swAuto.isChecked && client.connected) {
            main.postDelayed(autoNext, Prefs.autoSec(this) * 1000L)
        }
    }

    private fun bind(id: Int, action: () -> Unit) {
        findViewById<View>(id).setOnClickListener { action() }
    }

    private fun send(cmd: String) {
        if (!client.connected) return
        client.send(cmd)
        window.decorView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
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
        lastHost = host; lastPort = port; lastPin = pin; lastBt = null
        Prefs.saveLast(this, raw, pin)
        txtConnMsg.text = ""
        btnConnect.isEnabled = false
        btnConnect.text = "연결 중…"
        userDisconnected = false
        client.connect(host, port, pin)
    }

    override fun onConnected(deviceName: String) {
        btnConnect.isEnabled = true
        btnConnect.text = "연결"
        txtDevice.text = "● $deviceName 에 연결됨"
        panelConnect.visibility = View.GONE
        panelControl.visibility = View.VISIBLE
        discovery.stop()
        restartAuto()
    }

    override fun onDisconnected(reason: String) {
        btnConnect.isEnabled = true
        btnConnect.text = "연결"
        main.removeCallbacks(autoNext)
        swAuto.isChecked = false
        val wasControlling = panelControl.visibility == View.VISIBLE
        panelControl.visibility = View.GONE
        panelConnect.visibility = View.VISIBLE
        txtConnMsg.text = reason
        discovery.start()
        // 조작 중 예기치 않게 끊겼으면 한 번 자동 재연결
        if (wasControlling && !userDisconnected && (lastHost.isNotEmpty() || lastBt != null)) {
            txtConnMsg.text = "$reason – 재연결 시도 중…"
            main.postDelayed({
                if (!client.connected && !userDisconnected) {
                    val bt = lastBt
                    if (bt != null) client.connectBluetooth(bt, lastPin)
                    else client.connect(lastHost, lastPort, lastPin)
                }
            }, 1500)
        }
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
        lastBt = d; lastPin = pin; lastHost = ""
        txtConnMsg.text = "블루투스 연결 중…"
        userDisconnected = false
        client.connectBluetooth(d, pin)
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
        val sb = StringBuilder("SWIPE ").append(durationMs.coerceIn(40, 1500))
        points.forEach { (x, y) -> sb.append(' ').append(Protocol.fmt(x)).append(',').append(Protocol.fmt(y)) }
        send(sb.toString())
    }

    override fun onTap(x: Float, y: Float) = send("TAP ${Protocol.fmt(x)} ${Protocol.fmt(y)}")
    override fun onDoubleTap(x: Float, y: Float) = send("DTAP ${Protocol.fmt(x)} ${Protocol.fmt(y)}")
    override fun onLongPress(x: Float, y: Float, durationMs: Long) =
        send("LONG ${Protocol.fmt(x)} ${Protocol.fmt(y)} $durationMs")

    // ---------- 볼륨키: 아래 = 다음, 위 = 이전 ----------
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (client.connected && swVolume.isChecked) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> { send("NEXT"); return true }
                KeyEvent.KEYCODE_VOLUME_UP -> { send("PREV"); return true }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        if (!client.connected) discovery.start()
    }

    override fun onPause() {
        super.onPause()
        discovery.stop()
    }

    companion object { private const val REQ_BT = 7 }

    override fun onDestroy() {
        userDisconnected = true
        main.removeCallbacksAndMessages(null)
        client.disconnect(silent = true)
        super.onDestroy()
    }
}
