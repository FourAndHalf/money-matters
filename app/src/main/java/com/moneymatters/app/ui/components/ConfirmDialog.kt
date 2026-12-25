package com.moneymatters.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme

/**
 * Paper & Ink confirmation dialog: `surfaceLowest`, `xl` (28dp) shape, 1dp `outline` hairline,
 * `ink` 28% scrim, `headlineLg` title, `bodyMd` muted message, and `Pill` actions.
 */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmStyle: PillStyle = PillStyle.Destructive,
    dismissLabel: String = "Cancel",
    confirmEnabled: Boolean = true,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = MoneyTheme.colors
    val shape = MoneyTheme.shapes.xl
    val reducedMotion = MoneyTheme.reducedMotion
    val haptics = rememberMoneyHaptics()
    val visibleState = remember { MutableTransitionState(false).apply { targetState = true } }
    val enter = if (reducedMotion) {
        fadeIn(MoneyMotion.reducedFade)
    } else {
        scaleIn(initialScale = 0.86f, animationSpec = MoneyMotion.Momentum) + fadeIn(MoneyMotion.mediumFade)
    }
    val exit = if (reducedMotion) {
        fadeOut(MoneyMotion.reducedFade)
    } else {
        scaleOut(targetScale = 0.94f, animationSpec = MoneyMotion.Fluid) + fadeOut(MoneyMotion.fastFade)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(c.ink.copy(alpha = 0.28f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(visibleState = visibleState, enter = enter, exit = exit) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 400.dp)
                        .softShadow(shape, strength = 2f)
                        .clip(shape)
                        .background(c.surfaceLowest)
                        .border(1.dp, c.outline, shape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .padding(24.dp),
                ) {
                    Text(title, style = MoneyTheme.type.headlineLg, color = c.ink)
                    Spacer(Modifier.height(8.dp))
                    Text(text, style = MoneyTheme.type.bodyMd, color = c.muted)
                    if (content != null) {
                        Spacer(Modifier.height(14.dp))
                        content()
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Pill(
                            text = dismissLabel,
                            onClick = {
                                haptics.tick()
                                onDismiss()
                            },
                            style = PillStyle.Secondary,
                            height = 40.dp,
                        )
                        Pill(
                            text = confirmLabel,
                            onClick = {
                                if (confirmEnabled) {
                                    haptics.confirm()
                                    onDismiss()
                                    onConfirm()
                                }
                            },
                            style = confirmStyle,
                            height = 40.dp,
                            modifier = if (confirmEnabled) Modifier else Modifier.alpha(0.45f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Paper & Ink styled dropdown menu: `surfaceLowest`, `md` (14dp) shape, 1dp `outline` hairline.
 * Pair with [MoneyDropdownMenuItem].
 */
@Composable
fun MoneyDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = MoneyTheme.colors
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = MoneyTheme.shapes.md,
        containerColor = c.surfaceLowest,
        tonalElevation = 0.dp,
        shadowElevation = if (c.isDark) 0.dp else 6.dp,
        border = BorderStroke(1.dp, c.outline),
        content = content,
    )
}

/**
 * Single item inside [MoneyDropdownMenu]: Geist `bodyMd`, selected indicator, and haptic tick on tap.
 */
@Composable
fun MoneyDropdownMenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    val c = MoneyTheme.colors
    val haptics = rememberMoneyHaptics()
    DropdownMenuItem(
        text = {
            Text(
                text = text,
                style = MoneyTheme.type.bodyMd.copy(
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                ),
                color = c.ink,
            )
        },
        onClick = {
            haptics.tick()
            onClick()
        },
        modifier = modifier.then(if (selected) Modifier.background(c.surface) else Modifier),
        trailingIcon = if (selected) {
            {
                Icon(
                    MoneyIcons.Check,
                    contentDescription = "Selected",
                    tint = c.ink,
                    modifier = Modifier.size(16.dp),
                )
            }
        } else {
            null
        },
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    )
}

/**
 * Paper & Ink styled modal bottom sheet: `surfaceLowest`, `xl` (28dp) top corners,
 * 1dp top hairline, `36×4dp` `barIdle` drag handle, and `ink` 28% scrim.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneyBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = MoneyTheme.colors
    val topShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier.border(1.dp, c.outline, topShape),
        sheetState = sheetState,
        shape = topShape,
        containerColor = c.surfaceLowest,
        contentColor = c.ink,
        tonalElevation = 0.dp,
        scrimColor = c.ink.copy(alpha = 0.28f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(MoneyTheme.shapes.full)
                        .background(c.barIdle),
                )
            }
        },
        content = content,
    )
}
