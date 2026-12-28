package com.moneymatters.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.theme.MoneyTheme

private val TrackWidth = 48.dp
private val TrackHeight = 28.dp
private val TrackPadding = 3.dp
private val ThumbSize = 22.dp
private val ThumbPressedWidth = 27.dp

/**
 * Bespoke Paper & Ink pill toggle (48×28dp track, 22dp thumb) with spring travel, subtle thumb
 * stretch on press, and tactile toggle haptics.
 */
@Composable
fun Toggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = MoneyTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptics = rememberMoneyHaptics()
    val reducedMotion = MoneyTheme.reducedMotion
    val dpSpec = if (reducedMotion) snap() else MoneyTheme.motion.snappyDp

    val targetThumbWidth = if (pressed && !reducedMotion) ThumbPressedWidth else ThumbSize
    val thumbWidth by animateDpAsState(targetThumbWidth, dpSpec, label = "toggleThumbWidth")
    val innerWidth = TrackWidth - TrackPadding * 2
    val targetOffset = if (checked) innerWidth - targetThumbWidth else 0.dp
    val thumbOffset by animateDpAsState(targetOffset, if (reducedMotion) snap() else MoneyTheme.motion.momentumDp, label = "toggleThumbOffset")

    val trackColor by animateColorAsState(
        targetValue = if (checked) c.anchor else c.surfaceHigh,
        animationSpec = MoneyTheme.motion.snappyColor,
        label = "toggleTrackColor",
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) c.anchor else c.outline,
        animationSpec = MoneyTheme.motion.snappyColor,
        label = "toggleBorderColor",
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) c.onAnchor else c.surfaceLowest,
        animationSpec = MoneyTheme.motion.snappyColor,
        label = "toggleThumbColor",
    )

    val pillShape = MoneyTheme.shapes.full
    Box(
        modifier = modifier
            .size(width = TrackWidth, height = TrackHeight)
            .clip(pillShape)
            .background(trackColor)
            .border(1.dp, borderColor, pillShape)
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
                onValueChange = { next ->
                    haptics.toggle()
                    onCheckedChange(next)
                },
            )
            .padding(TrackPadding),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = thumbOffset)
                .size(width = thumbWidth, height = ThumbSize)
                .softShadow(pillShape, strength = 0.5f)
                .clip(pillShape)
                .background(thumbColor),
        )
    }
}
