package com.moneymatters.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.theme.MoneyTheme

/**
 * A labeled single-line input matching DESIGN.md's form-input look (52dp, outlined, `md` radius).
 * [error], when set, replaces the label and border color and shows beneath the field.
 */
@Composable
fun FormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    error: String? = null,
    testTag: String? = null,
    focusRequester: FocusRequester? = null,
    onDone: (() -> Unit)? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
) {
    val c = MoneyTheme.colors
    val reducedMotion = MoneyTheme.reducedMotion
    var focused by remember { mutableStateOf(false) }
    var lastError by remember { mutableStateOf("") }
    if (error != null) lastError = error

    val labelColor by animateColorAsState(
        targetValue = if (error != null) c.negative else c.muted,
        animationSpec = MoneyTheme.motion.snappyColor,
        label = "formLabelColor",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            error != null -> c.negative
            focused -> c.anchor
            else -> c.outline
        },
        animationSpec = MoneyTheme.motion.snappyColor,
        label = "formBorderColor",
    )
    val borderWidth by animateDpAsState(
        targetValue = if (focused) 1.5.dp else 1.dp,
        animationSpec = if (reducedMotion) snap() else MoneyTheme.motion.snappyDp,
        label = "formBorderWidth",
    )
    val textStyle: TextStyle = MoneyTheme.type.bodyLg.copy(color = c.ink)
    Column(modifier.fillMaxWidth()) {
        Text(label, style = MoneyTheme.type.labelRegular, color = labelColor)
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(MoneyTheme.shapes.md)
                .background(c.surfaceLowest)
                // DESIGN.md: focus is a 1.5dp charcoal border, no glow.
                .border(borderWidth, borderColor, MoneyTheme.shapes.md)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty() && placeholder != null) {
                Text(placeholder, style = textStyle, color = c.muted)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = textStyle,
                cursorBrush = SolidColor(c.anchor),
                singleLine = true,
                visualTransformation = visualTransformation,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
                keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    .onFocusChanged { focused = it.isFocused; onFocusChange?.invoke(it.isFocused) }
                    .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
            )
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
}
