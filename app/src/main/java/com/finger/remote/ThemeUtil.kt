package com.finger.remote

import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate

/** 다크/라이트 모드와 포인트 색상 */
object ThemeUtil {

    fun themeRes(c: Context): Int = when (Settings.s(c, "ui_accent")) {
        "blue" -> R.style.AppTheme_Blue
        "green" -> R.style.AppTheme_Green
        "purple" -> R.style.AppTheme_Purple
        "orange" -> R.style.AppTheme_Orange
        "mono" -> R.style.AppTheme_Mono
        else -> R.style.AppTheme_Pink
    }

    /** 앱 전체 다크/라이트 적용 (앱 시작 시, 설정 변경 시) */
    fun applyNightMode(c: Context) {
        AppCompatDelegate.setDefaultNightMode(
            when (Settings.s(c, "ui_mode")) {
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    fun attr(c: Context, attr: Int): Int {
        val tv = TypedValue()
        c.theme.resolveAttribute(attr, tv, true)
        return tv.data
    }

    fun primary(c: Context) = attr(c, com.google.android.material.R.attr.colorPrimary)
    fun secondary(c: Context) = attr(c, com.google.android.material.R.attr.colorSecondary)
}

/** 모든 화면의 부모: 선택한 포인트 색 적용, 설정에서 바뀌면 다시 그림 */
open class ThemedActivity : AppCompatActivity() {
    private var appliedTheme = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        appliedTheme = ThemeUtil.themeRes(this)
        setTheme(appliedTheme)
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        if (ThemeUtil.themeRes(this) != appliedTheme) recreate()
    }
}
