package lolz.planetofangels.fossick

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.R as M
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.shape.ShapeAppearanceModel

// Small building blocks in the Material 3 style. The context decides the colours.
class Ui(val c: Context) {
    val primary = color(androidx.appcompat.R.attr.colorPrimary)
    val onPrimary = color(M.attr.colorOnPrimary)
    val ink = color(M.attr.colorOnSurface)
    val soft = color(M.attr.colorOnSurfaceVariant)
    val low = color(M.attr.colorSurfaceContainerLow)
    val high = color(M.attr.colorSurfaceContainerHigh)
    val highest = color(M.attr.colorSurfaceContainerHighest)

    fun color(attr: Int) = MaterialColors.getColor(c, attr, 0xFF888888.toInt())
    fun px(dp: Int) = (dp * c.resources.displayMetrics.density).toInt()

    fun column(vararg views: View) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
    }

    fun text(value: CharSequence, style: Int = M.attr.textAppearanceBodyLarge, color: Int = ink) = TextView(c).apply {
        setTextAppearance(styleOf(style))
        setTextColor(color)
        text = value
    }

    private fun styleOf(attr: Int) = c.obtainStyledAttributes(intArrayOf(attr)).run { getResourceId(0, 0).also { recycle() } }

    fun title(value: String) = text(value, M.attr.textAppearanceHeadlineLargeEmphasized).apply { setPadding(px(8), px(24), px(8), px(20)) }
    fun header(value: String) = text(value, M.attr.textAppearanceTitleSmallEmphasized, primary).apply { setPadding(px(8), px(24), px(8), px(8)) }

    fun icon(id: Int, tint: Int = soft) = ImageView(c).apply { setImageResource(id); imageTintList = ColorStateList.valueOf(tint) }

    fun card(content: View, fill: Int = high, top: Boolean = true, bottom: Boolean = true) = MaterialCardView(c, null, M.attr.materialCardViewFilledStyle).apply {
        setCardBackgroundColor(fill)
        val big = px(24).toFloat()
        val small = px(4).toFloat()
        shapeAppearanceModel = ShapeAppearanceModel.builder()
            .setTopLeftCornerSize(if (top) big else small).setTopRightCornerSize(if (top) big else small)
            .setBottomLeftCornerSize(if (bottom) big else small).setBottomRightCornerSize(if (bottom) big else small).build()
        addView(content)
    }

    class Row(val view: LinearLayout, val title: TextView, val detail: TextView, val end: LinearLayout, val action: (() -> Unit)?) {
        fun detail(value: String?) { detail.text = value.orEmpty(); detail.visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE }
    }

    fun row(icon: Int?, title: String, detail: String? = null, end: View? = null, action: (() -> Unit)? = null): Row {
        val name = text(title, M.attr.textAppearanceBodyLargeEmphasized)
        val more = text("", M.attr.textAppearanceBodyMedium, soft)
        val tail = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; end?.let(::addView) }
        val view = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(64)
            setPadding(px(20), px(12), px(16), px(12))
            if (icon != null) addView(icon(icon), LinearLayout.LayoutParams(px(24), px(24)).apply { marginEnd = px(20) })
            addView(column(name, more), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(tail)
        }
        return Row(view, name, more, tail, action).apply { detail(detail) }
    }

    fun switchRow(icon: Int?, title: String, detail: String?, on: Boolean, set: (Boolean) -> Unit): Row {
        val switch = MaterialSwitch(c).apply { isChecked = on; setOnCheckedChangeListener { _, v -> set(v) } }
        return row(icon, title, detail, switch) { switch.toggle() }
    }

    // rows that belong together, with the outer corners rounder than the inner ones
    fun group(rows: List<Row>) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        rows.forEachIndexed { i, r ->
            val card = card(r.view, high, i == 0, i == rows.lastIndex)
            r.action?.let { a -> card.setOnClickListener { a() } }
            addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (i > 0) topMargin = px(2) })
        }
    }

    fun button(label: String, icon: Int? = null, filled: Boolean = false, action: (View) -> Unit) =
        MaterialButton(c, null, if (filled) M.attr.materialButtonStyle else M.attr.materialButtonTonalStyle).apply {
            text = label
            isAllCaps = false
            if (icon != null) { setIconResource(icon); iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START }
            setOnClickListener(action)
        }

    fun sure(text: String, yes: String, go: () -> Unit) {
        MaterialAlertDialogBuilder(c).setTitle("are you sure?").setMessage(text)
            .setNegativeButton("Cancel", null).setPositiveButton(yes) { _, _ -> go() }.show()
    }

    fun iconButton(icon: Int, label: String, tonal: Boolean = false, action: (View) -> Unit) =
        MaterialButton(c, null, if (tonal) M.attr.materialIconButtonFilledTonalStyle else M.attr.materialIconButtonStyle).apply {
            setIconResource(icon)
            contentDescription = label
            setOnClickListener(action)
        }
}
