package com.moneymatters.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Shown = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/**
 * A date input that opens a calendar instead of asking for typed digits; looks like [FormField].
 */
@Composable
fun DateField(
    label: String,
    date: LocalDate?,
    onDateChange: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
) {
    val c = MoneyTheme.colors
    val reducedMotion = MoneyTheme.reducedMotion
    val haptics = rememberMoneyHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    var open by remember { mutableStateOf(false) }
    var lastError by remember { mutableStateOf("") }
    if (error != null) lastError = error

    val labelColor by animateColorAsState(
        targetValue = if (error != null) c.negative else c.muted,
        animationSpec = MoneyTheme.motion.snappyColor,
        label = "dateLabelColor",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            error != null -> c.negative
            open -> c.anchor
            else -> c.outline
        },
        animationSpec = MoneyTheme.motion.snappyColor,
        label = "dateBorderColor",
    )
    val borderWidth by animateDpAsState(
        targetValue = if (open) 1.5.dp else 1.dp,
        animationSpec = if (reducedMotion) snap() else MoneyTheme.motion.snappyDp,
        label = "dateBorderWidth",
    )

    Column(modifier.fillMaxWidth()) {
        Text(label, style = MoneyTheme.type.labelRegular, color = labelColor)
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier
                .pressScale(interactionSource, pressedScale = 0.985f)
                .fillMaxWidth()
                .height(52.dp)
                .clip(MoneyTheme.shapes.md)
                .background(c.surfaceLowest)
                .border(borderWidth, borderColor, MoneyTheme.shapes.md)
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClickLabel = "Pick $label",
                ) {
                    haptics.tick()
                    open = true
                }
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(date?.format(Shown) ?: "Pick a date", style = MoneyTheme.type.bodyLg, color = if (date == null) c.muted else c.ink)
            Icon(MoneyIcons.ChevronDown, contentDescription = null, tint = c.muted, modifier = Modifier.size(18.dp).semantics { contentDescription = "Calendar" })
        }
        AnimatedVisibility(
            visible = error != null,
            enter = if (reducedMotion) {
                fadeIn(MoneyTheme.motion.reducedFade)
            } else {
                expandVertically(animationSpec = MoneyTheme.motion.snappyIntSize) + fadeIn(MoneyTheme.motion.mediumFade)
            },
            exit = if (reducedMotion) {
                fadeOut(MoneyTheme.motion.reducedFade)
            } else {
                shrinkVertically(animationSpec = MoneyTheme.motion.snappyIntSize) + fadeOut(MoneyTheme.motion.fastFade)
            },
        ) {
            Text(lastError, style = MoneyTheme.type.bodySm, color = c.negative, modifier = Modifier.padding(top = 4.dp))
        }
    }
    if (open) DatePick(date, onDismiss = { open = false }) { onDateChange(it); open = false }
}

/** The calendar itself, for a control that isn't a [DateField]. Works in UTC midnights, so the day you tap is the day you get. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePick(date: LocalDate?, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = (date ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) { DatePicker(state) }
}
