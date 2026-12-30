package com.moneymatters.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme

/** Quiet resting shadow: a hairline plus one wide, faint layer (design/DESIGN.md → Elevation). Light theme only. */
@Composable
fun Modifier.softShadow(shape: Shape, strength: Float = 1f): Modifier =
    if (MoneyTheme.colors.isDark) {
        this
    } else {
        this
            .dropShadow(shape, Shadow(radius = 1.dp, color = ShadowInk.copy(alpha = 0.03f * strength), offset = DpOffset(0.dp, 1.dp)))
            .dropShadow(shape, Shadow(radius = 32.dp, color = ShadowInk.copy(alpha = 0.04f * strength), offset = DpOffset(0.dp, 12.dp)))
    }

internal val ShadowInk = Color(0xFF151515)

/**
 * A bento module: a rounded tile on the canvas with a hairline border and, in light theme, one wide faint shadow.
 * Dark modules use the hairline alone. Use one per dashboard section.
 * Inside an [EntranceHost] it takes its turn in the page's opening stagger.
 * Pass [background] to swap the surface for a gradient (only the Leeway hero does this).
 */
@Composable
fun Module(
    modifier: Modifier = Modifier,
    shape: Shape = MoneyTheme.shapes.lg,
    background: Brush? = null,
    contentPadding: Dp = MoneyTheme.spacing.cardPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MoneyTheme.colors
    Column(
        modifier = modifier
            .riseIn()
            .fillMaxWidth()
            .softShadow(shape)
            .clip(shape)
            .then(if (background != null) Modifier.background(background) else Modifier.background(colors.surfaceLow))
            .border(1.dp, colors.outline, shape)
            .padding(contentPadding),
        content = content,
    )
}

/** A panel nested inside a module: one tone darker, no shadow. */
@Composable
fun InnerPanel(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MoneyTheme.shapes.md)
            .background(MoneyTheme.colors.surface)
            .padding(contentPadding),
        content = content,
    )
}

/** Module title, optional muted subtitle and a top-right action (pill or round icon button). */
@Composable
fun ModuleHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MoneyTheme.type.headlineMd, color = MoneyTheme.colors.ink)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MoneyTheme.type.bodySm,
                    color = MoneyTheme.colors.muted,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
        action?.invoke()
    }
}

/**
 * A [ModuleHeader] that opens and closes the module under it: tap anywhere on the header, a chevron shows which way it
 * will go. An [action] (e.g. a "+ New" pill) stays next to the chevron. Pair with [CollapsibleBody].
 */
@Composable
fun CollapsibleModuleHeader(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = rememberMoneyHaptics()
    val reducedMotion = MoneyTheme.reducedMotion
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (reducedMotion) snap() else MoneyMotion.Snappy,
        label = "chevronRotation",
    )
    ModuleHeader(
        title,
        modifier = modifier
            .pressScale(interactionSource, pressedScale = 0.985f)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClickLabel = if (expanded) "Collapse $title" else "Expand $title",
                onClick = {
                    haptics.tick()
                    onToggle()
                },
            ),
        subtitle = subtitle,
        action = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                action?.invoke()
                Icon(
                    MoneyIcons.ChevronDown,
                    null,
                    tint = MoneyTheme.colors.muted,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(rotation),
                )
            }
        },
    )
}

/** A quiet disclosure for accounting and methodology notes that stay out of the default view. */
@Composable
fun FootnoteToggle(
    label: String = "How this works",
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val reducedMotion = MoneyTheme.reducedMotion
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (reducedMotion) snap() else MoneyMotion.Snappy,
        label = "footnoteChevron",
    )
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .clip(MoneyTheme.shapes.sm)
                .clickable(role = Role.Button, onClickLabel = if (expanded) "Hide $label" else "Show $label", onClick = { expanded = !expanded })
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MoneyTheme.type.labelRegular, color = MoneyTheme.colors.muted)
            Icon(MoneyIcons.ChevronDown, null, tint = MoneyTheme.colors.muted, modifier = Modifier.size(14.dp).rotate(rotation))
        }
        CollapsibleBody(expanded) { Column(Modifier.padding(top = 4.dp), content = content) }
    }
}

/** What a [CollapsibleModuleHeader] shows and hides. */
@Composable
fun CollapsibleBody(expanded: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val reducedMotion = MoneyTheme.reducedMotion
    val enter = if (reducedMotion) {
        fadeIn(MoneyMotion.reducedFade)
    } else {
        expandVertically(animationSpec = MoneyMotion.FluidIntSize, expandFrom = Alignment.Top) + fadeIn(MoneyMotion.mediumFade)
    }
    val exit = if (reducedMotion) {
        fadeOut(MoneyMotion.reducedFade)
    } else {
        shrinkVertically(animationSpec = MoneyMotion.FluidIntSize, shrinkTowards = Alignment.Top) + fadeOut(MoneyMotion.fastFade)
    }
    AnimatedVisibility(visible = expanded, enter = enter, exit = exit) {
        Column(content = content)
    }
}
