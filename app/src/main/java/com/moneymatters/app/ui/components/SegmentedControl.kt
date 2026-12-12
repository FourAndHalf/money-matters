package com.moneymatters.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.theme.MoneyTheme

/**
 * A small, fixed set of mutually exclusive options in one pill container (design/DESIGN.md →
 * Segmented controls). A single continuous raised thumb glides to the selected segment; others are
 * muted text. Prefer this over toggled [Pill]s for a short, fixed choice like "Everyday / Accountant".
 */
@Composable
fun <T> SegmentedControl(
    options: List<T>,
    selectedOption: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
) {
    if (options.isEmpty()) return
    val c = MoneyTheme.colors
    val haptics = rememberMoneyHaptics()
    val reducedMotion = MoneyTheme.reducedMotion
    val selectedIndex = options.indexOf(selectedOption).coerceAtLeast(0)
    val pillShape = MoneyTheme.shapes.full

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(pillShape)
            .background(c.surface)
            .padding(3.dp),
    ) {
        val segmentWidth = maxWidth / options.size
        val thumbOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = if (reducedMotion) snap() else MoneyTheme.motion.snappyDp,
            label = "segmentedThumbOffset",
        )
        Box(
            Modifier
                .offset(x = thumbOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .softShadow(pillShape, strength = 0.5f)
                .clip(pillShape)
                .background(c.surfaceLowest)
                .border(
                    width = 0.5.dp,
                    color = if (c.isDark) c.outline else c.outline.copy(alpha = 0.6f),
                    shape = pillShape,
                ),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEach { option ->
                val isSelected = option == selectedOption
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) c.ink else c.muted,
                    animationSpec = MoneyTheme.motion.snappyColor,
                    label = "segmentedTextColor",
                )
                val interactionSource = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(pillShape)
                        .semantics { selected = isSelected }
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            role = Role.Tab,
                            onClick = {
                                if (!isSelected) haptics.tick()
                                onSelect(option)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label(option), style = MoneyTheme.type.labelRegular, color = textColor, maxLines = 1)
                }
            }
        }
    }
}
