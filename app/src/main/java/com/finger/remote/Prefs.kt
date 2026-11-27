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

    fun sens(c: Context) = sp(c).getInt("sens", 7)
    fun setSens(c: Context, v: Int) = sp(c).edit().putInt("sens", v).apply()

    fun autoSec(c: Context) = sp(c).getInt("autoSec", 15)
    fun setAutoSec(c: Context, v: Int) = sp(c).edit().putInt("autoSec", v).apply()
}
