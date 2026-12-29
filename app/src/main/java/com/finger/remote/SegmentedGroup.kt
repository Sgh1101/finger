package com.finger.remote

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.button.MaterialButton

/** 나란히 놓인 칸 중 하나만 고르는 컨트롤. 선택 상태의 복원은 화면(Activity)이 맡는다. */
class SegmentedGroup @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    var onSelect: ((Int) -> Unit)? = null
    var checkedId = View.NO_ID
        private set

    init { orientation = HORIZONTAL }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        val b = child as? MaterialButton ?: return
        if (b.id == View.NO_ID) b.id = View.generateViewId()
        b.isCheckable = true
        b.isSaveEnabled = false
        b.setOnClickListener { select(b.id) }
    }

    /** 표시만 바꿈 */
    fun check(id: Int) {
        checkedId = id
        for (i in 0 until childCount) (getChildAt(i) as? MaterialButton)?.isChecked = getChildAt(i).id == id
    }

    /** 바꾸고 알림 */
    fun select(id: Int) {
        val changed = id != checkedId
        check(id)
        if (changed) onSelect?.invoke(id)
    }
}

/** 제목 줄을 누르면 바로 아래 내용이 펼쳐지는 줄 */
fun setupFold(row: android.widget.TextView, body: View, open: Boolean = false, tint: Int? = null, onChange: (Boolean) -> Unit = {}) {
    fun show(o: Boolean) {
        body.visibility = if (o) View.VISIBLE else View.GONE
        val d = androidx.core.content.ContextCompat.getDrawable(row.context, R.drawable.ic_expand)!!.mutate()
        if (tint != null) d.setTint(tint)
        val icon = if (o) object : android.graphics.drawable.InsetDrawable(d, 0) {
            override fun draw(c: android.graphics.Canvas) {
                c.save(); c.rotate(180f, bounds.exactCenterX(), bounds.exactCenterY()); super.draw(c); c.restore()
            }
        } else d
        val start = row.compoundDrawablesRelative[0]
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(start, null, icon, null)
        androidx.core.view.ViewCompat.setStateDescription(row, if (o) "펼쳐짐" else "접힘")
    }
    show(open)
    row.setOnClickListener {
        val o = body.visibility != View.VISIBLE
        (row.parent as? ViewGroup)?.let {
            android.transition.TransitionManager.beginDelayedTransition(it, android.transition.AutoTransition().setDuration(160))
        }
        show(o); onChange(o)
    }
}
