package com.github.kr328.clash.design

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.widget.*
import com.github.kr328.clash.design.util.resolveThemedColor
import kotlin.math.roundToInt

class PulseHome(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()
    private val surface = context.resolveThemedColor(R.attr.pulseBar)
    private val dark = Color.red(surface) < 128
    private val ink = if (dark) Color.WHITE else 0xff161618.toInt()
    private val muted = if (dark) 0xffb3b3bd.toInt() else 0xff63636a.toInt()
    private val blue = if (dark) 0xff63afff.toInt() else 0xff0066cf.toInt()
    private val track = if (dark) 0xff39393d.toInt() else 0xffe9e9ee.toInt()
    private val green = 0xff30c759.toInt()
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    private fun LinearLayout.place(child: View, weight: Float = 0f, gap: Int = 0) {
        val w = if (weight > 0) 0 else if (orientation == VERTICAL) -1 else -2
        addView(child, LayoutParams(w, -2, weight).apply {
            if (this@place.orientation == VERTICAL) topMargin = dp(gap) else marginStart = dp(gap)
        })
    }
    private fun row() = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }
    private fun card() = column().also {
        it.background = rounded(surface, 15)
        it.setPadding(dp(16), dp(10), dp(16), dp(10))
        place(it, gap = 14)
    }
    private fun LinearLayout.divider() {
        place(View(context).apply { setBackgroundColor(if (dark) 0xff38383a.toInt() else 0xffdedee3.toInt()); minimumHeight = 1 })
    }
    private fun label(value: String, size: Int = 13, color: Int = muted, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
        }
    private fun title(value: String) = label(value, 16, ink, true)
    private fun iconTitle(value: String, icon: Int) = title(value).apply {
        val drawable = context.getDrawable(icon)?.mutate()
        drawable?.setTint(blue)
        setCompoundDrawablesRelativeWithIntrinsicBounds(drawable, null, null, null)
        compoundDrawablePadding = dp(9)
    }
    private fun action(value: String) = label(value, 15, blue).apply {
        minHeight = dp(44)
        minWidth = dp(44)
        gravity = Gravity.CENTER
        PulseMotion.feedback(this)
    }
    val menu = action("•••").apply {
        contentDescription = context.getString(R.string.home_more)
        val ring = rounded(Color.TRANSPARENT, 16).apply { setStroke(dp(2), blue) }
        background = android.graphics.drawable.InsetDrawable(ring, dp(7))
    }
    val status = label("", 18, ink, true).apply { minHeight = dp(32); PulseMotion.feedback(this) }
    val mode = label("")
    private fun valueLabel() = action("").apply {
        setTextColor(muted)
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
    }
    val profile = valueLabel()
    val group = valueLabel()
    val node = valueLabel()
    val exit = action("检测出口")
    val result = action("").apply { textSize = 13f; visibility = GONE }
    val routes = column()
    val tabs = FrameLayout(context)
    val segments = listOf("实时网速", "网络质量").map { action(it) }
    val graph = SpeedGraph(context, null)
    val chart = FrameLayout(context)
    val downloaded = label("累计下载 —")
    val uploaded = label("累计上传 —").apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
    val doctor = row()
    val audit = row()
    private fun LinearLayout.navigation(text: String, icon: Int) {
        minimumHeight = dp(48)
        place(iconTitle(text, icon), 1f)
        place(label("›", 22))
        PulseMotion.feedback(this)
    }
    private val dot = rounded(muted, 6)
    private val rail = rounded(muted, 16)
    private val thumb = View(context).apply { background = rounded(Color.WHITE, 14) }
    val power = FrameLayout(context).apply {
        addView(View(context).apply { background = rail }, FrameLayout.LayoutParams(dp(52), dp(32), Gravity.CENTER))
        addView(thumb, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        minimumWidth = dp(56)
        minimumHeight = dp(48)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        PulseMotion.press(this)
    }
    private val indicator = View(context).apply { background = rounded(0xff006ee6.toInt(), 10) }
    private var selectedTab = -1
    private var connected: Boolean? = null
    private var colorChange: ValueAnimator? = null
    private var currentColor = muted

    init {
        orientation = VERTICAL
        setPadding(dp(14), 0, dp(14), 0)
        place(row().apply {
            place(label("Clash Pulse", 29, ink, true), 1f)
            place(menu)
        }, gap = 10)
        card().apply {
            place(row().apply {
                addView(View(context).apply { background = dot }, LayoutParams(dp(11), dp(11)))
                place(column().apply { place(status); place(mode, gap = 2) }, 1f, 10)
                place(power, gap = 6)
            })
            place(View(context).apply { minimumHeight = dp(8) })
            divider()
            place(row().apply { place(iconTitle("配置", R.drawable.pulse_folder)); place(profile, 1f, 12) })
        }
        routes.apply {
            background = rounded(surface, 15)
            setPadding(dp(16), dp(5), dp(16), dp(5))
            place(row().apply { place(iconTitle("策略组", R.drawable.pulse_layers)); place(group, 1f, 10) })
            divider()
            place(row().apply { place(iconTitle("当前节点", R.drawable.pulse_globe)); place(node, 1f, 10) })
            divider()
            place(row().apply { place(title("出口 IP"), 1f); place(exit) })
            place(result)
            visibility = GONE
        }
        place(routes, gap = 14)
        indicator.visibility = INVISIBLE
        val buttons = row().apply { segments.forEach { place(it, 1f) } }
        tabs.apply {
            background = rounded(track, 12)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            addView(indicator, FrameLayout.LayoutParams(0, -1, Gravity.LEFT))
            addView(buttons, FrameLayout.LayoutParams(-1, -2))
            buttons.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionTab(false) }
        }
        card().apply {
            place(tabs)
            chart.addView(graph, FrameLayout.LayoutParams(-1, -2))
            place(chart, gap = 6)
            divider()
            place(row().apply { place(downloaded, 1f); place(uploaded, 1f) }, gap = 8)
        }
        card().apply {
            setPadding(dp(16), dp(3), dp(16), dp(3))
            doctor.navigation("网络诊断", R.drawable.pulse_wave)
            audit.navigation("应用连接检查", R.drawable.pulse_grid)
            place(doctor)
            divider()
            place(audit)
        }
        place(View(context).apply { minimumHeight = dp(20) })
    }

    fun setConnected(on: Boolean) {
        if (connected == on) return
        val animate = connected != null && isShown && isLaidOut && PulseMotion.motionEnabled()
        connected = on
        status.text = if (on) "已连接" else "未连接"
        if (!on) {
            downloaded.text = "累计下载 —"
            uploaded.text = "累计上传 —"
        }
        power.contentDescription = if (on) "已连接，点按断开" else "未连接，点按连接"
        val x = dp(10).toFloat() * if (on) 1f else -1f
        val target = if (on) green else muted
        fun tint(color: Int) {
            currentColor = color
            rail.setColor(color)
            dot.setColor(color)
        }
        thumb.animate().cancel()
        colorChange?.cancel()
        if (animate) {
            thumb.animate().translationX(x).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
            colorChange = ValueAnimator.ofArgb(currentColor, target).apply {
                duration = 240
                addUpdateListener { tint(it.animatedValue as Int) }
                start()
            }
            if (on) power.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        } else {
            thumb.translationX = x
            tint(target)
        }
    }

    fun selectTab(index: Int) {
        if (selectedTab == index) return
        val slide = selectedTab >= 0
        selectedTab = index
        segments.forEachIndexed { i, button ->
            button.isSelected = i == index
            button.setTextColor(if (i == index) Color.WHITE else ink)
        }
        positionTab(slide)
    }

    private fun positionTab(slide: Boolean) {
        indicator.animate().cancel()
        val button = segments.getOrNull(selectedTab)
        indicator.visibility = if (button == null) INVISIBLE else VISIBLE
        if (button == null || button.width == 0) return
        if (kotlin.math.abs(indicator.layoutParams.width - button.width) > 1)
            indicator.layoutParams = indicator.layoutParams.apply { width = button.width }
        val target = button.left.toFloat()
        if (slide && isShown && PulseMotion.motionEnabled()) {
            indicator.animate().translationX(target).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        } else indicator.translationX = target
    }

}
