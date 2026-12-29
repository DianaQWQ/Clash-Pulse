package com.github.kr328.clash.design

import android.animation.AnimatorInflater
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import com.github.kr328.clash.design.util.resolveThemedColor

object PulseGlass {
    private val day = intArrayOf(0xfff7e2db.toInt(), 0xfff2dae5.toInt(), 0xffe0daf2.toInt(), 0xfff6e5ec.toInt(), 0xffdfe1f3.toInt())
    private val night = intArrayOf(0xff392c38.toInt(), 0xff352634.toInt(), 0xff28243e.toInt(), 0xff322637.toInt(), 0xff242b41.toInt())
    private val stops = floatArrayOf(0f,.157f,.16f,.286f,.289f,.396f,.399f,.523f,.527f,.641f,.645f,.77f,.774f,1f)

    internal fun ribbons(w: Int, h: Int, dark: Boolean = false): Shader {
        val colors = if (dark) night else day
        val (peach, rose, violet, blush, lilac) = colors
        val dx = .574f
        val dy = .819f
        val span = (w*dx+h*dy)/2
        return LinearGradient(w/2-dx*span,h/2-dy*span,w/2+dx*span,h/2+dy*span,
            intArrayOf(peach,peach,rose,rose,violet,violet,blush,blush,lilac,lilac,rose,blush,violet,blush),
            stops,Shader.TileMode.CLAMP)
    }

    internal fun glow(width: Int, dark: Boolean = false): Shader =
        RadialGradient(0f,0f,width*.94f,if(dark) 0xff483241.toInt() else 0xfffaecdc.toInt(),
            if(dark) 0x00483241 else 0x00faecdc,Shader.TileMode.CLAMP)

    private class Backdrop(val root: ViewGroup, val dark: Boolean) : Drawable() {
        private val dp = root.resources.displayMetrics.density
        private val frame = RectF()
        private val location = IntArray(2)
        private val origin = IntArray(2)
        private val visible = Rect()
        private val panes = ArrayList<View>()

        // Keep the list in sync with recycled rows. Scrolling only moves shader
        // coordinates, never snapshots children or allocates per-row bitmaps.
        fun collect(group: ViewGroup = root) {
            if (group === root) panes.clear()
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child.visibility != View.VISIBLE) continue
                val layer = child.background as? android.graphics.drawable.LayerDrawable
                if (layer?.findDrawableByLayerId(R.id.pulse_optical_layer) != null) {
                    panes.add(child)
                } else if (child is ViewGroup) collect(child)
            }
            if (group === root) invalidateSelf()
        }

        private fun lens(canvas: Canvas, view: View) {
            if (!view.isShown || !view.getGlobalVisibleRect(visible)) return
            view.getLocationInWindow(location)
            val x = (location[0] - origin[0]).toFloat()
            val y = (location[1] - origin[1]).toFloat()
            frame.set(x, y, x + view.width, y + view.height - 2*dp)
            if (frame.bottom <= 0 || frame.top >= bounds.bottom) return
            canvas.save()
            canvas.clipRect(visible.left-origin[0],visible.top-origin[1],visible.right-origin[0],visible.bottom-origin[1])
            // Layer concentric highlights with a larger displacement at the bevel.
            for (i in 0..3) {
                val offset = (if(i==0) 15f else if(i==1) 9f else if(i==2) 5f else 3f)*dp
                val radius = (19f-2f*i)*dp
                canvas.save()
                canvas.translate(-offset,-offset)
                frame.offset(offset,offset)
                canvas.drawRoundRect(frame,radius,radius,base)
                canvas.drawRoundRect(frame,radius,radius,light)
                frame.offset(-offset,-offset)
                canvas.restore()
                frame.inset(2*dp,2*dp)
            }
            canvas.restore()
        }
        val base = Paint()
        val light = Paint()
        override fun onBoundsChange(bounds: Rect) {
            if (bounds.isEmpty) return
            base.shader = ribbons(bounds.width(), bounds.height(), dark)
            light.shader = glow(bounds.width(), dark)
        }
        override fun draw(canvas: Canvas) {
            canvas.drawRect(bounds, base)
            canvas.drawRect(bounds, light)
            if (panes.isNotEmpty()) {
                root.getLocationInWindow(origin)
                for (i in panes.indices) lens(canvas, panes[i])
            }
        }
        override fun setAlpha(alpha: Int) { base.alpha=alpha; light.alpha=alpha; invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) { base.colorFilter=filter; light.colorFilter=filter; invalidateSelf() }
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    fun install(root: View) {
        val surface = root.context.resolveThemedColor(com.google.android.material.R.attr.colorSurface)
        if (root is ViewGroup) {
            val backdrop = Backdrop(root, Color.red(surface)<128)
            root.background = backdrop
            root.viewTreeObserver.addOnGlobalLayoutListener { backdrop.collect() }
            root.viewTreeObserver.addOnScrollChangedListener { backdrop.invalidateSelf() }
        }
        reveal(root)
    }

    fun reveal(view: View) {
        if (!motionEnabled()) return
        view.translationY = 7f*view.resources.displayMetrics.density
        view.alpha = .82f
        view.animate().alpha(1f).translationY(0f).setDuration(185).setInterpolator(DecelerateInterpolator()).start()
    }

    fun motionEnabled() = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()

    fun press(view: View, compact: Boolean = false) {
        if (!motionEnabled()) {
            view.stateListAnimator = null
            return
        }
        view.stateListAnimator = AnimatorInflater.loadStateListAnimator(view.context,
            if (compact) R.animator.pulse_tap else R.animator.pulse_press)
    }

    fun feedback(view: View, compact: Boolean = false) {
        press(view, compact)
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = (if (compact) 48f else 14f)*view.resources.displayMetrics.density
        }
        view.background = RippleDrawable(ColorStateList.valueOf(0x28657ad6), null, mask)
    }
}
