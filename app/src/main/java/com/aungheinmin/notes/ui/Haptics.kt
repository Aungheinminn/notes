package com.aungheinmin.notes.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

enum class Buzz { Tick, Tap, Heavy }

/**
 * Plays through the vibrator rather than View haptics, which on many phones (Xiaomi's HyperOS especially) are so
 * faint, along with the segment tick below Android 14, that they're never felt. The phone's touch feedback switch is
 * still honored: with it off, nothing plays.
 */
class Haptics(private val context: Context, private val vibrator: Vibrator?) {
    fun play(buzz: Buzz) {
        if (Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) return
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            VibrationEffect.createPredefined(
                when (buzz) {
                    Buzz.Tick -> VibrationEffect.EFFECT_TICK
                    Buzz.Tap -> VibrationEffect.EFFECT_CLICK
                    Buzz.Heavy -> VibrationEffect.EFFECT_HEAVY_CLICK
                },
            )
        } else {
            val ms = when (buzz) {
                Buzz.Tick -> 10L
                Buzz.Tap -> 20L
                Buzz.Heavy -> 35L
            }
            VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)
        }
        v.vibrate(effect)
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val context = LocalContext.current
    return remember(context) { Haptics(context, context.vibrator()) }
}

private fun Context.vibrator(): Vibrator? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        getSystemService(Vibrator::class.java)
    }
