package com.frmatta.library

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat

/** Small helpers so that every screen has the same look (brown theme, Naskh font). */
object Ui {
    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    fun color(c: Context, id: Int): Int = ContextCompat.getColor(c, id)

    fun font(c: Context, bold: Boolean = false): Typeface = try {
        ResourcesCompat.getFont(c, if (bold) R.font.naskh_bold else R.font.naskh_regular)
    } catch (e: Exception) { null } ?: if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT

    fun text(c: Context, s: CharSequence, sp: Float = 16f, bold: Boolean = false, colorId: Int = R.color.ink): TextView =
        TextView(c).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            typeface = font(c, bold)
            setTextColor(color(c, colorId))
            textDirection = View.TEXT_DIRECTION_RTL
        }

    /** Rounded card background with a touch effect. */
    fun cardBg(c: Context, fill: Int = R.color.card, radius: Int = 12): Drawable {
        val shape = GradientDrawable().apply {
            setColor(color(c, fill))
            cornerRadius = dp(c, radius).toFloat()
            setStroke(maxOf(1, dp(c, 1)), color(c, R.color.line))
        }
        return RippleDrawable(ColorStateList.valueOf(Color.argb(50, 143, 98, 18)), shape, null)
    }

    fun button(c: Context, s: String, primary: Boolean = false, onClick: () -> Unit): TextView =
        text(c, s, 15f, primary, if (primary) R.color.on_bar else R.color.ink).apply {
            background = cardBg(c, if (primary) R.color.bar else R.color.card, 8)
            gravity = Gravity.CENTER
            setPadding(dp(c, 14), dp(c, 6), dp(c, 14), dp(c, 6))
            minHeight = dp(c, 44)
            setOnClickListener { onClick() }
        }

    fun iconButton(c: Context, icon: Int, label: String, onClick: () -> Unit): ImageView =
        ImageView(c).apply {
            setImageResource(icon)
            contentDescription = label
            scaleType = ImageView.ScaleType.CENTER
            val tv = TypedValue()
            c.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
            setBackgroundResource(tv.resourceId)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(c, 48), dp(c, 48))
        }

    class Header(val view: LinearLayout, val title: TextView, val subtitle: TextView)

    /** Brown title bar. Extra buttons can be added to [Header.view]. */
    fun header(c: Context, title: String, subtitle: String?, onBack: (() -> Unit)?): Header {
        val bar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(color(c, R.color.bar))
            setPadding(dp(c, 6), dp(c, 4), dp(c, 6), dp(c, 4))
        }
        if (onBack != null) bar.addView(iconButton(c, R.drawable.ic_back, "رجوع", onBack))
        else bar.addView(ImageView(c).apply {
            setImageResource(R.drawable.logo)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(dp(c, 42), dp(c, 42)).apply {
                setMargins(dp(c, 8), dp(c, 5), dp(c, 8), dp(c, 5))
            }
        })
        val t = text(c, title, 20f, true, R.color.on_bar).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val s = text(c, subtitle ?: "", 14f, false, R.color.on_bar).apply {
            maxLines = 1
            visibility = if (subtitle == null) View.GONE else View.VISIBLE
        }
        for (v in arrayOf(t, s)) v.includeFontPadding = false
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4))
            addView(t)
            addView(s)
        }
        bar.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        return Header(bar, t, s)
    }
}
