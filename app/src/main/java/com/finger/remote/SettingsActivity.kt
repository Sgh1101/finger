package com.finger.remote

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial
import kotlin.math.roundToInt

/** Settings.items 정의를 그대로 화면으로 그려주는 설정 화면. 자주 쓰는 묶음만 펼쳐 둔다. */
class SettingsActivity : ThemedActivity() {

    private val opened = HashSet<String>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun color(id: Int) = ContextCompat.getColor(this, id)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        opened += savedInstanceState?.getStringArrayList("opened")
            ?: Settings.items.filterIsInstance<Settings.Section>().filter { it.open }.map { it.title }
        build()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putStringArrayList("opened", ArrayList(opened))
    }

    private fun build() {
        val side = resources.getDimensionPixelSize(R.dimen.screen_pad)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(side, dp(8), side, dp(40))
        }
        col.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56)
            addView(ImageButton(context).apply {
                setImageResource(R.drawable.ic_back); setColorFilter(color(R.color.text)); contentDescription = "뒤로"
                setPadding(dp(12), dp(12), dp(12), dp(12))
                val tv = android.util.TypedValue()
                theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true); setBackgroundResource(tv.resourceId)
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = -dp(12) })
            addView(TextView(context).apply { text = "설정"; textSize = 22f; setTypeface(null, Typeface.BOLD); setTextColor(color(R.color.text)); setPadding(dp(4), 0, 0, 0) })
        })
        col.addView(TextView(this).apply {
            text = if (RemoteHub.connected) "바꾸면 연결된 기기에 바로 적용돼요." else "태블릿에 쓰이는 설정은 다음에 연결할 때 적용돼요."
            textSize = 14f; setTextColor(color(R.color.sub))
        })

        var card: LinearLayout? = null
        Settings.items.forEach { item ->
            when (item) {
                is Settings.Section -> card = section(col, item)
                is Settings.Slider -> card?.addView(slider(item))
                is Settings.Toggle -> card?.addView(toggle(item))
                is Settings.Choice -> card?.addView(when (item.key) {
                    "ui_mode" -> segmented(item)
                    "ui_accent" -> swatches(item)
                    else -> choice(item)
                })
            }
        }

        col.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "기본값으로 되돌리기"
            setOnClickListener {
                AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("모든 설정을 처음으로 되돌릴까요?")
                    .setMessage("테마와 속도, 넘기기 설정이 모두 기본값이 돼요. 연결 정보는 그대로예요.")
                    .setPositiveButton("되돌리기") { _, _ ->
                        Settings.reset(this@SettingsActivity); ThemeUtil.applyNightMode(this@SettingsActivity); recreate()
                    }
                    .setNegativeButton("취소", null).show()
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(28) })

        setContentView(ScrollView(this).apply { addView(col) })
    }

    /** 접었다 펴는 묶음. 반환값에 항목을 채운다 */
    private fun section(col: LinearLayout, s: Settings.Section): LinearLayout {
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundResource(R.drawable.card_bg) }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), dp(14)) }
        val head = TextView(this).apply {
            textSize = 16f; setTextColor(color(R.color.text)); gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64); setPadding(dp(18), dp(12), dp(18), dp(12)); compoundDrawablePadding = dp(14)
            setBackgroundResource(R.drawable.card_press)
            text = android.text.SpannableStringBuilder(s.title).apply {
                setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, 0)
                if (s.desc.isNotEmpty()) {
                    val a = length; append("\n" + s.desc)
                    setSpan(android.text.style.AbsoluteSizeSpan(13, true), a, length, 0)
                    setSpan(android.text.style.ForegroundColorSpan(color(R.color.sub)), a, length, 0)
                }
            }
            val ic = ContextCompat.getDrawable(context, s.icon)!!.mutate().apply { setTint(ThemeUtil.primary(context)) }
            setCompoundDrawablesRelativeWithIntrinsicBounds(ic, null, null, null)
        }
        setupFold(head, body, s.title in opened, tint = color(R.color.sub)) { if (it) opened += s.title else opened -= s.title }
        outer.addView(head); outer.addView(body)
        col.addView(outer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        return body
    }

    private fun title(t: String) = TextView(this).apply { text = t; textSize = 15f; setTextColor(color(R.color.text)) }

    private fun desc(t: String) = TextView(this).apply {
        text = t; textSize = 13f; setTextColor(color(R.color.sub)); setPadding(0, dp(2), 0, 0)
    }

    private fun box() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, dp(4)) }

    private fun slider(s: Settings.Slider): View {
        val box = box()
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val value = TextView(this).apply {
            textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(ThemeUtil.primary(this@SettingsActivity)); gravity = Gravity.END
        }
        row.addView(title(s.title), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(value)
        box.addView(row)
        if (s.desc.isNotEmpty()) box.addView(desc(s.desc))

        val steps = ((s.max - s.min) / s.step).roundToInt()
        fun toValue(p: Int) = s.min + p * s.step
        val cur = Settings.f(this, s.key)
        value.text = s.fmt(cur)

        val seek = SeekBar(this).apply { max = steps; progress = ((cur - s.min) / s.step).roundToInt(); contentDescription = s.title }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) { value.text = s.fmt(toValue(p)) }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) { Settings.setF(this@SettingsActivity, s.key, toValue(sb.progress)) }
        })
        // 세밀 조정용 − / + (바로 저장)
        fun small(t: String, d: Int, label: String) = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = t; textSize = 18f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; setPadding(0, 0, 0, 0)
            contentDescription = "${s.title} $label"
            setOnClickListener {
                seek.progress = (seek.progress + d).coerceIn(0, steps)
                Settings.setF(this@SettingsActivity, s.key, toValue(seek.progress))
            }
        }
        box.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, 0)
            addView(small("−", -1, "줄이기"), dp(48), dp(48))
            addView(seek, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(small("+", 1, "늘리기"), dp(48), dp(48))
        })
        return box
    }

    private fun toggle(t: Settings.Toggle): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        box.addView(SwitchMaterial(this).apply {
            text = t.title; textSize = 15f; setTextColor(color(R.color.text)); minHeight = dp(48)
            isChecked = Settings.b(this@SettingsActivity, t.key)
            setOnCheckedChangeListener { _, v -> Settings.setB(this@SettingsActivity, t.key, v) }
        }, LinearLayout.LayoutParams(-1, -2))
        if (t.desc.isNotEmpty()) box.addView(desc(t.desc))
        return box
    }

    private fun choice(c: Settings.Choice): View {
        val box = box()
        box.addView(title(c.title))
        val group = RadioGroup(this)
        val cur = Settings.s(this, c.key)
        c.options.forEach { (v, label) ->
            group.addView(RadioButton(this).apply {
                id = View.generateViewId(); text = label; textSize = 15f; minHeight = dp(48); setPadding(dp(6), 0, 0, 0)
                setTextColor(color(R.color.text)); tag = v
                isChecked = v == cur
            }, RadioGroup.LayoutParams(-1, -2))
        }
        group.setOnCheckedChangeListener { g, id ->
            val v = g.findViewById<RadioButton>(id)?.tag as? String ?: return@setOnCheckedChangeListener
            if (v != Settings.s(this, c.key)) Settings.setS(this, c.key, v)
        }
        box.addView(group)
        return box
    }

    /** 밝게/어둡게처럼 짧은 선택지 */
    private fun segmented(c: Settings.Choice): View {
        val g = SegmentedGroup(this).apply { setBackgroundResource(R.drawable.seg_bg); setPadding(dp(4), dp(4), dp(4), dp(4)) }
        val ids = c.options.associate { (v, label) ->
            val b = MaterialButton(android.view.ContextThemeWrapper(this, R.style.SegBtnOverlay)).apply { id = View.generateViewId(); text = label }
            g.addView(b, LinearLayout.LayoutParams(0, -2, 1f)); b.id to v
        }
        g.check(ids.entries.first { it.value == Settings.s(this, c.key) }.key)
        g.onSelect = { Settings.setS(this, c.key, ids.getValue(it)); ThemeUtil.applyNightMode(this) }
        return box().apply { addView(g) }
    }

    /** 포인트 색: 색을 직접 보고 고름 */
    private fun swatches(c: Settings.Choice): View {
        val box = box()
        box.addView(title(c.title))
        val cur = Settings.s(this, c.key)
        val row = LinearLayout(this).apply { setPadding(0, dp(6), 0, 0) }
        c.options.forEach { (v, label) ->
            val on = v == cur
            val fill = color(resources.getIdentifier(v, "color", packageName))
            row.addView(FrameLayout(this).apply {
                contentDescription = "$label 색"; isSelected = on; isFocusable = true
                addView(View(context).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill) }
                }, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
                if (on) addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_check); setColorFilter(color(resources.getIdentifier("${v}_on", "color", packageName)))
                }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
                setOnClickListener { if (!on) { Settings.setS(this@SettingsActivity, c.key, v); recreate() } }
            }, LinearLayout.LayoutParams(0, dp(52), 1f))
        }
        box.addView(row)
        return box
    }
}
