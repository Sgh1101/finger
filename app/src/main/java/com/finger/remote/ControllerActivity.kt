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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial

class ControllerActivity : ThemedActivity(), RemoteClient.Listener, TouchPadView.Callback, MousePadView.Callback {

    private val client get() = RemoteHub.client
    private lateinit var discovery: PadDiscovery
    private val main = Handler(Looper.getMainLooper())

    private lateinit var panelConnect: View
    private lateinit var panelControl: View
    private lateinit var listPads: LinearLayout
    private lateinit var txtSearching: View
    private lateinit var listPcs: LinearLayout
    private lateinit var txtHidStatus: TextView
    private lateinit var modeGroup: SegmentedGroup
    private lateinit var targetGroup: SegmentedGroup
    private lateinit var profileGroup: SegmentedGroup
    /** 지금 연결을 시도하는 기기: 이름, PIN을 기억할 열쇠, PIN, PIN으로 다시 연결하는 방법 */
    private class Attempt(val name: String, val key: String, val pin: String, val dial: (String) -> Unit)
    private var attempt: Attempt? = null
    private var pinDialog: androidx.appcompat.app.AlertDialog? = null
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
            if (RemoteHub.connected && swAuto.isChecked) {
                RemoteHub.send("NEXT")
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
        listPcs = findViewById(R.id.listPcs)
        txtHidStatus = findViewById(R.id.txtHidStatus)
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
        // 블루투스 마우스
        findViewById<MaterialButton>(R.id.btnHidPair).setOnClickListener { hidPair() }
        findViewById<MaterialButton>(R.id.btnHidList).setOnClickListener { hidList() }
        findViewById<MaterialButton>(R.id.btnHidScan).setOnClickListener { hidScan() }
        findViewById<MaterialButton>(R.id.btnHidDiag).setOnClickListener { copyDiagnostics() }
        RemoteHub.hidStatus = { msg -> runOnUiThread { hidSay(msg); updateHidCheck() } }
        updateHidCheck()

        findViewById<TouchPadView>(R.id.touchPad).callback = this

        modeGroup = findViewById(R.id.modeGroup)
        targetGroup = findViewById(R.id.targetGroup)
        profileGroup = findViewById(R.id.profileGroup)
        modeGroup.onSelect = { showMode(it) }
        targetGroup.onSelect = { showTarget(it) }
        fun fold(row: Int, body: Int) = setupFold(findViewById(row), findViewById(body))
        fold(R.id.foldManual, R.id.foldManualBody); fold(R.id.foldBt, R.id.foldBtBody); fold(R.id.foldHidHelp, R.id.foldHidHelpBody)
        bind(R.id.btnUp) { finish() }
        bind(R.id.btnUp2) { finish() }
        bind(R.id.btnCancelTry) { RemoteHub.stop(); attempt = null; showConnect("") }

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
        bind(R.id.btnRClick) { send("RCLICK") }
        bind(R.id.btnKeyboard) { showKeyboard() }

        bind(R.id.btnNext) { send("NEXT") }
        bind(R.id.btnPrev) { send("PREV") }
        bind(R.id.btnLike) { send("LIKE") }
        bind(R.id.btnPause) { send("PAUSE") }
        bind(R.id.btnSettings) { startActivity(android.content.Intent(this, SettingsActivity::class.java)) }
        bind(R.id.btnSettings2) { startActivity(android.content.Intent(this, SettingsActivity::class.java)) }
        bind(R.id.btnBack) { send("BACK") }
        // 시스템 / 볼륨
        bind(R.id.btnHome) { send("SYS HOME") }
        bind(R.id.btnRecents) { send("SYS RECENTS") }
        bind(R.id.btnNotif) { send("SYS NOTIF") }
        bind(R.id.btnQs) { send("SYS QS") }
        bind(R.id.btnLock) { send("SYS LOCK") }
        bind(R.id.btnShot) { send("SYS SHOT") }
        bind(R.id.btnVolUpBar) { send("VOL UP") }
        bind(R.id.btnVolDownBar) { send("VOL DOWN") }
        bind(R.id.btnMute) { send("VOL MUTE") }

        // 영상 / 웹툰 전환 (패드의 다음/이전 동작이 바뀜 – 볼륨키·시계에도 적용)
        val toon0 = Settings.s(this, "n_profile") == "webtoon"
        profileGroup.check(if (toon0) R.id.btnProfileToon else R.id.btnProfileVideo)
        showProfile(toon0)
        profileGroup.onSelect = { id ->
            val toon = id == R.id.btnProfileToon
            Settings.setS(this, "n_profile", if (toon) "webtoon" else "video")
            // 화면에서 사라지는 쪽의 자동 기능은 꺼 둠
            if (toon) swAuto.isChecked = false else findViewById<SwitchMaterial>(R.id.swToonAuto).isChecked = false
            showProfile(toon)
        }

        // 웹툰 자동 스크롤
        val swToonAuto = findViewById<SwitchMaterial>(R.id.swToonAuto)
        val seekToon = findViewById<SeekBar>(R.id.seekToonSpeed)
        val txtToon = findViewById<TextView>(R.id.txtToonSpeed)
        fun toonLabel() { txtToon.text = String.format(java.util.Locale.US, "1초에 화면의 %.0f%%씩 내려가요", Settings.f(this, "w_speed") * 100) }
        seekToon.progress = ((Settings.f(this, "w_speed") - 0.02f) / 0.01f).toInt()
        toonLabel()
        seekToon.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) { Settings.setF(this@ControllerActivity, "w_speed", 0.02f + p * 0.01f); toonLabel() }
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        swToonAuto.setOnCheckedChangeListener { _, on -> send(if (on) "WAUTO ON" else "WAUTO OFF") }
        findViewById<View>(R.id.btnDisconnect).setOnClickListener {
            RemoteHub.stop()
            showConnect("") // 재연결 중이었다면 콜백이 오지 않으므로 직접 돌아감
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
        targetGroup.check(View.NO_ID)
        targetGroup.select(savedInstanceState?.getInt("target") ?: if (Prefs.targetType(this) == "hid") R.id.btnTargetPc else R.id.btnTargetPad)
        modeGroup.select(savedInstanceState?.getInt("mode") ?: R.id.btnModeTouch)
        if (RemoteHub.connected) onConnected(RemoteHub.deviceName ?: "태블릿")
        else {
            if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_RESUME, false) &&
                (Prefs.targetType(this) != "hid" || hidReady())) RemoteHub.resume()
            if (RemoteHub.reconnecting || (intent.getBooleanExtra(EXTRA_RESUME, false) && Prefs.autoReconnect(this)))
                showTrying("${prettyName(Prefs.targetName(this))}에 연결하고 있어요")
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 9)
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("mode", modeGroup.checkedId); out.putInt("target", targetGroup.checkedId)
    }

    private fun show(id: Int, v: Boolean) { findViewById<View>(id).visibility = if (v) View.VISIBLE else View.GONE }

    private fun showMode(id: Int) {
        val m = id == R.id.btnModeMouse
        touchContainer.visibility = if (id == R.id.btnModeTouch) View.VISIBLE else View.GONE
        mouseContainer.visibility = if (m) View.VISIBLE else View.GONE
        buttonContainer.visibility = if (id == R.id.btnModeButtons) View.VISIBLE else View.GONE
        profileGroup.visibility = if (m) View.GONE else View.VISIBLE // 마우스에서는 쓰이지 않음
        if (m != mouseMode) { mouseMode = m; RemoteHub.send(if (m) "CURSOR ON" else "CURSOR OFF") }
    }

    private fun showTarget(id: Int) {
        show(R.id.tabPad, id == R.id.btnTargetPad)
        show(R.id.tabPc, id == R.id.btnTargetPc)
        say("")
    }

    /** 영상: 위로 쓸면 다음 / 웹툰: 아래로 내려감 */
    private fun showProfile(toon: Boolean) {
        findViewById<MaterialButton>(R.id.btnNext).apply { text = if (toon) "다음 화면" else "다음 영상"; setIconResource(if (toon) R.drawable.ic_down else R.drawable.ic_up) }
        findViewById<MaterialButton>(R.id.btnPrev).apply { text = if (toon) "이전 화면" else "이전 영상"; setIconResource(if (toon) R.drawable.ic_up else R.drawable.ic_down) }
        show(R.id.cardAuto, !toon); show(R.id.cardToon, toon)
    }

    /** 처음 만지면 안내 글을 걷어 냄 */
    private fun hideHint(id: Int) {
        val v = findViewById<View>(id)
        if (v.alpha == 1f) v.animate().alpha(0f).setDuration(200).start()
    }

    private fun say(msg: String) { txtConnMsg.text = msg; txtConnMsg.visibility = if (msg.isEmpty()) View.GONE else View.VISIBLE }
    private fun hidSay(msg: String) { txtHidStatus.text = msg; txtHidStatus.visibility = if (msg.isEmpty()) View.GONE else View.VISIBLE }

    private fun showTrying(msg: String) {
        show(R.id.boxTrying, msg.isNotEmpty())
        findViewById<TextView>(R.id.txtTrying).text = msg
        if (msg.isNotEmpty()) say("")
    }

    private fun showConnect(reason: String) {
        main.removeCallbacks(autoNext)
        swAuto.isChecked = false
        panelControl.visibility = View.GONE
        panelConnect.visibility = View.VISIBLE
        showTrying("")
        say(reason)
        discovery.start()
    }

    private fun updateAutoLabel() {
        txtAuto.text = "${Settings.f(this, "g_auto").toInt()}초마다 다음 영상으로 넘겨요"
    }

    private fun restartAuto() {
        main.removeCallbacks(autoNext)
        if (swAuto.isChecked && RemoteHub.connected) {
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
        if (!RemoteHub.connected && !RemoteHub.reconnecting) return
        RemoteHub.send(cmd) // 재연결 중이면 보관했다가 연결되면 전송
        if (haptic && Settings.b(this, "g_haptic")) window.decorView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        // 수동으로 넘겼으면 자동 넘기기 타이머를 다시 시작
        if (cmd == "NEXT" || cmd == "PREV") restartAuto()
    }

    // ---------- 연결 ----------
    private fun connectFromForm() {
        val raw = editHost.text.toString().trim()
        val pin = editPin.text.toString().trim()
        if (raw.isEmpty()) { editHost.error = "주소를 넣어 주세요"; editHost.requestFocus(); return }
        if (pin.length != 4) { editPin.error = "4자리를 넣어 주세요"; editPin.requestFocus(); return }
        Prefs.saveLast(this, raw, pin)
        dial(raw, raw, pin) { tcp(raw, it) }
    }

    private fun tcp(raw: String, pin: String) =
        RemoteHub.connectTcp(raw.substringBefore(':'), raw.substringAfter(':', "").toIntOrNull() ?: Protocol.DEFAULT_PORT, pin)

    /** 목록에서 고른 기기: 전에 맞았던 PIN이 있으면 바로, 없으면 물어보고 연결 */
    private fun choose(name: String, key: String, connect: (String) -> Unit) {
        val saved = Prefs.pinFor(this, key)
        if (saved.length == 4) dial(name, key, saved, connect) else askPin(name, key, "", connect)
    }

    private fun dial(name: String, key: String, pin: String, connect: (String) -> Unit) {
        attempt = Attempt(name, key, pin, connect)
        showTrying("${name}에 연결하고 있어요")
        connect(pin)
    }

    private fun askPin(name: String, key: String, error: String, connect: (String) -> Unit) {
        val d = resources.displayMetrics.density
        val edit = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(android.text.InputFilter.LengthFilter(4))
            textSize = 34f; letterSpacing = 0.3f; gravity = android.view.Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.BOLD); setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.pin_bg)
            contentDescription = "PIN 4자리"
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * d).toInt(), (12 * d).toInt(), (24 * d).toInt(), 0)
            addView(TextView(this@ControllerActivity).apply {
                text = error.ifEmpty { "$name 화면에 나온 번호 4자리예요." }
                textSize = 15f; setTextColor(getColor(if (error.isEmpty()) R.color.sub else R.color.bad))
            })
            addView(edit, LinearLayout.LayoutParams(-1, (68 * d).toInt()).apply { topMargin = (16 * d).toInt() })
        }
        pinDialog?.dismiss()
        val dlg = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("PIN을 넣어 주세요").setView(box).setNegativeButton("취소", null).create()
        // 네 자리가 차면 바로 연결
        edit.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable) {
                if (s.length == 4) { dlg.dismiss(); dial(name, key, s.toString(), connect) }
            }
        })
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dlg.show()
        edit.requestFocus()
        pinDialog = dlg
    }

    override fun onConnected(deviceName: String) {
        attempt?.let { if (it.pin.length == 4) Prefs.savePinFor(this, it.key, it.pin) }
        attempt = null
        showTrying("")
        val first = panelControl.visibility != View.VISIBLE
        txtDevice.text = prettyName(deviceName)
        linkState("연결됨", R.color.ok)
        // 패드 앱이 예전 버전이면 홈·볼륨 등 새 기능 명령을 모르고 무시함 → 알려줌
        if (RemoteHub.peerVersion < Protocol.MIN_PAD_VERSION_FOR_SYSTEM) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("태블릿 앱을 업데이트해 주세요")
                .setMessage("${prettyName(deviceName)}에 깔린 앱이 예전 버전이라 홈, 볼륨, 웹툰 기능이 동작하지 않아요.\n\n폰과 같은 버전을 태블릿에도 깔아 주세요.")
                .setPositiveButton("확인", null)
                .show()
        }
        // 컴퓨터에 연결되면 마우스 모드로 바로 시작
        if (deviceName.startsWith("PC")) {
            if (first) modeGroup.select(R.id.btnModeMouse)
            findViewById<View>(R.id.btnKeyboard).visibility = View.VISIBLE
        } else {
            findViewById<View>(R.id.btnKeyboard).visibility = View.GONE
        }
        panelConnect.visibility = View.GONE
        panelControl.visibility = View.VISIBLE
        discovery.stop()
        restartAuto()
        if (mouseMode) RemoteHub.send("CURSOR ON")
        askBatteryExemption()
    }

    /** 배터리 최적화(삼성 '절전 앱')에서 빼야 백그라운드에서 끊기지 않음 → 한 번만 안내 */
    @SuppressLint("BatteryLife")
    private fun askBatteryExemption() {
        val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName) || Prefs.askedBattery(this)) return
        Prefs.setAskedBattery(this)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("화면을 꺼도 연결을 유지할까요?")
            .setMessage("다음 화면에서 [허용]을 누르면 앱을 닫아도 연결이 끊기지 않아요.")
            .setPositiveButton("계속") { _, _ ->
                runCatching {
                    startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        android.net.Uri.parse("package:$packageName")))
                }
            }
            .setNegativeButton("나중에", null)
            .show()
    }

    override fun onPadMessage(msg: String) {
        android.widget.Toast.makeText(this, "태블릿: $msg", android.widget.Toast.LENGTH_LONG).show()
    }

    private fun linkState(t: String, color: Int) {
        findViewById<TextView>(R.id.txtLink).apply { text = t; setTextColor(getColor(color)) }
    }

    override fun onDisconnected(reason: String) {
        val a = attempt
        if (reason.contains("PIN") && a != null) {
            // PIN이 바뀌었거나 잘못 넣음 → 그 자리에서 다시 물어봄
            Prefs.savePinFor(this, a.key, "")
            attempt = null
            showConnect("")
            if (!isFinishing) askPin(a.name, a.key, "PIN이 달라요. ${a.name} 화면의 번호를 다시 확인해 주세요.", a.dial)
            return
        }
        if (RemoteHub.reconnecting) {
            // 조작 중이었다면 화면은 그대로 두고 상태만, 아직 연결 전이라면 이유를 알려 줌
            if (panelControl.visibility == View.VISIBLE) linkState(RemoteHub.statusText(), R.color.warn)
            else showTrying("연결이 안 돼서 다시 시도하고 있어요\n$reason")
            return
        }
        // 직접 끊거나 취소한 것은 오류가 아님
        showConnect(if (Prefs.autoReconnect(this)) reason else "")
    }

    // ---------- 블루투스 ----------
    private fun btPermOk() = Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(rc: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(rc, perms, res)
        if (rc == REQ_BT && btPermOk()) showBonded()
        if (rc == REQ_HID && grantResults(res)) hidList()
        if (rc == REQ_HID_SCAN && grantResults(res)) hidScan()
    }

    @SuppressLint("MissingPermission")
    private fun showBonded() {
        if (!btPermOk()) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT)
            return
        }
        listBt.removeAllViews()
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter == null) { say("이 기기는 블루투스를 쓸 수 없어요"); return }
        if (!adapter.isEnabled) { say("폰의 블루투스를 켜 주세요"); return }
        val devices = adapter.bondedDevices.orEmpty()
        if (devices.isEmpty()) {
            say("페어링된 기기가 없어요. 폰의 블루투스 설정에서 태블릿과 먼저 페어링해 주세요.")
            return
        }
        say("")
        devices.forEach { d ->
            val name = d.name ?: d.address
            listBt.addView(row(R.drawable.ic_bluetooth, name, "") {
                choose(name, d.address) { pin -> RemoteHub.connectBt(d.address, pin) }
            })
        }
    }

    /** 고를 수 있는 기기 한 줄 */
    private fun row(icon: Int, title: String, sub: String, onClick: () -> Unit): View {
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        return LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = px(68); setPadding(px(18), px(12), px(14), px(12))
            setBackgroundResource(R.drawable.card_press)
            isFocusable = true
            setOnClickListener { onClick() }
            addView(ImageView(context).apply { setImageResource(icon); setColorFilter(ThemeUtil.primary(context)) }, px(26), px(26))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply { text = title; textSize = 17f; setTypeface(null, android.graphics.Typeface.BOLD); setTextColor(getColor(R.color.text)) })
                if (sub.isNotEmpty()) addView(TextView(context).apply { text = sub; textSize = 13f; setTextColor(getColor(R.color.sub)) })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(16) })
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_chevron); setColorFilter(getColor(R.color.sub)) }, px(22), px(22))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) }
        }
    }

    // ---------- 블루투스 마우스 (컴퓨터) ----------
    private fun hidPermsOk(scan: Boolean = false): Boolean {
        val perms = when {
            Build.VERSION.SDK_INT >= 31 -> listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE) +
                if (scan) listOf(Manifest.permission.BLUETOOTH_SCAN) else emptyList()
            scan -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)   // Android 11 이하 검색
            else -> emptyList()
        }
        val need = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) return true
        requestPermissions(need.toTypedArray(), if (scan) REQ_HID_SCAN else REQ_HID)
        return false
    }

    private fun hidReady(scan: Boolean = false): Boolean {
        if (!HidMouse.supported) { say("블루투스 마우스는 안드로이드 9 이상에서 돼요"); return false }
        if (!hidPermsOk(scan)) return false
        val err = HidMouse.start()
        if (err != null) { say(err); return false }
        return true
    }

    /** 새 컴퓨터: 폰을 2분간 '검색 가능'으로 → 컴퓨터에서 장치 추가 */
    private fun hidPair() {
        if (!hidReady()) return
        say("")
        hidSay("컴퓨터에서 설정 › 블루투스 및 장치 › 장치 추가 › 블루투스를 열고 \"${Build.MODEL}\"을 골라요.")
        runCatching {
            startActivity(android.content.Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(android.bluetooth.BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
        }
    }

    @SuppressLint("MissingPermission")
    private fun hidList() {
        if (!hidReady()) return
        val list = findViewById<LinearLayout>(R.id.listHid)
        list.removeAllViews()
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val devices = adapter.bondedDevices.orEmpty().sortedByDescending {
            it.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.COMPUTER
        }
        if (devices.isEmpty()) { say("전에 연결한 컴퓨터가 없어요. [주변 컴퓨터 찾기]를 먼저 눌러 주세요."); return }
        if (devices.none { it.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.COMPUTER }) {
            // 폰 목록에 컴퓨터가 없음 = 컴퓨터 화면에 폰이 보여도 페어링이 끝나지 않은 것
            hidSay("이 폰과 페어링된 컴퓨터가 없어요. 컴퓨터에서 이 폰을 제거한 뒤 [주변 컴퓨터 찾기]로 다시 연결해 주세요.")
        }
        devices.forEach { d ->
            val pc = d.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.COMPUTER
            list.addView(row(if (pc) R.drawable.ic_computer else R.drawable.ic_bluetooth, d.name ?: d.address, "") {
                hidSay("${d.name}에 연결하고 있어요.")
                RemoteHub.connectHid(d.address)
            })
        }
    }

    // ----- 주변 컴퓨터 찾기 → 폰에서 직접 페어링 → 연결 -----
    private val found = linkedMapOf<String, android.bluetooth.BluetoothDevice>()
    private var pairingAddr: String? = null
    private var scanReceiverOn = false

    private val scanReceiver = object : android.content.BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                when (i.action) {
                android.bluetooth.BluetoothDevice.ACTION_FOUND -> {
                    val d = deviceExtra(i) ?: return
                    if (d.name.isNullOrBlank()) return   // 이름 없는 기기(대부분 비콘 등)는 제외
                    found[d.address] = d
                    renderFound()
                }
                android.bluetooth.BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    HidMouse.log("주변 검색 끝: ${found.size}개 발견 (컴퓨터 ${found.values.count { it.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.COMPUTER }}개)")
                    findViewById<MaterialButton>(R.id.btnHidScan).text = "주변 컴퓨터 찾기"
                    if (found.isEmpty()) hidSay("못 찾았어요. 컴퓨터의 블루투스 설정 화면을 열어 둔 채로 다시 찾아 주세요.")
                }
                android.bluetooth.BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val d = deviceExtra(i) ?: return
                    HidMouse.log("페어링 상태: ${d.name} → " + when (i.getIntExtra(android.bluetooth.BluetoothDevice.EXTRA_BOND_STATE, -1)) {
                        android.bluetooth.BluetoothDevice.BOND_BONDING -> "진행 중"
                        android.bluetooth.BluetoothDevice.BOND_BONDED -> "완료"
                        android.bluetooth.BluetoothDevice.BOND_NONE -> "없음/실패"
                        else -> "?"
                    })
                    if (d.address != pairingAddr) return
                    when (i.getIntExtra(android.bluetooth.BluetoothDevice.EXTRA_BOND_STATE, -1)) {
                        android.bluetooth.BluetoothDevice.BOND_BONDING ->
                            hidSay("폰과 컴퓨터에 뜬 숫자가 같으면 양쪽 모두 [연결]을 눌러 주세요.")
                        android.bluetooth.BluetoothDevice.BOND_BONDED -> {
                            hidSay("페어링됐어요. ${d.name}에 연결하고 있어요.")
                            pairingAddr = null
                            RemoteHub.connectHid(d.address)
                        }
                        android.bluetooth.BluetoothDevice.BOND_NONE -> {
                            hidSay("페어링이 안 됐어요. 컴퓨터에서 이 폰을 제거한 뒤 다시 해 주세요.")
                            pairingAddr = null
                        }
                    }
                    updateHidCheck()
                }
            }
        }
    }

    private fun deviceExtra(i: android.content.Intent): android.bluetooth.BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE, android.bluetooth.BluetoothDevice::class.java)
        else @Suppress("DEPRECATION") i.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE)

    @SuppressLint("MissingPermission")
    private fun hidScan() {
        if (!hidReady(scan = true)) return
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (!scanReceiverOn) {
            val f = android.content.IntentFilter().apply {
                addAction(android.bluetooth.BluetoothDevice.ACTION_FOUND)
                addAction(android.bluetooth.BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                addAction(android.bluetooth.BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            }
            registerReceiver(scanReceiver, f)
            scanReceiverOn = true
        }
        found.clear(); renderFound()
        runCatching { adapter.cancelDiscovery() }
        val ok = runCatching { adapter.startDiscovery() }.getOrDefault(false)
        if (ok) {
            findViewById<MaterialButton>(R.id.btnHidScan).text = "찾고 있어요 (12초쯤)"
            hidSay("")
        } else {
            hidSay("찾기를 시작하지 못했어요. 블루투스가 켜져 있는지 확인해 주세요." +
                if (Build.VERSION.SDK_INT < 31) " 안드로이드 11 이하는 위치도 켜야 해요." else "")
        }
        updateHidCheck()
    }

    @SuppressLint("MissingPermission")
    private fun renderFound() {
        val list = findViewById<LinearLayout>(R.id.listHid)
        list.removeAllViews()
        val isPc = { d: android.bluetooth.BluetoothDevice ->
            d.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.COMPUTER }
        found.values.sortedByDescending(isPc).forEach { d ->
            val bonded = d.bondState == android.bluetooth.BluetoothDevice.BOND_BONDED
            list.addView(row(if (isPc(d)) R.drawable.ic_computer else R.drawable.ic_bluetooth, d.name, if (bonded) "페어링됨" else "") { pairAndConnect(d) })
        }
    }

    @SuppressLint("MissingPermission")
    private fun pairAndConnect(d: android.bluetooth.BluetoothDevice) {
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        runCatching { adapter.cancelDiscovery() } // 검색 중이면 페어링이 느려짐
        if (d.bondState == android.bluetooth.BluetoothDevice.BOND_BONDED) {
            hidSay("${d.name}에 연결하고 있어요.")
            RemoteHub.connectHid(d.address)
            return
        }
        pairingAddr = d.address
        val bondStarted = d.createBond()
        HidMouse.log("createBond(${d.name}) = $bondStarted")
        hidSay(if (bondStarted) "양쪽에 뜨는 확인 창에서 [연결]을 눌러 주세요."
        else "페어링을 시작하지 못했어요. 컴퓨터에서 이 폰을 제거한 뒤 다시 해 주세요.")
    }

    /** 진단 정보를 클립보드에 복사 → 사용자가 붙여넣어 보내면 원인 파악 */
    private fun copyDiagnostics() {
        val text = HidMouse.report()
        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("진단", text))
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("진단 정보를 복사했어요")
            .setMessage(text)
            .setPositiveButton("확인", null)
            .show()
    }

    /** 지금 어디까지 됐는지 한 줄로 */
    @SuppressLint("MissingPermission")
    private fun updateHidCheck() {
        val t = findViewById<TextView>(R.id.txtHidCheck)
        val pcs = runCatching {
            (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter.bondedDevices.count {
                it.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.COMPUTER }
        }.getOrDefault(0)
        t.text = "마우스 기능: " + when {
            !HidMouse.supported -> "안드로이드 9 이상 필요"
            HidMouse.registered -> "준비됨"
            HidMouse.lastError != null -> "문제 있음 (" + HidMouse.lastError + ")"
            else -> "아직 준비 전"
        } + " · 페어링된 컴퓨터 ${pcs}대" + if (HidMouse.connected) " · 연결됨" else ""
    }

    internal fun renderPads(pads: List<PadDiscovery.Pad>) {
        listPads.removeAllViews()
        listPcs.removeAllViews()
        // 컴퓨터용 프로그램도 같은 방식으로 자신을 알림 ("PC 이름")
        val (pcs, tablets) = pads.partition { it.name.startsWith("PC ") }
        txtSearching.visibility = if (tablets.isEmpty()) View.VISIBLE else View.GONE
        fun add(list: LinearLayout, icon: Int, p: PadDiscovery.Pad) {
            val name = prettyName(p.name)
            val known = Prefs.pinFor(this, p.name).length == 4
            list.addView(row(icon, name, if (known) "눌러서 바로 연결" else "처음 한 번 PIN이 필요해요") {
                choose(name, p.name) { pin -> tcp("${p.host}:${p.port}", pin) }
            })
        }
        tablets.forEach { add(listPads, R.drawable.ic_tablet, it) }
        pcs.forEach { add(listPcs, R.drawable.ic_computer, it) }
    }

    // ---------- 터치패드 콜백 ----------
    override fun onSwipe(points: List<Pair<Float, Float>>, durationMs: Long) {
        hideHint(R.id.hintTouch)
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

    override fun onTap(x: Float, y: Float) { hideHint(R.id.hintTouch); send("TAP ${Protocol.fmt(x)} ${Protocol.fmt(y)}") }
    override fun onDoubleTap(x: Float, y: Float) = send("DTAP ${Protocol.fmt(x)} ${Protocol.fmt(y)}")
    override fun onLongPress(x: Float, y: Float, durationMs: Long) =
        send("LONG ${Protocol.fmt(x)} ${Protocol.fmt(y)} $durationMs")

    // ---------- 마우스패드 콜백 ----------
    override fun onMove(dx: Float, dy: Float) {
        hideHint(R.id.hintMouse)
        send("MOVE ${"%.5f".format(java.util.Locale.US, dx)} ${"%.5f".format(java.util.Locale.US, dy)}", haptic = false)
    }
    override fun onClick() = send("CLICK")
    override fun onDoubleClick() = send("DCLICK")
    override fun onLongClick(ms: Long) = send("LCLICK $ms")
    override fun onRightClick() = send("RCLICK")

    override fun onScrollDelta(dx: Float, dy: Float) {
        val k = Settings.f(this, "m_scroll") * if (Settings.b(this, "m_scroll_invert")) -1 else 1
        send("SCROLL ${"%.4f".format(java.util.Locale.US, dx * k)} ${"%.4f".format(java.util.Locale.US, dy * k)}", haptic = false)
    }

    /** ⌨ 컴퓨터에 글자 입력 (한글 포함) */
    private fun showKeyboard() {
        val edit = EditText(this).apply {
            hint = "보낼 글자"; setTextColor(getColor(R.color.text)); setHintTextColor(getColor(R.color.sub))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun key(label: String, cmd: String) = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = label; minWidth = 0; minimumWidth = 0
            setOnClickListener { send(cmd) }
        }.also { row.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        key("엔터", "KEY ENTER"); key("지우기", "KEY BACKSPACE"); key("Esc", "KEY ESC"); key("Tab", "KEY TAB")
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun key2(label: String, cmd: String) = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = label; minWidth = 0; minimumWidth = 0
            setOnClickListener { send(cmd) }
        }.also { row2.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        key2("←", "KEY LEFT"); key2("→", "KEY RIGHT"); key2("F11", "KEY F11"); key2("전체선택", "HOTKEY CTRL A")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 0)
            addView(edit); addView(row); addView(row2)
        }
        if (RemoteHub.isHid) {
            // 블루투스 키보드는 '키'를 보내므로 컴퓨터의 한/영 상태를 앱이 알아야 함
            box.addView(TextView(this).apply {
                text = "컴퓨터의 지금 입력 상태 (다르면 바꿔 주세요)"; textSize = 12f; setTextColor(getColor(R.color.sub))
                setPadding(0, 16, 0, 0)
            })
            val g = android.widget.RadioGroup(this).apply { orientation = android.widget.RadioGroup.HORIZONTAL }
            val en = android.widget.RadioButton(this).apply { id = View.generateViewId(); text = "영어"; setTextColor(getColor(R.color.text)) }
            val ko = android.widget.RadioButton(this).apply { id = View.generateViewId(); text = "한글"; setTextColor(getColor(R.color.text)) }
            g.addView(en); g.addView(ko)
            g.check(if (Prefs.hidKorean(this)) ko.id else en.id)
            g.setOnCheckedChangeListener { _, id -> Prefs.setHidKorean(this, id == ko.id) }
            box.addView(g)
            val row3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row3.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "한/영 키"
                setOnClickListener { send("KEY HANGUL"); g.check(if (Prefs.hidKorean(this@ControllerActivity)) en.id else ko.id) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row3.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "재생"; setOnClickListener { send("MEDIA PLAY") }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(row3)
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("컴퓨터에 입력")
            .setView(box)
            .setPositiveButton("보내기") { _, _ ->
                val t = edit.text.toString()
                if (t.isNotEmpty()) send("TEXT " + android.util.Base64.encodeToString(t.toByteArray(), android.util.Base64.NO_WRAP))
            }
            .setNeutralButton("보내고 엔터") { _, _ ->
                val t = edit.text.toString()
                if (t.isNotEmpty()) send("TEXT " + android.util.Base64.encodeToString(t.toByteArray(), android.util.Base64.NO_WRAP))
                send("KEY ENTER")
            }
            .setNegativeButton("닫기", null)
            .show()
        edit.requestFocus()
    }

    override fun onScroll(durationMs: Long, dx: Float, dy: Float) {
        val k = Settings.f(this, "m_scroll") * if (Settings.b(this, "m_scroll_invert")) -1 else 1
        val ms = (durationMs / Settings.f(this, "m_scroll_speed")).toLong()
        send("CSWIPE $ms ${"%.4f".format(java.util.Locale.US, dx * k)} ${"%.4f".format(java.util.Locale.US, dy * k)}")
    }

    // ---------- 볼륨키: 아래 = 다음, 위 = 이전 ----------
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (RemoteHub.connected && swVolume.isChecked) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_UP -> {
                    val down = (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) != Settings.b(this, "g_vol_invert")
                    if (Settings.s(this, "g_vol_fn") == "volume") {
                        // 폰 볼륨키 = 패드 볼륨 (누르고 있으면 계속 조절되도록 반복 허용)
                        send(if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) "VOL UP" else "VOL DOWN", haptic = event.repeatCount == 0)
                    } else if (event.repeatCount == 0) {
                        send(if (down) "NEXT" else "PREV")
                    }
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (RemoteHub.connected && swVolume.isChecked &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)) return true
        return super.onKeyUp(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        applySettings()
        if (!RemoteHub.connected) discovery.start()
    }

    override fun onPause() {
        super.onPause()
        discovery.stop()
    }

    private fun grantResults(res: IntArray) = res.isNotEmpty() && res.all { it == PackageManager.PERMISSION_GRANTED }

    companion object { const val EXTRA_RESUME = "resume"; private const val REQ_BT = 7; private const val REQ_HID = 8; private const val REQ_HID_SCAN = 10 }

    override fun onDestroy() {
        // 화면을 닫아도 연결은 유지 (시계 조작용). 해제는 '연결 해제' 버튼 또는 알림에서.
        main.removeCallbacksAndMessages(null)
        pinDialog?.dismiss()
        if (RemoteHub.uiListener === this) RemoteHub.uiListener = null
        if (mouseMode) RemoteHub.send("CURSOR OFF")
        if (scanReceiverOn) runCatching { unregisterReceiver(scanReceiver) }
        super.onDestroy()
    }
}
