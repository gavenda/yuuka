package dev.gavenda.yuuka.ui.common

import android.text.format.DateFormat
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.domain.AppPreferences
import dev.gavenda.yuuka.domain.TimePickerInputMode
import dev.gavenda.yuuka.domain.resolveUse24Hour
import org.koin.compose.koinInject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * Material 3's own date picker, in the standard dialog. Its state is a UTC-midnight
 * timestamp whatever the device's zone, so the conversions to and from [LocalDate]
 * are pinned to UTC — using the local zone would shift the date by a day.
 */
@Composable
fun YuukaDatePickerDialog(
    initial: LocalDate,
    onDismiss: () -> Unit,
    onPicked: (LocalDate) -> Unit,
    /** When set, days before it cannot be picked. */
    earliest: LocalDate? = null,
) {
    val selectableDates = remember(earliest) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                earliest == null || utcTimeMillis >= earliest.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

            override fun isSelectableYear(year: Int): Boolean = earliest == null || year >= earliest.year
        }
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = selectableDates,
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedDateMillis != null,
                onClick = {
                    state.selectedDateMillis?.let { onPicked(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                },
            ) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DatePicker(state = state)
    }
}

/** Whether times and the Material 3 time picker should use 24-hour format on this device. */
@Composable
fun rememberUse24Hour(preferences: AppPreferences = koinInject()): Boolean {
    val mode by preferences.timeFormatMode.collectAsStateWithLifecycle()
    val system24Hour = DateFormat.is24HourFormat(LocalContext.current)
    return resolveUse24Hour(mode, system24Hour)
}

/**
 * The expressive ("vibrant") time picker: scrolling hour and minute columns, with a
 * toggle to type the time in instead. Follows the user's time format preference
 * (System, 12-hour, or 24-hour) across both scroll and keyboard input modes.
 */
@Composable
fun YuukaTimePickerDialog(
    initial: LocalTime,
    onDismiss: () -> Unit,
    onPicked: (LocalTime) -> Unit,
    preferences: AppPreferences = koinInject(),
) {
    val is24Hour = rememberUse24Hour(preferences)
    val inputMode by preferences.timePickerInputMode.collectAsStateWithLifecycle()
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = is24Hour)
    // A Boolean rather than the mode itself: TimePickerDisplayMode is a value class, which cannot be saved in a Bundle.
    val defaultTyping = inputMode == TimePickerInputMode.input
    var typing by rememberSaveable(defaultTyping) { mutableStateOf(defaultTyping) }
    val displayMode = if (typing) TimePickerDisplayMode.Input else TimePickerDisplayMode.Scroll

    VibrantTimePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.isInputValid,
                onClick = { onPicked(LocalTime.of(state.hour, state.minute)) },
            ) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        modeToggleButton = {
            TimePickerDialogDefaults.ScrollDisplayModeToggle(
                onDisplayModeChange = { typing = !typing },
                displayMode = displayMode,
            )
        },
    ) {
        if (typing) {
            TimeInput(state = state, shapes = TimePickerDefaults.shapes())
        } else {
            TimeScroll(state = state, shapes = TimePickerDefaults.shapes())
        }
    }
}
