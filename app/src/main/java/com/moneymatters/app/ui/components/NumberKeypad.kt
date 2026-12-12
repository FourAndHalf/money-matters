package com.moneymatters.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.MoneyTheme

private val KeySize = 72.dp

/**
 * A 3×4 digit keypad for passcode entry: 1–9, then [onBiometric] (when given), 0 and backspace.
 * Keys are 72dp white circles, matching [CircleIconButton]'s look at a thumb-friendly size.
 */
@Composable
fun NumberKeypad(
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onBiometric: (() -> Unit)? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.md)) {
        listOf("123", "456", "789").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.lg)) {
                row.forEach { digit -> DigitKey(digit, enabled) { onDigit(digit) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.lg)) {
            if (onBiometric != null) {
                CircleIconButton(MoneyIcons.Fingerprint, "Use biometrics", onBiometric, size = KeySize, iconSize = 26.dp)
            } else {
                Spacer(Modifier.size(KeySize))
            }
            DigitKey('0', enabled) { onDigit('0') }
            BackspaceKey(enabled) { onBackspace() }
        }
    }
}

@Composable
private fun DigitKey(digit: Char, enabled: Boolean, onClick: () -> Unit) {
    val c = MoneyTheme.colors
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    val haptics = rememberMoneyHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val bg by animateColorAsState(
        targetValue = if (enabled && pressed) c.surfaceHigh else c.surfaceLowest,
        animationSpec = if (reducedMotion) snap() else motion.snappyColor,
        label = "digitKeyBg",
    )
    val shape = MoneyTheme.shapes.full
    Box(
        Modifier
            .size(KeySize)
            .pressScale(interactionSource, pressedScale = 0.92f, enabled = enabled)
            .softShadow(shape, strength = 0.6f)
            .clip(shape)
            .background(bg)
            .border(1.dp, c.outline, shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = {
                    haptics.tick()
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            digit.toString(),
            style = MoneyTheme.type.metricCard.copy(fontSize = MoneyTheme.type.metricCard.fontSize * 1.2f),
            color = if (enabled) c.ink else c.muted,
        )
    }
}

@Composable
private fun BackspaceKey(enabled: Boolean, onClick: () -> Unit) {
    val c = MoneyTheme.colors
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    val haptics = rememberMoneyHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val bg by animateColorAsState(
        targetValue = if (enabled && pressed) c.surfaceHigh else c.surfaceLowest,
        animationSpec = if (reducedMotion) snap() else motion.snappyColor,
        label = "backspaceKeyBg",
    )
    val shape = MoneyTheme.shapes.full
    Box(
        Modifier
            .size(KeySize)
            .pressScale(interactionSource, pressedScale = 0.92f, enabled = enabled)
            .softShadow(shape, strength = 0.6f)
            .clip(shape)
            .background(bg)
            .border(1.dp, c.outline, shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = {
                    haptics.tick()
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            MoneyIcons.Backspace,
            contentDescription = "Delete",
            tint = if (enabled) c.ink else c.muted,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** One dot per passcode digit: filled as digits are typed; all in [isError]'s negative color after a miss. */
@Composable
fun PasscodeDots(length: Int, filled: Int, modifier: Modifier = Modifier, isError: Boolean = false) {
    val c = MoneyTheme.colors
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    val haptics = rememberMoneyHaptics()
    val density = LocalDensity.current
    val shakeX = remember { Animatable(0f) }

    LaunchedEffect(isError) {
        if (isError) {
            haptics.warning()
            if (!reducedMotion) {
                val amplitude = with(density) { 10.dp.toPx() }
                shakeX.snapTo(amplitude)
                shakeX.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 900f))
            }
        } else {
            shakeX.snapTo(0f)
        }
    }

    Row(
        modifier = modifier.graphicsLayer { translationX = shakeX.value },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        repeat(length) { i ->
            val isFilled = i < filled
            val targetColor = when {
                isError -> c.negative
                isFilled -> c.anchor
                else -> c.dotEmpty
            }
            val color by animateColorAsState(
                targetValue = targetColor,
                animationSpec = if (reducedMotion) snap() else motion.snappyColor,
                label = "passcodeDotColor$i",
            )
            val scale by animateFloatAsState(
                targetValue = if (!reducedMotion && (isFilled || isError)) 1.15f else 1f,
                animationSpec = if (reducedMotion) snap() else motion.snappy,
                label = "passcodeDotScale$i",
            )
            Box(
                Modifier
                    .size(12.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(MoneyTheme.shapes.full)
                    .background(color),
            )
        }
    }
}
