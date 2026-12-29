package com.finger.remote

import android.content.Context
import java.util.Locale

/**
 * 모든 설정의 정의(제목·범위·기본값)를 한 곳에 모음.
 * pad = true 인 항목은 태블릿에서 실행되는 값 → 바뀌면 "CFG 키 값" 명령으로 패드에 전송·저장됨.
 */
object Settings {

    sealed class Item(val key: String)
    class Section(val title: String, val icon: Int, val desc: String = "", val open: Boolean = false) : Item("")
    class Slider(
        key: String, val title: String, val min: Float, val max: Float, val step: Float,
        val def: Float, val pad: Boolean = false, val desc: String = "",
        val fmt: (Float) -> String = { String.format(Locale.US, "%.1f", it) },
    ) : Item(key)
    class Toggle(key: String, val title: String, val def: Boolean, val pad: Boolean = false, val desc: String = "") : Item(key)
    class Choice(
        key: String, val title: String, val options: List<Pair<String, String>>, val def: String,
        val pad: Boolean = false,
    ) : Item(key)

    private val x = { v: Float -> String.format(Locale.US, "×%.1f", v) }
    private val pct = { v: Float -> "${(v * 100).toInt()}%" }
    private val ms = { v: Float -> "${v.toInt()}ms" }
    private val sec = { v: Float -> if (v <= 0f) "안 숨김" else "${v.toInt()}초" }
    private val dp = { v: Float -> "${v.toInt()}dp" }

