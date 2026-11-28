package com.finger.remote

import com.finger.remote.KeyMap.Token
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyMapTest {

    @Test fun dubeolsikSyllables() {
        assertEquals("gksrmf", "한글".map(KeyMap::dubeolsik).joinToString(""))
        assertEquals("dkssudgktpdy", "안녕하세요".map(KeyMap::dubeolsik).joinToString(""))
        assertEquals("ekfr", KeyMap.dubeolsik('닭'))        // 겹받침 ㄺ
        assertEquals("dho", KeyMap.dubeolsik('왜'))         // 겹모음 ㅙ
        assertEquals("qnpfr", KeyMap.dubeolsik('뷁'))       // ㅞ + ㄺ
        assertEquals("Rkf", KeyMap.dubeolsik('깔'))         // 쌍자음 = Shift
        assertEquals("Tkd", KeyMap.dubeolsik('쌍'))
        assertEquals("dmlTk", "의싸".map(KeyMap::dubeolsik).joinToString(""))
        assertEquals("gl", KeyMap.dubeolsik('히'))
    }

    @Test fun jamo() {
        assertEquals("zz", "ㅋㅋ".map(KeyMap::dubeolsik).joinToString(""))
        assertEquals("hk", KeyMap.dubeolsik('ㅘ'))
        assertEquals("qt", KeyMap.dubeolsik('ㅄ'))
        assertEquals("l", KeyMap.dubeolsik('ㅣ'))
        assertEquals("r", KeyMap.dubeolsik('ㄱ'))
    }

    @Test fun asciiKeys() {
        assertEquals(KeyMap.Key(0x04), KeyMap.ascii('a'))
        assertEquals(KeyMap.Key(0x1D, KeyMap.MOD_SHIFT), KeyMap.ascii('Z'))
        assertEquals(KeyMap.Key(0x27), KeyMap.ascii('0'))
        assertEquals(KeyMap.Key(0x1F, KeyMap.MOD_SHIFT), KeyMap.ascii('@'))
        assertEquals(KeyMap.Key(0x38, KeyMap.MOD_SHIFT), KeyMap.ascii('?'))
        assertEquals(null, KeyMap.ascii('가'))
    }

    private fun render(p: KeyMap.Plan): String = p.tokens.joinToString("") {
        when (it) {
            is Token.ToggleHanEng -> "|"
            is Token.Press -> {
                // 키 코드를 다시 글자로 (검증용)
                val c = it.key.code
                val base = when (c) {
                    in 0x04..0x1D -> ('a' + (c - 0x04)).toString()
                    in 0x1E..0x26 -> ('1' + (c - 0x1E)).toString()
                    0x27 -> "0"; KeyMap.SPACE -> " "; else -> "#"
                }
                if (it.key.mods and KeyMap.MOD_SHIFT != 0) base.uppercase() else base
            }
        }
    }

    @Test fun planMixedText() {
        // 영어 상태에서 시작: 한글 앞에서 전환, 영어 앞에서 다시 전환. 숫자·공백은 전환 안 함
        val p = KeyMap.plan("안녕 hi 123 ㅋ", startKorean = false)
        assertEquals("|dkssud |hi 123 |z", render(p))
        assertEquals(true, p.endsKorean)
    }

    @Test fun planAlreadyKorean() {
        val p = KeyMap.plan("한글", startKorean = true)
        assertEquals("gksrmf", render(p))
        assertEquals(true, p.endsKorean)
    }

    @Test fun planEnglishFromKorean() {
        val p = KeyMap.plan("OK", startKorean = true)
        assertEquals("|OK", render(p))
        assertEquals(false, p.endsKorean)
    }

    @Test fun planCountsUnsupported() {
        val p = KeyMap.plan("a😀", startKorean = false)
        assertEquals(1, p.unsupported)
    }
}
