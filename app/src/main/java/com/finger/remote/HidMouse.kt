package com.finger.remote

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * 폰을 "블루투스 마우스 + 키보드"로 만듦 (Android 9+ BluetoothHidDevice).
 * 컴퓨터는 일반 블루투스 마우스로 인식 → 컴퓨터에 아무것도 설치할 필요 없음.
 *
 * 기존 리모컨 화면이 만드는 명령(MOVE, CLICK, SCROLL, NEXT, VOL UP …)을 그대로 받아
 * 마우스·키보드·미디어키 신호로 바꿔 보냄.
 */
// NewApi: BluetoothHidDevice는 API 28+. start()가 SDK 28 미만이면 바로 반환하므로 hid는 항상 null이고
// 아래의 hid?.… 호출은 모두 실행되지 않음. 콜백도 by lazy라 28 미만에서는 만들어지지 않음.
@SuppressLint("MissingPermission", "NewApi")
object HidMouse {

    interface Events {
        fun onHidConnected(device: BluetoothDevice, name: String)
        fun onHidDisconnected(reason: String)
        fun onHidStatus(msg: String)
    }

    var events: Events? = null
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private var hid: BluetoothHidDevice? = null
    /** 블루투스 마우스 기능이 시스템에 등록됐는지 (컴퓨터가 '마우스'로 볼 수 있는 상태) */
    @Volatile var registered = false
        private set
    var lastError: String? = null
        private set
    @Volatile var host: BluetoothDevice? = null
        private set
    private var pendingAddr: String? = null
    private var buttons = 0

    val supported get() = Build.VERSION.SDK_INT >= 28
    val connected get() = host != null
    var hostName: String = ""
        private set

    // ---------------- 보고서 형식 (HID Report Descriptor) ----------------
    // ID 1 마우스: 버튼5 + X,Y(16bit 상대값) + 휠 + 가로휠
    // ID 2 키보드: 수정키 + 예약 + 키6개
    // ID 3 미디어키: 16bit 사용 코드 (볼륨, 재생 등)
    private val DESCRIPTOR = byteArrayOf(
        0x05, 0x01, 0x09, 0x02, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x01,
        0x09, 0x01, 0xA1.toByte(), 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x05, 0x15, 0x00, 0x25, 0x01, 0x95.toByte(), 0x05, 0x75, 0x01,
        0x81.toByte(), 0x02, 0x95.toByte(), 0x01, 0x75, 0x03, 0x81.toByte(), 0x01,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x16, 0x01, 0x80.toByte(), 0x26, 0xFF.toByte(), 0x7F,
        0x75, 0x10, 0x95.toByte(), 0x02, 0x81.toByte(), 0x06,
        0x09, 0x38, 0x15, 0x81.toByte(), 0x25, 0x7F, 0x75, 0x08, 0x95.toByte(), 0x01, 0x81.toByte(), 0x06,
        0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81.toByte(), 0x25, 0x7F, 0x75, 0x08, 0x95.toByte(), 0x01,
        0x81.toByte(), 0x06,
        0xC0.toByte(), 0xC0.toByte(),

        0x05, 0x01, 0x09, 0x06, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x02,
        0x05, 0x07, 0x19, 0xE0.toByte(), 0x29, 0xE7.toByte(), 0x15, 0x00, 0x25, 0x01, 0x75, 0x01,
        0x95.toByte(), 0x08, 0x81.toByte(), 0x02,
        0x95.toByte(), 0x01, 0x75, 0x08, 0x81.toByte(), 0x01,
        0x95.toByte(), 0x06, 0x75, 0x08, 0x15, 0x00, 0x26, 0xFF.toByte(), 0x00, 0x05, 0x07, 0x19, 0x00,
        0x29, 0xFF.toByte(), 0x81.toByte(), 0x00,
        0xC0.toByte(),

        0x05, 0x0C, 0x09, 0x01, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x03,
        0x15, 0x00, 0x26, 0xFF.toByte(), 0x03, 0x19, 0x00, 0x2A, 0xFF.toByte(), 0x03,
        0x75, 0x10, 0x95.toByte(), 0x01, 0x81.toByte(), 0x00,
        0xC0.toByte(),
    )

