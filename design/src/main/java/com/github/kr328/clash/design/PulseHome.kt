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
    val status = label("", 18, ink, true).apply { PulseMotion.feedback(this) }
    val runtime = label("")
    val profile = action("").apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
    val node = action("").apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
    val route = label("")
    val exit = action("").apply { textSize = 13f; gravity = Gravity.START or Gravity.CENTER_VERTICAL }
    val ipTitle = action("")
    val modes = listOf("规则", "全局", "直连").map { action(it) }
    val graph = SpeedGraph(context, null)
    val total = label("本次连接累计  —")
    val test = action("全部测试")
    val path = label("")
    val sites = listOf("Claude", "ChatGPT", "Gemini", "GitHub", "Google", "YouTube", "Cloudflare", "哔哩哔哩")
    val results = List(sites.size) { label("—", 12, blue).apply { minHeight = dp(44); minWidth = dp(44); gravity = Gravity.END or Gravity.CENTER_VERTICAL } }
    val report = label("8 个网站 · 尚未测试")
    val core = label("")
    val audit = action("排查连接  ›")
    val metrics = List(3) { label("—", 18, ink, true).apply { gravity = Gravity.CENTER } }
    val quality = column()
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
    private var selectedMode = -1
    private var connected: Boolean? = null
    private var colorChange: ValueAnimator? = null
    private var currentColor = muted

    var showTests: () -> Unit = {}
        private set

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
                place(column().apply { place(status); place(runtime, gap = 2) }, 1f, 10)
                place(power, gap = 6)
            })
            place(View(context).apply { minimumHeight = dp(8) })
            divider()
            place(row().apply { place(iconTitle("配置", R.drawable.pulse_folder)); place(profile, 1f, 12) })
        }
        indicator.visibility = INVISIBLE
        val buttons = row().apply { modes.forEach { place(it, 1f) } }
        place(FrameLayout(context).apply {
            background = rounded(track, 12)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            addView(indicator, FrameLayout.LayoutParams(0, -1, Gravity.LEFT))
            addView(buttons, FrameLayout.LayoutParams(-1, -2))
            buttons.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionMode(false) }
        }, gap = 14)
        card().apply {
            place(row().apply { place(iconTitle("当前节点", R.drawable.pulse_globe)); place(node, 1f, 10) })
            place(route)
            place(View(context).apply { minimumHeight = dp(9) })
            divider()
            place(row().apply { place(title("出口 IP")); place(ipTitle, 1f, 10) })
            place(exit)
        }
        card().apply { place(graph); place(total) }
        card().apply {
            place(quality.apply {
                place(row().apply { place(title("网络质量"), 1f); place(label("›", 22)) })
                place(row().apply {
                    listOf("延迟", "抖动", "失败率").forEachIndexed { i, text ->
                        if (i > 0) addView(View(context).apply { setBackgroundColor(track) }, LayoutParams(1, dp(35)))
                        place(column().apply {
                            place(metrics[i])
                            place(label(text).apply { gravity = Gravity.CENTER }, gap = 3)
                        }, 1f)
                    }
                }, gap = 8)
                PulseMotion.feedback(this)
            })
        }
        card().apply {
            val arrow = label("›", 22)
            val expand = row().apply { place(title("网站测试"), 1f); place(arrow); minimumHeight = dp(44) }
            place(row().apply { place(expand, 1f); place(test, gap = 12) })
            val details = column().apply {
                visibility = GONE
                place(path)
                    repeat(4) { i ->
                    place(row().apply {
                        repeat(2) { j ->
                            val k = i * 2 + j
                            place(row().apply {
                                minimumHeight = dp(38)
                                place(label(sites[k], 12, ink), 1f)
                                results[k].maxWidth = dp(78)
                                place(results[k])
                            }, 1f, j * 12)
                        }
                    })
                    divider()
                }
                place(report, gap = 6)
            }
            place(details)
            fun toggle(open: Boolean) {
                if (open == (details.visibility == VISIBLE)) return
                details.visibility = if (open) VISIBLE else GONE
                arrow.animate().cancel()
                if (PulseMotion.motionEnabled()) {
                    arrow.animate().rotation(if (open) 90f else 0f).setDuration(200).start()
                    if (open) PulseMotion.reveal(details)
                } else arrow.rotation = if (open) 90f else 0f
            }
            expand.setOnClickListener { toggle(details.visibility != VISIBLE) }
            showTests = { toggle(true) }
        }
        card().apply {
            place(row().apply { place(title("Clash 信息"), 1f); place(audit) })
            place(core)
        }
        place(View(context).apply { minimumHeight = dp(20) })
    }


    fun setConnected(on: Boolean) {
        if (connected == on) return
        val animate = connected != null && isShown && isLaidOut && PulseMotion.motionEnabled()
        connected = on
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

    fun select(index: Int) {
        if (selectedMode == index) return
        val slide = selectedMode >= 0
        selectedMode = index
        modes.forEachIndexed { i, button ->
            button.isSelected = i == index
            button.setTextColor(if (i == index) Color.WHITE else ink)
        }
        positionMode(slide)
    }

    private fun positionMode(slide: Boolean) {
        indicator.animate().cancel()
        val button = modes.getOrNull(selectedMode)
        indicator.visibility = if (button == null) INVISIBLE else VISIBLE
        if (button == null || button.width == 0) return
        if (kotlin.math.abs(indicator.layoutParams.width - button.width) > 1)
            indicator.layoutParams = indicator.layoutParams.apply { width = button.width }
        val target = button.left.toFloat()
        if (slide && isShown && PulseMotion.motionEnabled()) {
            indicator.animate().translationX(target).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        } else indicator.translationX = target
    }

    fun updateText(view: TextView, value: String, duration: Long = 150L) {
        if (view.text == value) return
        view.animate().cancel()
        view.text = value
        view.alpha = 1f
        if (view.isShown && view.isLaidOut && PulseMotion.motionEnabled()) {
            view.alpha = .45f
            view.animate().alpha(1f).setDuration(duration).start()
        }
    }
}
