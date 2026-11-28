package com.finger.remote

/**
 * 글자 → 키보드 키 변환 (블루투스 키보드로 컴퓨터에 타이핑할 때 사용).
 * 안드로이드 의존성 없는 순수 로직 → 단위 테스트로 검증.
 *
 * 블루투스 키보드는 "글자"가 아니라 "키 위치"를 보냄. 그래서
 *  - 영어/숫자/기호: 미국식 자판 키 + Shift
 *  - 한글: 두벌식 자판에서 그 글자를 치는 키 순서 (한 = g,k,s). 컴퓨터가 '한글' 입력 상태여야 함
 *  - 한글↔영어가 섞이면 중간에 한/영 키를 눌러 전환
 */
object KeyMap {

    /** HID 키 코드 (USB HID Usage Tables, Keyboard page 0x07) */
    const val ENTER = 0x28; const val ESC = 0x29; const val BACKSPACE = 0x2A; const val TAB = 0x2B
    const val SPACE = 0x2C; const val RIGHT = 0x4F; const val LEFT = 0x50; const val DOWN = 0x51; const val UP = 0x52
    const val PAGE_UP = 0x4B; const val PAGE_DOWN = 0x4E; const val HOME = 0x4A; const val END = 0x4D
    const val F11 = 0x44; const val DELETE = 0x4C
    /** 한/영 (LANG1) */
    const val HANGUL = 0x90
    const val HANJA = 0x91

    const val MOD_CTRL = 0x01; const val MOD_SHIFT = 0x02; const val MOD_ALT = 0x04; const val MOD_GUI = 0x08

    data class Key(val code: Int, val mods: Int = 0)

    /** 영어 자판 한 글자 → 키 (없으면 null) */
    fun ascii(c: Char): Key? {
        return when (c) {
            in 'a'..'z' -> Key(0x04 + (c - 'a'))
            in 'A'..'Z' -> Key(0x04 + (c - 'A'), MOD_SHIFT)
            in '1'..'9' -> Key(0x1E + (c - '1'))
            '0' -> Key(0x27)
            ' ' -> Key(SPACE); '\n' -> Key(ENTER); '\t' -> Key(TAB)
            '-' -> Key(0x2D); '_' -> Key(0x2D, MOD_SHIFT)
            '=' -> Key(0x2E); '+' -> Key(0x2E, MOD_SHIFT)
            '[' -> Key(0x2F); '{' -> Key(0x2F, MOD_SHIFT)
            ']' -> Key(0x30); '}' -> Key(0x30, MOD_SHIFT)
            '\\' -> Key(0x31); '|' -> Key(0x31, MOD_SHIFT)
            ';' -> Key(0x33); ':' -> Key(0x33, MOD_SHIFT)
            '\'' -> Key(0x34); '"' -> Key(0x34, MOD_SHIFT)
            '`' -> Key(0x35); '~' -> Key(0x35, MOD_SHIFT)
            ',' -> Key(0x36); '<' -> Key(0x36, MOD_SHIFT)
            '.' -> Key(0x37); '>' -> Key(0x37, MOD_SHIFT)
            '/' -> Key(0x38); '?' -> Key(0x38, MOD_SHIFT)
            '!' -> Key(0x1E, MOD_SHIFT); '@' -> Key(0x1F, MOD_SHIFT); '#' -> Key(0x20, MOD_SHIFT)
            '$' -> Key(0x21, MOD_SHIFT); '%' -> Key(0x22, MOD_SHIFT); '^' -> Key(0x23, MOD_SHIFT)
            '&' -> Key(0x24, MOD_SHIFT); '*' -> Key(0x25, MOD_SHIFT); '(' -> Key(0x26, MOD_SHIFT)
            ')' -> Key(0x27, MOD_SHIFT)
            else -> null
        }
    }

    // ---------------- 한글 → 두벌식 ----------------
    private val CHO = listOf("r", "R", "s", "e", "E", "f", "a", "q", "Q", "t", "T", "d", "w", "W", "c", "z", "x", "v", "g")
    private val JUNG = listOf("k", "o", "i", "O", "j", "p", "u", "P", "h", "hk", "ho", "hl", "y", "n", "nj", "np", "nl", "b", "m", "ml", "l")
    private val JONG = listOf("", "r", "R", "rt", "s", "sw", "sg", "e", "f", "fr", "fa", "fq", "ft", "fx", "fv", "fg",
        "a", "q", "qt", "t", "T", "d", "w", "c", "z", "x", "v", "g")
    /** 낱자 ㄱ(0x3131) ~ ㅣ(0x3163) */
    private val JAMO = listOf(
        "r", "R", "rt", "s", "sw", "sg", "e", "E", "f", "fr", "fa", "fq", "ft", "fx", "fv", "fg", "a", "q", "Q", "qt",
        "t", "T", "d", "w", "W", "c", "z", "x", "v", "g",
        "k", "o", "i", "O", "j", "p", "u", "P", "h", "hk", "ho", "hl", "y", "n", "nj", "np", "nl", "b", "m", "ml", "l")

    fun isHangul(c: Char) = c in '가'..'힣' || c in 'ㄱ'..'ㅣ'

    /** 한글 한 글자 → 두벌식 키 문자열 (대문자 = Shift) */
    fun dubeolsik(c: Char): String = when (c) {
        in '가'..'힣' -> {
            val i = c - '가'
            CHO[i / 588] + JUNG[(i % 588) / 28] + JONG[i % 28]
        }
        in 'ㄱ'..'ㅣ' -> JAMO[c - 'ㄱ']
        else -> c.toString()
    }

    sealed class Token {
        data class Press(val key: Key) : Token()
        object ToggleHanEng : Token() { override fun toString() = "TOGGLE" }
    }

    data class Plan(val tokens: List<Token>, val endsKorean: Boolean, val unsupported: Int)

    /**
     * 입력 계획 세우기.
     * @param startKorean 컴퓨터가 지금 한글 입력 상태인지
     * 숫자·기호·공백은 한/영 상태와 무관하므로 전환하지 않음.
     */
    fun plan(text: String, startKorean: Boolean): Plan {
        val out = ArrayList<Token>()
        var korean = startKorean
        var bad = 0
        for (c in text) {
            // 이모지 등 2칸짜리 문자는 키보드로 칠 수 없음 → 1개로 세고 건너뜀
            if (c.isLowSurrogate()) continue
            if (c.isHighSurrogate()) { bad++; continue }
            val needKorean: Boolean? = when {
                isHangul(c) -> true
                c in 'a'..'z' || c in 'A'..'Z' -> false
                else -> null
            }
            if (needKorean != null && needKorean != korean) {
                out += Token.ToggleHanEng
                korean = needKorean
            }
            if (isHangul(c)) {
                dubeolsik(c).forEach { k -> out += Token.Press(ascii(k)!!) }
            } else {
                val k = ascii(c)
                if (k != null) out += Token.Press(k) else bad++ // 이모지 등은 키보드로 칠 수 없음
            }
        }
        return Plan(out, korean, bad)
    }
}
