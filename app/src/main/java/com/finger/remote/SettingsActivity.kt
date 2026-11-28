package com.finger.remote

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial
import kotlin.math.roundToInt

/** Settings.items 정의를 그대로 화면으로 그려주는 설정 화면 */
class SettingsActivity : ThemedActivity() {

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun color(id: Int) = ContextCompat.getColor(this, id)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        build()
    }

    private fun build() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(40))
        }
        col.addView(TextView(this).apply {
            text = "⚙ 설정"; textSize = 24f; setTypeface(null, Typeface.BOLD); setTextColor(color(R.color.text))
        })
        col.addView(TextView(this).apply {
            text = if (RemoteHub.connected) "● 패드에 연결됨 – 바꾸는 즉시 적용됩니다"
            else "패드 관련 설정은 다음 연결 때 전송됩니다"
            textSize = 13f
            setTextColor(color(if (RemoteHub.connected) R.color.ok else R.color.sub))
        })

        var card: LinearLayout? = null
        Settings.items.forEach { item ->
            when (item) {
                is Settings.Section -> {
                    col.addView(TextView(this).apply {
                        text = item.title; textSize = 16f; setTypeface(null, Typeface.BOLD)
                        setTextColor(ThemeUtil.primary(this@SettingsActivity)); setPadding(0, dp(22), 0, dp(6))
                    })
                    card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.card_bg)
                        setPadding(dp(14), dp(8), dp(14), dp(8))
                    }
                    col.addView(card)
                }
                is Settings.Slider -> card?.addView(slider(item))
                is Settings.Toggle -> card?.addView(toggle(item))
                is Settings.Choice -> card?.addView(choice(item))
            }
        }

        col.addView(MaterialButton(this).apply {
            text = "기본값으로 되돌리기"
            setOnClickListener {
                AlertDialog.Builder(this@SettingsActivity)
                    .setMessage("모든 설정을 기본값으로 되돌릴까요?")
                    .setPositiveButton("되돌리기") { _, _ -> Settings.reset(this@SettingsActivity); build() }
                    .setNegativeButton("취소", null).show()
            }
            (layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(24)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })

        setContentView(ScrollView(this).apply { addView(col) })
    }

    private fun desc(t: String) = TextView(this).apply {
        text = t; textSize = 12f; setTextColor(color(R.color.sub))
    }

    private fun slider(s: Settings.Slider): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, dp(4)) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply { text = s.title; textSize = 15f; setTextColor(color(R.color.text)) }
        val value = TextView(this).apply {
            textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(ThemeUtil.secondary(this@SettingsActivity)); gravity = Gravity.END
        }
        row.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(value)
        box.addView(row)
        if (s.desc.isNotEmpty()) box.addView(desc(s.desc))

        val steps = ((s.max - s.min) / s.step).roundToInt()
        fun toValue(p: Int) = s.min + p * s.step
        val cur = Settings.f(this, s.key)
        value.text = s.fmt(cur)

        // 세밀 조정용 − / + 버튼
        val ctl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val seek = SeekBar(this).apply { max = steps; progress = ((cur - s.min) / s.step).roundToInt() }
        fun small(t: String, d: Int) = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = t; minWidth = 0; minimumWidth = 0; setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { seek.progress = (seek.progress + d).coerceIn(0, steps) }
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                val v = toValue(p); value.text = s.fmt(v)
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) { Settings.setF(this@SettingsActivity, s.key, toValue(sb.progress)) }
        })
        // − / + 는 바로 저장
        val minus = small("−", -1); val plus = small("+", 1)
        listOf(minus, plus).forEach { b ->
            val old = b
            old.setOnClickListener {
                seek.progress = (seek.progress + if (b === minus) -1 else 1).coerceIn(0, steps)
                Settings.setF(this, s.key, toValue(seek.progress))
            }
        }
        ctl.addView(minus)
        ctl.addView(seek, LinearLayout.LayoutParams(0, -2, 1f))
        ctl.addView(plus)
        box.addView(ctl)
        return box
    }

    private fun toggle(t: Settings.Toggle): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
        box.addView(SwitchMaterial(this).apply {
            text = t.title; textSize = 15f; setTextColor(color(R.color.text))
            isChecked = Settings.b(this@SettingsActivity, t.key)
            setOnCheckedChangeListener { _, v -> Settings.setB(this@SettingsActivity, t.key, v) }
        })
        if (t.desc.isNotEmpty()) box.addView(desc(t.desc))
        return box
    }

    private fun choice(c: Settings.Choice): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, dp(4)) }
        box.addView(TextView(this).apply { text = c.title; textSize = 15f; setTextColor(color(R.color.text)) })
        val group = RadioGroup(this)
        val cur = Settings.s(this, c.key)
        c.options.forEachIndexed { i, (v, label) ->
            group.addView(RadioButton(this).apply {
                id = View.generateViewId(); text = label; textSize = 14f
                setTextColor(color(R.color.text)); isChecked = v == cur; tag = v
            })
        }
        group.setOnCheckedChangeListener { g, id ->
            val v = g.findViewById<RadioButton>(id)?.tag as? String ?: return@setOnCheckedChangeListener
            Settings.setS(this, c.key, v)
            // 테마는 바로 적용
            if (c.key == "ui_mode") ThemeUtil.applyNightMode(this)
            if (c.key == "ui_accent") recreate()
        }
        box.addView(group)
        return box
    }
}
