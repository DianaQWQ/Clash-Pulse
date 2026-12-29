package com.github.kr328.clash.design

import android.animation.AnimatorInflater
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View
import android.view.animation.DecelerateInterpolator

object PulseMotion {
    fun enter(view: View) {
        if (!motionEnabled()) return
        view.translationX = 16f * view.resources.displayMetrics.density
        view.animate().translationX(0f).setDuration(220)
            .setInterpolator(DecelerateInterpolator()).start()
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
        view.background = RippleDrawable(ColorStateList.valueOf(0x200078ff), null, mask)
    }
}