    val items: List<Item> = listOf(
        Section("화면 테마", R.drawable.ic_theme, open = true),
        Choice("ui_mode", "밝기", listOf("system" to "자동", "light" to "밝게", "dark" to "어둡게"), "system"),
        Choice("ui_accent", "포인트 색상", listOf("pink" to "핑크", "blue" to "블루", "green" to "그린",
            "purple" to "퍼플", "orange" to "오렌지", "mono" to "모노"), "pink"),

        Section("자주 쓰는 설정", R.drawable.ic_settings, open = true),
        Toggle("g_haptic", "진동 피드백", true),
        Toggle("g_vol", "폰 볼륨키로 조작하기", true),
        Choice("g_vol_fn", "볼륨키가 할 일", listOf(
            "nav" to "다음/이전 넘기기", "volume" to "태블릿 볼륨 조절"), "nav"),
        Toggle("g_vol_invert", "볼륨키 방향 반대로", false, desc = "넘기기 기본: 볼륨↓ = 다음, 볼륨↑ = 이전"),
        Toggle("g_screen_on", "리모컨 화면 켜짐 유지", true),
        Slider("g_auto", "자동 넘기기 간격", 3f, 120f, 1f, 15f, fmt = { "${it.toInt()}초" }),

        Section("커서 움직임", R.drawable.ic_mouse, "속도, 가속, 떨림 보정"),
        Slider("m_speed", "커서 속도", 0.2f, 5f, 0.1f, 1.2f, fmt = x, desc = "손가락을 같은 거리만큼 움직였을 때 커서가 가는 거리"),
        Slider("m_accel", "가속 강도", 0f, 3f, 0.1f, 1f, fmt = { if (it == 0f) "끔" else x(it) },
            desc = "빠르게 움직일수록 더 멀리 가게 함. 0이면 손가락 이동과 정확히 비례"),
        Slider("m_accel_max", "최대 가속", 1f, 6f, 0.5f, 3.5f, fmt = x, desc = "가속이 붙어도 이 배수 이상은 빨라지지 않음"),
        Slider("m_smooth", "떨림 보정", 0f, 0.8f, 0.1f, 0f, fmt = { if (it == 0f) "끔" else pct(it) },
            desc = "커서가 미세하게 떨리면 올리세요 (높을수록 부드럽지만 약간 늦게 따라옴)"),
        Toggle("m_tap_click", "터치 영역을 눌러 클릭", true, desc = "끄면 클릭 버튼으로만 클릭"),

        Section("마우스 스크롤", R.drawable.ic_down, "거리, 속도, 방향"),
        Slider("m_scroll", "스크롤 거리", 0.3f, 3f, 0.1f, 1f, fmt = x, desc = "두 손가락으로 쓸었을 때 태블릿에서 밀리는 거리"),
        Slider("m_scroll_speed", "스크롤 속도", 0.3f, 3f, 0.1f, 1f, fmt = x, desc = "높을수록 더 빠르게 튕김 (영상 넘기기는 빠른 게 잘 됨)"),
        Toggle("m_scroll_invert", "스크롤 방향 반대로", false),

        Section("커서 모양", R.drawable.ic_center, "크기, 색, 자동 숨김"),
        Slider("c_size", "커서 크기", 16f, 96f, 4f, 36f, pad = true, fmt = dp),
        Choice("c_color", "커서 색", listOf("white" to "흰색", "black" to "검정", "red" to "빨강",
            "yellow" to "노랑", "blue" to "파랑", "green" to "초록"), "white", pad = true),
        Slider("c_alpha", "커서 불투명도", 0.3f, 1f, 0.05f, 1f, pad = true, fmt = pct),
        Slider("c_hide", "자동 숨김", 0f, 120f, 5f, 20f, pad = true, fmt = sec, desc = "조작이 없으면 커서를 숨기는 시간"),

        Section("보는 것", R.drawable.ic_video, "영상인지 웹툰인지"),
        Choice("n_profile", "다음/이전 동작", listOf(
            "video" to "영상 – 릴스·쇼츠·틱톡 (아래 '영상 넘기기' 설정 사용)",
            "webtoon" to "웹툰·긴 글 – 정해진 양만큼 관성 없이 내림 (아래 '웹툰' 설정 사용)"), "video", pad = true),

        Section("웹툰", R.drawable.ic_book, "내리는 양, 자동으로 내리는 속도"),
        Slider("w_len", "한 번에 내리는 양", 0.2f, 0.9f, 0.05f, 0.7f, pad = true, fmt = pct,
            desc = "화면 높이 대비. 이어서 읽기 편하게 약간 겹치도록 70% 정도 추천"),
        Slider("w_ms", "내리는 시간", 150f, 1500f, 50f, 400f, pad = true, fmt = ms, desc = "길수록 천천히 부드럽게 내려감"),
        Slider("w_speed", "자동 스크롤 속도", 0.02f, 0.5f, 0.01f, 0.08f, pad = true,
            fmt = { String.format(Locale.US, "%.2f 화면/초", it) }),
        Toggle("w_tap_stop", "태블릿을 만지면 자동 스크롤 멈춤", true, pad = true),

        Section("영상 넘기기", R.drawable.ic_up, "방식, 방향, 연속 넘김 방지"),
        Choice("n_mode", "넘기기 방식", listOf(
            "fling" to "빠르게 튕기기 – 릴스·쇼츠·틱톡 (한 칸씩 딱 멈추는 화면)",
            "drag" to "한 화면만 끌기 – 일반 피드·웹·목록 (관성 없이 정확히 그만큼만)"), "fling", pad = true),
        Slider("n_cool", "연속 넘김 방지", 0f, 1500f, 50f, 400f, pad = true,
            fmt = { if (it == 0f) "끔" else "${it.toInt()}ms" },
            desc = "이 시간 안에 다시 들어온 다음/이전 명령은 무시 (한 번 눌렀는데 여러 개 넘어갈 때 늘리세요)"),
        Choice("n_dir", "넘기는 방향", listOf("up" to "위로 쓸기 (릴스·쇼츠·틱톡)", "left" to "왼쪽으로 쓸기 (스토리·사진)",
            "down" to "아래로 쓸기", "right" to "오른쪽으로 쓸기"), "up", pad = true),
        Slider("n_len", "스와이프 길이", 0.15f, 0.85f, 0.05f, 0.5f, pad = true, fmt = pct, desc = "화면 대비 쓸어 넘기는 거리"),
        Slider("n_ms", "스와이프 시간", 60f, 800f, 20f, 220f, pad = true, fmt = ms, desc = "짧을수록 빠르게 튕김. 안 넘어가면 줄이고, 두 개씩 넘어가면 늘리세요"),
        Slider("n_cross", "스와이프 위치", 0.1f, 0.9f, 0.05f, 0.5f, pad = true, fmt = pct,
            desc = "세로 넘기기면 가로 위치, 가로 넘기기면 세로 위치 (버튼 위를 피할 때)"),

        Section("좋아요 · 정지", R.drawable.ic_heart, "누르는 위치와 간격"),
        Slider("t_x", "탭 위치 (가로)", 0.05f, 0.95f, 0.05f, 0.5f, pad = true, fmt = pct),
        Slider("t_y", "탭 위치 (세로)", 0.05f, 0.95f, 0.05f, 0.5f, pad = true, fmt = pct),
        Slider("t_dgap", "더블탭 간격", 60f, 300f, 10f, 130f, pad = true, fmt = ms, desc = "좋아요가 안 눌리면 줄여보세요"),
        Slider("t_tap_ms", "탭 누르는 시간", 20f, 200f, 10f, 40f, pad = true, fmt = ms),

        Section("터치 모드", R.drawable.ic_touch, "쓸기 거리와 속도"),
        Slider("s_len", "스와이프 거리 배율", 0.5f, 2.5f, 0.1f, 1f, fmt = x, desc = "폰에서 쓴 거리 대비 태블릿에서 쓸리는 거리"),
        Slider("s_speed", "스와이프 속도 배율", 0.3f, 3f, 0.1f, 1f, fmt = x, desc = "1보다 크면 태블릿에서 더 빠르게 재생"),
    )

