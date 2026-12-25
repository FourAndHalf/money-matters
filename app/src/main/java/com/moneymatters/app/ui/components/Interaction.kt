package com.moneymatters.app.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme

/**
 * Tactile pointer-down scale feedback driven by [interactionSource].
 * Gives way at once ([MoneyMotion.Snappy]), springs back past rest on release ([MoneyMotion.Bouncy]), and becomes a no-op when reduced motion is enabled.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.96f,
    enabled: Boolean = true,
): Modifier {
    if (MoneyTheme.reducedMotion) return this
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) pressedScale else 1f,
        animationSpec = if (pressed) MoneyMotion.Snappy else MoneyMotion.Bouncy,
        label = "pressScale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Tactile haptic feedback helpers aligned with Paper & Ink interactions.
 * All calls are guarded so headless / Robolectric tests never throw.
 */
@Stable
class MoneyHaptics internal constructor(
    private val view: View?,
    private val hapticFeedback: HapticFeedback?,
) {
    /** Light selection tick: tabs, segments, menu items, collapsible headers, keypad keys. */
    fun tick() {
        perform(HapticFeedbackConstants.CLOCK_TICK, HapticFeedbackType.TextHandleMove)
    }

    /** Crisp state flip: switches and toggles. */
    fun toggle() {
        perform(HapticFeedbackConstants.CONTEXT_CLICK, HapticFeedbackType.TextHandleMove)
    }

    /** Positive commit: saving a transaction, confirming a dialog. */
    fun confirm() {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        perform(constant, HapticFeedbackType.LongPress)
    }

    /** Attention / error / destructive warning. */
    fun warning() {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        perform(constant, HapticFeedbackType.LongPress)
    }

    private fun perform(viewConstant: Int, fallback: HapticFeedbackType) {
        val handled = runCatching {
            view?.performHapticFeedback(viewConstant) == true
        }.getOrDefault(false)
        if (!handled) {
            runCatching { hapticFeedback?.performHapticFeedback(fallback) }
        }
    }
}

/** Remembers a [MoneyHaptics] bound to the current [LocalView] and [LocalHapticFeedback]. */
@Composable
fun rememberMoneyHaptics(): MoneyHaptics {
    val view = LocalView.current
    val hapticFeedback = LocalHapticFeedback.current
    return remember(view, hapticFeedback) { MoneyHaptics(view, hapticFeedback) }
}
