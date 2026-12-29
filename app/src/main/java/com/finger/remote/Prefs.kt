package com.finger.remote

import android.content.Context
import kotlin.random.Random

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("finger", Context.MODE_PRIVATE)

    fun pin(c: Context): String {
        val p = sp(c).getString("pin", null)
        if (p != null) return p
        return newPin(c)
    }

    fun newPin(c: Context): String {
        val p = Random.nextInt(1000, 10000).toString()
        sp(c).edit().putString("pin", p).apply()
        return p
    }

    fun lastHost(c: Context) = sp(c).getString("lastHost", "") ?: ""
    fun lastPin(c: Context) = sp(c).getString("lastPin", "") ?: ""
    fun saveLast(c: Context, host: String, pin: String) =
        sp(c).edit().putString("lastHost", host).putString("lastPin", pin).apply()

    fun volumeKeys(c: Context) = sp(c).getBoolean("volKeys", true)
    fun setVolumeKeys(c: Context, v: Boolean) = sp(c).edit().putBoolean("volKeys", v).apply()

    // 마지막 연결 대상 (앱이 죽었다 살아나도 자동 재접속하기 위해 저장)
    fun saveTarget(c: Context, type: String, addr: String, pin: String) =
        sp(c).edit().putString("tType", type).putString("tAddr", addr).putString("tPin", pin).apply()
    fun targetType(c: Context) = sp(c).getString("tType", "") ?: ""
    fun targetAddr(c: Context) = sp(c).getString("tAddr", "") ?: ""
    fun targetPin(c: Context) = sp(c).getString("tPin", "") ?: ""
    fun targetName(c: Context) = sp(c).getString("tName", "") ?: ""
    fun saveTargetName(c: Context, name: String) = sp(c).edit().putString("tName", name).apply()

    /** 기기마다 마지막으로 맞았던 PIN (다음부터는 누르기만 하면 연결) */
    fun pinFor(c: Context, key: String) = sp(c).getString("pin:$key", "") ?: ""
    fun savePinFor(c: Context, key: String, pin: String) = sp(c).edit().putString("pin:$key", pin).apply()
    fun autoReconnect(c: Context) = sp(c).getBoolean("autoRe", false)
    fun setAutoReconnect(c: Context, v: Boolean) = sp(c).edit().putBoolean("autoRe", v).apply()
    fun askedBattery(c: Context) = sp(c).getBoolean("askedBat", false)
    fun setAskedBattery(c: Context) = sp(c).edit().putBoolean("askedBat", true).apply()

    /** 블루투스 키보드로 입력할 때 컴퓨터가 지금 한글 입력 상태인지 (앱이 기억) */
    fun hidKorean(c: Context) = sp(c).getBoolean("hidKo", false)
    fun setHidKorean(c: Context, v: Boolean) = sp(c).edit().putBoolean("hidKo", v).apply()

    fun sens(c: Context) = sp(c).getInt("sens", 7)
    fun setSens(c: Context, v: Int) = sp(c).edit().putInt("sens", v).apply()

    fun autoSec(c: Context) = sp(c).getInt("autoSec", 15)
    fun setAutoSec(c: Context, v: Int) = sp(c).edit().putInt("autoSec", v).apply()
}
