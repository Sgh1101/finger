package com.finger.remote

import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 폰(리모컨) ↔ 패드(수신기) 사이의 텍스트 프로토콜.
 * 한 줄 = 한 명령. 좌표는 0.0~1.0 정규화 값이라 화면 크기/방향이 달라도 그대로 매핑됩니다.
 *
 *  C→S  HELLO <pin>                  연결 직후 PIN 인증
 *  S→C  OK <기기이름> | DENY
 *  C→S  SWIPE <ms> x,y x,y ...       실제 손가락 궤적 재생
 *       TAP x y | DTAP x y | LONG x y <ms>
 *       NEXT | PREV | BACK | HOME | PING
 *  S→C  PONG
 */
object Protocol {
    const val DEFAULT_PORT = 47123
    /** 프로토콜 기능 버전. 홈/볼륨(SYS, VOL)은 7부터 */
    const val VERSION = 8
    const val MIN_PAD_VERSION_FOR_SYSTEM = 7
    const val SERVICE_TYPE = "_fingerremote._tcp."
    val BT_UUID: java.util.UUID = java.util.UUID.fromString("6f1e2a40-8c3b-4d7e-9a51-2b6c0f4e7d19")

    fun localIpv4(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .map { it.hostAddress ?: "" }
            .filter { it.isNotEmpty() }
    } catch (e: Exception) {
        emptyList()
    }

    /** 폰에 알려 줄 주소 하나. VPN 등은 빼고 Wi-Fi(wlan)를 먼저 고름 */
    fun wifiIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull() ?: localIpv4().firstOrNull()

    fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.4f", v.coerceIn(0f, 1f))
}
