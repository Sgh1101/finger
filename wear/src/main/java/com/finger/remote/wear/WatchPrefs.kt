package com.finger.remote.wear

import android.content.Context

object WatchPrefs {
    private fun sp(c: Context) = c.getSharedPreferences("watch", Context.MODE_PRIVATE)
    fun gestures(c: Context) = sp(c).getBoolean("gestures", false)
    fun setGestures(c: Context, v: Boolean) = sp(c).edit().putBoolean("gestures", v).apply()
    fun pinch(c: Context) = sp(c).getBoolean("pinch", true)
    fun setPinch(c: Context, v: Boolean) = sp(c).edit().putBoolean("pinch", v).apply()
    fun flick(c: Context) = sp(c).getBoolean("flick", true)
    fun setFlick(c: Context, v: Boolean) = sp(c).edit().putBoolean("flick", v).apply()
    fun invert(c: Context) = sp(c).getBoolean("invert", false)
    fun setInvert(c: Context, v: Boolean) = sp(c).edit().putBoolean("invert", v).apply()
    /** 1(둔감)~10(민감) */
    fun pinchSens(c: Context) = sp(c).getInt("pinchSens", 5)
    fun setPinchSens(c: Context, v: Int) = sp(c).edit().putInt("pinchSens", v).apply()
    fun flickSens(c: Context) = sp(c).getInt("flickSens", 5)
    fun setFlickSens(c: Context, v: Int) = sp(c).edit().putInt("flickSens", v).apply()

    // 민감도 → 임계값 (민감할수록 낮은 임계값)
    fun pinchThreshold(c: Context) = 5.0f - (pinchSens(c) - 1) * 0.42f   // 5.0 ~ 1.2 m/s²
    fun flickThreshold(c: Context) = 10f - (flickSens(c) - 1) * 0.8f     // 10 ~ 2.8 rad/s
}
