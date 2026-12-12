package com.moneymatters.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.MoneyTheme

enum class PillStyle { Secondary, Primary, OnDark, Destructive }

/**
 * Compact pill button used for module actions ("View all", "Close", "October ▾").
 * [PillStyle.Primary] is the charcoal anchor; use it at most once per module.
 */
@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PillStyle = PillStyle.Secondary,
    height: Dp = 30.dp,
    trailingIcon: ImageVector? = null,
) {
    val c = MoneyTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptics = rememberMoneyHaptics()
    val (targetBg, fg, targetStroke) = when (style) {
        PillStyle.Secondary -> Triple(if (pressed) c.surface else c.surfaceLowest, c.ink, c.outline)
        PillStyle.Primary -> {
            val fill = if (pressed) c.anchorPressed else c.anchor
            Triple(fill, c.onAnchor, fill)
        }
        PillStyle.OnDark -> Triple(
            if (pressed) c.onAnchor.copy(alpha = 0.12f) else Color.Transparent,
            c.onAnchor,
            c.onAnchor.copy(alpha = 0.3f),
        )
        // Irreversible actions (DESIGN.md → Buttons): white pill, red border and text, never one tap alone.
        PillStyle.Destructive -> Triple(if (pressed) c.negativeContainer else c.surfaceLowest, c.negative, c.negative)
    }
    val bg by animateColorAsState(targetBg, MoneyTheme.motion.snappyColor, label = "pillBg")
    val stroke by animateColorAsState(targetStroke, MoneyTheme.motion.snappyColor, label = "pillStroke")
    val shape = MoneyTheme.shapes.full
    Row(
        modifier = modifier
            .pressScale(interactionSource, pressedScale = 0.97f)
            .height(height)
            .clip(shape)
            .background(bg)
            .border(1.dp, stroke, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = {
                    haptics.tick()
                    onClick()
                },
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        // Centered, not just spaced: a compact pill is unaffected, but a fillMaxWidth() action
        // button (Edit / Reverse / Post prior-period adjustment) would otherwise hug the left edge.
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Text(text, style = MoneyTheme.type.labelRegular, color = fg, maxLines = 1)
        if (trailingIcon != null) Icon(trailingIcon, null, tint = fg, modifier = Modifier.size(10.dp))
    }
}

/** 44dp white circle with an outline icon; optional unread dot (notifications). */
@Composable
fun CircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    showDot: Boolean = false,
) {
    val c = MoneyTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptics = rememberMoneyHaptics()
    val bg by animateColorAsState(
        targetValue = if (pressed) c.surface else c.surfaceLowest,
        animationSpec = MoneyTheme.motion.snappyColor,
        label = "circleIconBg",
    )
    val shape = MoneyTheme.shapes.full
    Box(
        modifier = modifier
            .pressScale(interactionSource, pressedScale = 0.94f)
            .size(size)
            .softShadow(shape, strength = 0.6f)
            .clip(shape)
            .background(bg)
            .border(1.dp, c.outline, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = {
                    haptics.tick()
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = c.ink, modifier = Modifier.size(iconSize))
        if (showDot) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-11).dp, y = 10.dp)
                    .size(8.dp)
                    .clip(shape)
                    .background(bg)
                    .padding(1.5.dp)
                    .clip(shape)
                    .background(c.negative),
            )
        }
    }
}

/** Small 32dp `↗` button that opens the full page behind a module. */
@Composable
fun ExpandButton(contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CircleIconButton(
        icon = MoneyIcons.ArrowUpRight,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        size = 32.dp,
        iconSize = 14.dp,
    )
}

/** Quick Add: 56dp charcoal circle with a white plus. */
@Composable
fun QuickAddFab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = MoneyTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptics = rememberMoneyHaptics()
    val bg by animateColorAsState(
        targetValue = if (pressed) c.anchorPressed else c.anchor,
        animationSpec = MoneyTheme.motion.snappyColor,
        label = "quickAddFabBg",
    )
    val shape = MoneyTheme.shapes.full
    Box(
        modifier = modifier
            .pressScale(interactionSource, pressedScale = 0.94f)
            .size(56.dp)
            .softShadow(shape, strength = 3f)
            .clip(shape)
            .background(bg)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClickLabel = "Quick add",
                onClick = {
                    haptics.tick()
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(MoneyIcons.Plus, "Quick add", tint = c.onAnchor, modifier = Modifier.size(24.dp))
    }
}