    private val byKey = items.filter { it.key.isNotEmpty() }.associateBy { it.key }
    private fun sp(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun f(c: Context, key: String): Float {
        val d = (byKey[key] as Slider).def
        return sp(c).getFloat(key, d)
    }
    fun b(c: Context, key: String): Boolean = sp(c).getBoolean(key, (byKey[key] as Toggle).def)
    fun s(c: Context, key: String): String = sp(c).getString(key, (byKey[key] as Choice).def) ?: ""

    fun setF(c: Context, key: String, v: Float) { sp(c).edit().putFloat(key, v).apply(); pushIfPad(key, fmt(v)) }
    fun setB(c: Context, key: String, v: Boolean) { sp(c).edit().putBoolean(key, v).apply(); pushIfPad(key, v.toString()) }
    fun setS(c: Context, key: String, v: String) { sp(c).edit().putString(key, v).apply(); pushIfPad(key, v) }

    fun reset(c: Context) {
        sp(c).edit().clear().apply()
        pushAll(c)
    }

    private fun fmt(v: Float) = String.format(Locale.US, "%.3f", v)

    private fun pushIfPad(key: String, value: String) {
        val item = byKey[key] ?: return
        val pad = when (item) { is Slider -> item.pad; is Toggle -> item.pad; is Choice -> item.pad; else -> false }
        if (pad && RemoteHub.connected) RemoteHub.send("CFG $key $value")
    }

    /** 연결될 때마다 패드에 전체 설정 전송 */
    fun pushAll(c: Context) {
        items.forEach {
            when (it) {
                is Slider -> if (it.pad) RemoteHub.send("CFG ${it.key} ${fmt(f(c, it.key))}")
                is Toggle -> if (it.pad) RemoteHub.send("CFG ${it.key} ${b(c, it.key)}")
                is Choice -> if (it.pad) RemoteHub.send("CFG ${it.key} ${s(c, it.key)}")
                else -> {}
            }
        }
    }
}
