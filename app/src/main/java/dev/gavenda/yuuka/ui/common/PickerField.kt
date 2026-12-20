package dev.gavenda.yuuka.ui.common

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import dev.gavenda.yuuka.R

/**
 * A read-only field that opens a picker instead of a keyboard, used for date/time entry. It stays
 * an enabled field, so it keeps its focus and accessibility semantics; pointer taps are read off its
 * interaction source while TalkBack / Switch Access and keyboard Enter/Space open the picker through
 * explicit semantics and key handling.
 *
 * With [enabled] false it shows its [value] but never opens — for a value someone else decides,
 * such as the time of day of a transaction a subscription posted.
 */
@Composable
fun PickerField(
    value: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    /** Non-null shows a trailing clear button whenever there is a value to clear (ignored when [trailingIcon] is set). */
    onClear: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focusManager = LocalFocusManager.current
    val currentOnClick by rememberUpdatedState(onClick)
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect {
            if (it is PressInteraction.Release) {
                focusManager.clearFocus()
                currentOnClick()
            }
        }
    }

    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        enabled = enabled,
        singleLine = true,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = supportingText?.let { { Text(it) } },
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon ?: if (onClear != null && enabled && value.isNotEmpty()) {
            {
                IconButton(onClick = onClear) {
                    Icon(painterResource(R.drawable.cancel_48px), contentDescription = stringResource(R.string.cd_clear))
                }
            }
        } else {
            null
        },
        interactionSource = interactionSource,
        modifier = modifier
            .onPreviewKeyEvent { event ->
                if (enabled && event.type == KeyEventType.KeyUp && (event.key == Key.Enter || event.key == Key.Spacebar)) {
                    currentOnClick()
                    true
                } else {
                    false
                }
            }
            .semantics {
                role = Role.Button
                if (enabled) {
                    onClick(label = label) {
                        currentOnClick()
                        true
                    }
                }
            },
    )
}
