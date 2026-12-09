package com.jimz011apps.hki7.ui.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.input.KeyboardType

/**
 * Password/PIN field over Material's secure text field, taking a plain value like the other
 * fields do. Use [inputTransformation] to restrict what can be typed; filtering in
 * [onValueChange] would leave the field showing text the caller rejected.
 */
@Composable
fun HKISecretTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visible: Boolean = false,
    inputTransformation: InputTransformation? = null,
    keyboardType: KeyboardType = KeyboardType.Password,
    shape: Shape = OutlinedTextFieldDefaults.shape
) {
    OutlinedSecureTextField(
        state = rememberSyncedTextFieldState(value, onValueChange),
        modifier = modifier,
        label = label?.let { content -> { content() } },
        supportingText = supportingText,
        trailingIcon = trailingIcon,
        isError = isError,
        inputTransformation = inputTransformation,
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, autoCorrectEnabled = false),
        shape = shape
    )
}

/** Keeps digits only, at most [maxLength] of them, so a pasted "12 34" becomes "1234". */
class DigitsOnly(private val maxLength: Int) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val text = asCharSequence().toString()
        val kept = text.filter(Char::isDigit).take(maxLength)
        if (kept != text) replace(0, length, kept)
    }
}

/**
 * Bridges a hoisted string to the [TextFieldState] the current text fields need. Deliberately a
 * plain remember: rememberTextFieldState would write passwords into the saved instance state.
 */
@Composable
internal fun rememberSyncedTextFieldState(value: String, onValueChange: (String) -> Unit): TextFieldState {
    val state = remember { TextFieldState(value) }
    // The text both sides last agreed on, which tells the user's typing from the caller's changes.
    val agreed = remember { arrayOf(value) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { text ->
            if (text != agreed[0]) {
                agreed[0] = text
                currentOnValueChange(text)
            }
        }
    }
    SideEffect {
        if (value != agreed[0]) {
            agreed[0] = value
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    return state
}
