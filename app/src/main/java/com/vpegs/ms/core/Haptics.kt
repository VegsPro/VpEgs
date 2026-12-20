package com.vpegs.ms.core

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import com.vpegs.ms.data.Prefs

object Haptics {
    enum class Kind { LIGHT, MEDIUM, SUCCESS, WARNING, ERROR, TOGGLE }

    fun perform(view: View?, kind: Kind = Kind.LIGHT) {
        if (view == null) return
        val ctx = view.context
        if (!Prefs.loadHapticsEnabled(ctx)) return
        try {
            when (kind) {
                Kind.LIGHT -> view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                Kind.MEDIUM, Kind.TOGGLE -> view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                Kind.SUCCESS -> {
                    if (Build.VERSION.SDK_INT >= 30)
                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    else view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                Kind.WARNING, Kind.ERROR -> {
                    if (Build.VERSION.SDK_INT >= 30)
                        view.performHapticFeedback(HapticFeedbackConstants.REJECT)
                    else view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
            }
        } catch (_: Exception) {
            vibrateFallback(ctx, kind)
        }
    }

    fun perform(ctx: Context, kind: Kind = Kind.LIGHT) {
        if (!Prefs.loadHapticsEnabled(ctx)) return
        vibrateFallback(ctx, kind)
    }

    private fun vibrateFallback(ctx: Context, kind: Kind) {
        try {
            val vib: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
                val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (!vib.hasVibrator()) return
            val ms = when (kind) {
                Kind.LIGHT -> 12L
                Kind.MEDIUM, Kind.TOGGLE -> 20L
                Kind.SUCCESS -> 25L
                Kind.WARNING -> 35L
                Kind.ERROR -> 45L
            }
            if (Build.VERSION.SDK_INT >= 26) {
                vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(ms)
            }
        } catch (_: Exception) {}
    }
}
