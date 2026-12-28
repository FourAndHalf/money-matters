package com.moneymatters.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme

@Immutable
data class NavItem(val label: String, val icon: ImageVector)

/**
 * Floating bottom bar on a module surface with a hairline. The active item is ink on a soft
 * track pill that stretches as it slides; inactive items are muted. Choosing a view is structure, so it stays quiet.
 * True backdrop blur is not available in Compose without extra libraries, and DESIGN.md
 * allows a solid fallback.
 */
@Composable
fun MoneyBottomBar(
    items: List<NavItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MoneyTheme.colors
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    val haptics = rememberMoneyHaptics()
    val shape = MoneyTheme.shapes.xl
    val glass = c.surfaceLow.copy(alpha = 0.98f)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(70.dp)
            .softShadow(shape, strength = 2f)
            .clip(shape)
            .background(glass)
            .border(1.dp, c.outline, shape)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val count = items.size.coerceAtLeast(1)
        val slotWidth = maxWidth / count
        val pillWidth = slotWidth.coerceAtMost(64.dp)
        val clampedSelected = selected.coerceIn(0, (count - 1).coerceAtLeast(0))
        val targetOffset = slotWidth * clampedSelected + (slotWidth - pillWidth) / 2
        val (pillStart, pillStretch) = animateThumb(targetOffset, pillWidth)
        if (items.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(pillStart.roundToPx(), 0) }
                    .size(pillStretch, 54.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(c.surfaceHigh),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { i, item ->
                val on = i == selected
                val interactionSource = remember { MutableInteractionSource() }
                val fg by animateColorAsState(
                    targetValue = if (on) c.ink else c.muted,
                    animationSpec = if (reducedMotion) snap() else motion.snappyColor,
                    label = "tabFg",
                )
                // The chosen icon hops up and settles a touch larger.
                val lift by animateFloatAsState(
                    targetValue = if (on) 1f else 0f,
                    animationSpec = if (reducedMotion) snap() else MoneyMotion.Bouncy,
                    label = "tabLift",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier
                            .size(pillWidth, 54.dp)
                            .pressScale(interactionSource, pressedScale = 0.9f)
                            .clip(RoundedCornerShape(20.dp))
                            .selectable(
                                selected = on,
                                interactionSource = interactionSource,
                                indication = LocalIndication.current,
                                role = Role.Tab,
                                onClick = {
                                    if (!on) haptics.tick()
                                    onSelect(i)
                                },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    ) {
                        Icon(
                            item.icon, null, tint = fg,
                            modifier = Modifier.size(20.dp).graphicsLayer {
                                scaleX = 1f + 0.12f * lift
                                scaleY = scaleX
                                translationY = -1.5.dp.toPx() * lift
                            },
                        )
                        Text(
                            item.label,
                            style = MoneyTheme.type.labelBadge.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium),
                            color = fg,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