    fun init(c: Context) { app = c.applicationContext }

    // ---------------- 진단 기록 ----------------
    private val history = ArrayDeque<String>()
    private val timeFmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)

    /** 단계별 결과 기록 (진단 정보 복사용) */
    @Synchronized fun log(msg: String) {
        history.addLast(timeFmt.format(java.util.Date()) + " " + msg)
        while (history.size > 60) history.removeFirst()
        Log.i("HidMouse", msg)
    }

    private fun stateName(s: Int) = when (s) {
        BluetoothProfile.STATE_CONNECTED -> "연결됨"; BluetoothProfile.STATE_CONNECTING -> "연결 중"
        BluetoothProfile.STATE_DISCONNECTING -> "끊는 중"; BluetoothProfile.STATE_DISCONNECTED -> "끊김"; else -> "?$s"
    }

    /** 진단 보고서: 사용자가 복사해서 보내주면 어디서 막혔는지 알 수 있음 */
    @Synchronized fun report(): String {
        val sb = StringBuilder()
        sb.append("[핑거 리모컨 진단]\n")
        sb.append("폰: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        val a = runCatching { adapter() }.getOrNull()
        sb.append("블루투스: ${if (a == null) "없음" else if (a.isEnabled) "켜짐" else "꺼짐"}")
        runCatching { sb.append(", 검색모드=${a?.scanMode}") }
        sb.append("\nHID 지원(API28+): $supported, 프로필 연결: ${hid != null}, 등록: $registered\n")
        lastError?.let { sb.append("마지막 오류: $it\n") }
        sb.append("현재 연결: ${host?.let { runCatching { it.name }.getOrNull() ?: it.address } ?: "없음"}\n")
        sb.append("페어링된 기기:\n")
        runCatching {
            a?.bondedDevices?.forEach { d ->
                val cls = d.bluetoothClass?.majorDeviceClass
                val kind = when (cls) {
                    android.bluetooth.BluetoothClass.Device.Major.COMPUTER -> "컴퓨터"
                    android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO -> "오디오"
                    android.bluetooth.BluetoothClass.Device.Major.PHONE -> "폰"
                    else -> "기타($cls)"
                }
                val st = runCatching { hid?.getConnectionState(d)?.let { stateName(it) } }.getOrNull() ?: "-"
                sb.append(" - ${runCatching { d.name }.getOrNull()} [$kind] HID=$st\n")
            }
        }.onFailure { sb.append(" (읽기 실패: ${it.message})\n") }
        sb.append("기록:\n")
        history.forEach { sb.append(" ").append(it).append("\n") }
        return sb.toString()
    }

    private fun adapter(): BluetoothAdapter? =
        (app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    /** HID 기능 준비 (프로필 연결 → 앱 등록). 등록돼야 컴퓨터가 '마우스'로 인식 */
    fun start(): String? {
        if (!supported) return "안드로이드 9 이상에서만 됩니다".also { log("시작 실패: $it") }
        val a = adapter() ?: return "블루투스를 지원하지 않는 기기입니다".also { log("시작 실패: $it") }
        if (!a.isEnabled) return "폰의 블루투스를 켜주세요".also { log("시작 실패: $it") }
        if (hid != null) { if (!registered) register(); return null }
        val ok = try {
            a.getProfileProxy(app, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    log("HID 프로필 연결됨")
                    hid = proxy as BluetoothHidDevice
                    register()
                }
                override fun onServiceDisconnected(profile: Int) {
                    log("HID 프로필 끊김")
                    hid = null; registered = false
                }
            }, BluetoothProfile.HID_DEVICE)
        } catch (e: SecurityException) {
            log("getProfileProxy 권한 오류: ${e.message}")
            return "블루투스 권한이 필요합니다"
        }
        log("getProfileProxy(HID) = $ok")
        return if (ok) null else "이 폰은 블루투스 마우스 기능(HID)을 지원하지 않습니다"
    }

    private fun register() {
        val h = hid ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Finger Remote", "Phone as mouse & keyboard", "Finger",
            BluetoothHidDevice.SUBCLASS1_COMBO, DESCRIPTOR
        )
        val ok = try { h.registerApp(sdp, null, null, io, callback) } catch (e: Exception) {
            log("registerApp 예외: ${e.javaClass.simpleName} ${e.message}"); false
        }
        log("registerApp = $ok")
        if (!ok) {
            lastError = "블루투스 마우스 등록 실패 – 다른 앱이 이미 블루투스 키보드/마우스 기능을 쓰는 중일 수 있습니다"
            status(lastError!!)
        }
    }

    // by lazy: 안드로이드 8 이하에는 이 클래스가 없음 → 앱 시작 때 만들면 바로 꺼지므로 필요할 때 생성
    private val callback by lazy { object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, reg: Boolean) {
            registered = reg
            log("등록 상태 변경: registered=$reg, 연결된기기=${pluggedDevice?.address}")
            if (reg) lastError = null
            if (!reg) status("블루투스 마우스 등록이 해제됐습니다 (블루투스를 껐다 켰다면 다시 시도하세요)")
            if (reg) {
                status("블루투스 마우스 준비됨 – 컴퓨터에서 연결하세요")
                pendingAddr?.let { connectNow(it) }
                // 이미 페어링된 컴퓨터가 먼저 연결해 오는 경우
                pluggedDevice?.let { connectNow(it.address) }
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            log("연결 상태: ${runCatching { device.name }.getOrNull() ?: device.address} → ${stateName(state)}")
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device
                    hostName = runCatching { device.name }.getOrNull() ?: device.address
                    buttons = 0
                    main.post { events?.onHidConnected(device, hostName) }
                }
                BluetoothProfile.STATE_DISCONNECTED -> if (host == null || host == device) {
                    val was = host != null
                    host = null
                    if (was) main.post { events?.onHidDisconnected("컴퓨터와 블루투스 연결이 끊어졌습니다") }
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val size = when (id.toInt()) { 1 -> 7; 2 -> 8; 3 -> 2; else -> 0 }
            hid?.replyReport(device, type, id, ByteArray(size))
        }
    } }

    /** 페어링된 컴퓨터에 연결 (주소) */
    fun connect(address: String) {
        log("연결 요청: $address (등록=$registered)")
        pendingAddr = address
        val err = start()
        if (err != null) { main.post { events?.onHidDisconnected(err) }; return }
        if (registered) connectNow(address)
        // 일정 시간 안에 안 붙으면 실패로 알려서 재시도하게 함
        main.postDelayed({
            if (!connected && pendingAddr == address) {
                log("10초 안에 연결 안 됨 (HID 상태=${runCatching { hid?.getConnectionState(adapter()!!.getRemoteDevice(address))?.let { stateName(it) } }.getOrNull()})")
                events?.onHidDisconnected("컴퓨터에 연결하지 못했습니다 (컴퓨터 블루투스가 켜져 있는지, 페어링돼 있는지 확인)")
            }
        }, 10_000)
    }

    private fun connectNow(address: String) {
        val a = adapter() ?: return
        val d = a.getRemoteDevice(address)
        val r = runCatching { hid?.connect(d) }
        log("hid.connect(${runCatching { d.name }.getOrNull() ?: address}, 페어링=${d.bondState == BluetoothDevice.BOND_BONDED}) = " +
            (r.getOrNull()?.toString() ?: ("예외 " + r.exceptionOrNull()?.message)))
    }

    fun disconnect() {
        pendingAddr = null
        stopAutoScroll()
        host?.let { d -> runCatching { hid?.disconnect(d) } }
        host = null
    }

    private fun status(m: String) = main.post { events?.onHidStatus(m) }

    // ---------------- 보고서 전송 ----------------
    private fun send(id: Int, data: ByteArray) {
        val d = host ?: return
        runCatching { hid?.sendReport(d, id, data) }
    }

    private fun mouse(dx: Int, dy: Int, wheel: Int = 0, pan: Int = 0) {
        val x = dx.coerceIn(-32767, 32767); val y = dy.coerceIn(-32767, 32767)
        send(1, byteArrayOf(buttons.toByte(), (x and 0xFF).toByte(), (x shr 8).toByte(),
            (y and 0xFF).toByte(), (y shr 8).toByte(), wheel.coerceIn(-127, 127).toByte(), pan.coerceIn(-127, 127).toByte()))
    }

    private fun click(btn: Int, times: Int = 1) = io.execute {
        repeat(times) {
            buttons = buttons or btn; mouse(0, 0); Thread.sleep(15)
            buttons = buttons and btn.inv(); mouse(0, 0); Thread.sleep(60)
        }
    }

    private fun keyNow(k: KeyMap.Key) {
        send(2, byteArrayOf(k.mods.toByte(), 0, k.code.toByte(), 0, 0, 0, 0, 0)); Thread.sleep(12)
        send(2, ByteArray(8)); Thread.sleep(12)
    }

    private fun key(code: Int, mods: Int = 0) = io.execute { keyNow(KeyMap.Key(code, mods)) }

    private fun media(usage: Int) = io.execute {
        send(3, byteArrayOf((usage and 0xFF).toByte(), (usage shr 8).toByte())); Thread.sleep(20)
        send(3, byteArrayOf(0, 0))
    }

    private fun wheel(n: Int) = io.execute {
        var left = n
        while (left != 0) {
            val step = left.coerceIn(-10, 10)
            mouse(0, 0, step); left -= step; Thread.sleep(8)
        }
    }

    /** 글자 입력: 영어는 그대로, 한글은 두벌식 키로, 섞이면 한/영 전환 */
    private fun type(text: String) = io.execute {
        val p = KeyMap.plan(text, Prefs.hidKorean(app))
        for (t in p.tokens) {
            when (t) {
                is KeyMap.Token.ToggleHanEng -> { keyNow(KeyMap.Key(KeyMap.HANGUL)); Thread.sleep(40) }
                is KeyMap.Token.Press -> keyNow(t.key)
            }
        }
        Prefs.setHidKorean(app, p.endsKorean)
        if (p.unsupported > 0) status("이모지 등 ${p.unsupported}개는 키보드로 칠 수 없어서 건너뛰었습니다")
    }

    // ---------------- 웹툰 자동 스크롤 ----------------
    @Volatile private var autoScroll = false
    private val autoTick = object : Runnable {
        override fun run() {
            if (!autoScroll || !connected) return
            wheel(-1)
            val speed = Settings.f(app, "w_speed").coerceAtLeast(0.01f)   // 화면/초
            val ms = (100f / (speed * 1080f) * 1000f).toLong().coerceIn(20, 5000)
            main.postDelayed(this, ms)
        }
    }
    private fun stopAutoScroll() { autoScroll = false; main.removeCallbacks(autoTick) }

    // ---------------- 리모컨 명령 → 마우스/키보드 ----------------
    private var scrollAcc = 0f
    private var lastNav = 0L

    fun handle(cmd: String) {
        val t = cmd.split(" ").filter { it.isNotEmpty() }
        if (t.isEmpty() || !connected) return
        try {
            when (t[0]) {
                "MOVE" -> {
                    // 정규화 이동량 → 픽셀 (1.0 = 약 1000px)
                    val dx = (t[1].toFloat() * 1000).roundToInt(); val dy = (t[2].toFloat() * 1000).roundToInt()
                    if (dx != 0 || dy != 0) io.execute { mouse(dx, dy) }
                }
                "CLICK", "TAP", "PAUSE_CLICK" -> click(1)
                "DCLICK", "DTAP", "LIKE" -> click(1, 2)
                "RCLICK", "LCLICK", "LONG" -> click(2)
                "MCLICK" -> click(4)
                "SCROLL" -> {
                    // 손가락을 위로(dy<0) = 페이지 아래로 = 휠 음수 (노트북 터치패드와 같음)
                    scrollAcc += t[2].toFloat() * 12f
                    val n = scrollAcc.toInt()
                    if (n != 0) { wheel(n); scrollAcc -= n }
                }
                "SWIPE" -> {
                    val pts = t.drop(2).map { it.split(",").let { p -> p[0].toFloat() to p[1].toFloat() } }
                    if (pts.size >= 2) wheel(((pts.last().second - pts.first().second) * 15).roundToInt())
                }
                "NEXT", "PREV" -> {
                    stopAutoScroll()
                    val now = System.currentTimeMillis()
                    if (now - lastNav < Settings.f(app, "n_cool").toLong()) return
                    lastNav = now
                    val fwd = t[0] == "NEXT"
                    if (Settings.s(app, "n_profile") == "webtoon") {
                        val n = (Settings.f(app, "w_len") * 10).roundToInt().coerceAtLeast(1)
                        wheel(if (fwd) -n else n)
                    } else key(if (fwd) KeyMap.DOWN else KeyMap.UP)   // 유튜브 쇼츠 등은 ↓↑
                }
                "PAUSE" -> key(KeyMap.SPACE)
                "BACK" -> key(KeyMap.LEFT, KeyMap.MOD_ALT)
                "HOME" -> key(0x07, KeyMap.MOD_GUI) // Win+D
                "SYS" -> when (t[1]) {
                    "HOME" -> key(0x07, KeyMap.MOD_GUI)                         // Win+D 바탕화면
                    "RECENTS" -> key(KeyMap.TAB, KeyMap.MOD_GUI)                // Win+Tab
                    "NOTIF" -> key(0x11, KeyMap.MOD_GUI)                        // Win+N
                    "QS" -> key(0x04, KeyMap.MOD_GUI)                           // Win+A
                    "SHOT" -> key(0x16, KeyMap.MOD_GUI or KeyMap.MOD_SHIFT)     // Win+Shift+S
                    "LOCK" -> key(0x0F, KeyMap.MOD_GUI)                         // Win+L (진짜 키보드라 됨)
                }
                "VOL" -> media(when (t[1]) { "UP" -> 0xE9; "DOWN" -> 0xEA; else -> 0xE2 })
                "MEDIA" -> media(when (t[1]) { "NEXT" -> 0xB5; "PREV" -> 0xB6; else -> 0xCD })
                "KEY" -> keyByName(t[1])
                "HOTKEY" -> {
                    var mods = 0; var code = 0
                    t.drop(1).forEach {
                        when (it.uppercase()) {
                            "CTRL" -> mods = mods or KeyMap.MOD_CTRL; "SHIFT" -> mods = mods or KeyMap.MOD_SHIFT
                            "ALT" -> mods = mods or KeyMap.MOD_ALT; "WIN", "CMD" -> mods = mods or KeyMap.MOD_GUI
                            else -> code = KeyMap.ascii(it.lowercase()[0])?.code ?: 0
                        }
                    }
                    if (code != 0) key(code, mods)
                }
                "TEXT" -> type(String(Base64.decode(t[1], Base64.DEFAULT), Charsets.UTF_8))
                "WAUTO" -> if (t[1] == "ON") { autoScroll = true; main.removeCallbacks(autoTick); main.post(autoTick) } else stopAutoScroll()
                // CFG, CURSOR, CENTER, CSWIPE: 패드 전용 → 무시
            }
        } catch (e: Exception) {
            Log.w("HidMouse", "bad command $cmd", e)
        }
    }

    private fun keyByName(n: String) {
        when (n.uppercase()) {
            "ENTER" -> key(KeyMap.ENTER); "BACKSPACE" -> key(KeyMap.BACKSPACE); "ESC" -> key(KeyMap.ESC)
            "TAB" -> key(KeyMap.TAB); "LEFT" -> key(KeyMap.LEFT); "RIGHT" -> key(KeyMap.RIGHT)
            "UP" -> key(KeyMap.UP); "DOWN" -> key(KeyMap.DOWN); "SPACE" -> key(KeyMap.SPACE)
            "F11" -> key(KeyMap.F11); "PAGEUP" -> key(KeyMap.PAGE_UP); "PAGEDOWN" -> key(KeyMap.PAGE_DOWN)
            "DELETE" -> key(KeyMap.DELETE)
            "HANGUL" -> key(KeyMap.HANGUL) // 앱이 기억하는 한/영 상태는 입력 창에서 함께 바꿈
        }
    }
}
