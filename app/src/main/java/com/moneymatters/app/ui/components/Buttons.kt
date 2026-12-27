package com.moneymatters.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme
import kotlin.math.abs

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
    /** Turns a [trailingIcon] chevron over while what it opens is open. */
    expanded: Boolean = false,
) {
    val c = MoneyTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptics = rememberMoneyHaptics()
    val (targetBg, targetFg, targetStroke) = when (style) {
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
    // Being chosen turns the pill from light to dark or back. Text fading the other way would vanish where they meet,
    // so it switches there instead, to whichever of the two reads better.
    val fg = if (style == PillStyle.Primary || style == PillStyle.Secondary) {
        listOf(targetFg, c.ink, c.onAnchor).maxBy { abs(it.luminance() - bg.luminance()) }
    } else targetFg
    val stroke by animateColorAsState(targetStroke, MoneyTheme.motion.snappyColor, label = "pillStroke")
    val turn by animateFloatAsState(if (expanded) 180f else 0f, if (MoneyTheme.reducedMotion) snap() else MoneyTheme.motion.snappy, label = "pillChevron")
    val shape = MoneyTheme.shapes.full
    Row(
        modifier = modifier
            .pressScale(interactionSource, pressedScale = 0.95f)
            .easeSize()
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
        if (trailingIcon != null) Icon(trailingIcon, null, tint = fg, modifier = Modifier.size(10.dp).rotate(turn))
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
    /** For moving the icon inside its circle, e.g. [spinWhile]. */
    iconModifier: Modifier = Modifier,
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
            .pressScale(interactionSource, pressedScale = 0.88f)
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
        Icon(icon, contentDescription, tint = c.ink, modifier = iconModifier.size(iconSize))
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

/**
 * Quick Add: 56dp charcoal circle with a white plus that turns into place. With a [label] it widens into a pill that
 * says what the plus will add on this page.
 */
@Composable
fun QuickAddFab(onClick: () -> Unit, modifier: Modifier = Modifier, label: String? = null) {
    val c = MoneyTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptics = rememberMoneyHaptics()
    val bg by animateColorAsState(
        targetValue = if (pressed) c.anchorPressed else c.anchor,
        animationSpec = MoneyTheme.motion.snappyColor,
        label = "quickAddFabBg",
    )
    val reducedMotion = MoneyTheme.reducedMotion
    val turn = remember { Animatable(if (reducedMotion) 0f else -135f) }
    LaunchedEffect(Unit) { turn.animateTo(0f, MoneyMotion.Bouncy) }
    // Kept while the pill closes, so the word doesn't vanish before its space does.
    var lastLabel by remember { mutableStateOf(label.orEmpty()) }
    if (label != null) lastLabel = label
    val shape = MoneyTheme.shapes.full
    Row(
        modifier = modifier
            .pressScale(interactionSource, pressedScale = 0.88f)
            .height(56.dp)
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
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            Icon(MoneyIcons.Plus, "Quick add", tint = c.onAnchor, modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = turn.value })
        }
        AnimatedVisibility(
            visible = label != null,
            enter = if (reducedMotion) fadeIn(MoneyMotion.reducedFade) else expandHorizontally(MoneyMotion.SnappyIntSize) + fadeIn(MoneyMotion.mediumFade),
            exit = if (reducedMotion) fadeOut(MoneyMotion.reducedFade) else shrinkHorizontally(MoneyMotion.SnappyIntSize) + fadeOut(MoneyMotion.fastFade),
        ) {
            Text(lastLabel, style = MoneyTheme.type.labelRegular, color = c.onAnchor, maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 20.dp))
        }
    }
}
