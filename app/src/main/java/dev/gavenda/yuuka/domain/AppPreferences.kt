package dev.gavenda.yuuka.domain

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val PREFS_NAME = "yuuka.prefs"
private const val KEY_MIGRATED = "migrated_v1"
private const val KEY_AMOUNTS_HIDDEN = "amounts_hidden"
private const val KEY_THEME_MODE = "theme_mode"
private const val KEY_TIME_FORMAT_MODE = "time_format_mode"
private const val KEY_TIME_PICKER_INPUT_MODE = "time_picker_input_mode"

@Suppress("EnumEntryName") // persisted preference values
enum class ThemeMode {
    system,
    light,
    dark,
}

@Suppress("EnumEntryName") // persisted preference values
enum class TimeFormatMode {
    system,
    h12,
    h24,
}

@Suppress("EnumEntryName") // persisted preference values
enum class TimePickerInputMode {
    scroll,
    input,
}

/** Resolves whether 24-hour clock format should be used for [mode] given Android's [system24Hour] setting. */
fun resolveUse24Hour(mode: TimeFormatMode, system24Hour: Boolean): Boolean = when (mode) {
    TimeFormatMode.system -> system24Hour
    TimeFormatMode.h12 -> false
    TimeFormatMode.h24 -> true
}

/**
 * Local device-only display preferences (privacy toggle, theme mode, and time format/picker style),
 * stored in a single SharedPreferences file.
 */
class AppPreferences(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also {
        migrateLegacyPrefs(context, it)
    }

    private val _amountsHidden = MutableStateFlow(prefs.getBoolean(KEY_AMOUNTS_HIDDEN, false))
    val amountsHidden: StateFlow<Boolean> = _amountsHidden.asStateFlow()

    private val _themeMode = MutableStateFlow(readEnum(KEY_THEME_MODE, ThemeMode.system))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _timeFormatMode = MutableStateFlow(readEnum(KEY_TIME_FORMAT_MODE, TimeFormatMode.system))
    val timeFormatMode: StateFlow<TimeFormatMode> = _timeFormatMode.asStateFlow()

    private val _timePickerInputMode = MutableStateFlow(readEnum(KEY_TIME_PICKER_INPUT_MODE, TimePickerInputMode.scroll))
    val timePickerInputMode: StateFlow<TimePickerInputMode> = _timePickerInputMode.asStateFlow()

    fun toggleAmountsHidden() {
        val next = !_amountsHidden.value
        _amountsHidden.value = next
        prefs.edit { putBoolean(KEY_AMOUNTS_HIDDEN, next) }
    }

    /** Non-composable money formatter respecting the current privacy toggle (e.g. for snackbars). */
    fun formatMoney(minor: Long, currency: String = DEFAULT_CURRENCY): String =
        maskMoney(minor, currency, _amountsHidden.value)

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        prefs.edit { putString(KEY_THEME_MODE, mode.name) }
    }

    fun setTimeFormatMode(mode: TimeFormatMode) {
        _timeFormatMode.value = mode
        prefs.edit { putString(KEY_TIME_FORMAT_MODE, mode.name) }
    }

    fun setTimePickerInputMode(mode: TimePickerInputMode) {
        _timePickerInputMode.value = mode
        prefs.edit { putString(KEY_TIME_PICKER_INPUT_MODE, mode.name) }
    }

    private inline fun <reified T : Enum<T>> readEnum(key: String, default: T): T =
        runCatching { enumValueOf<T>(prefs.getString(key, null) ?: default.name) }.getOrDefault(default)

    private fun migrateLegacyPrefs(context: Context, target: SharedPreferences) {
        if (target.getBoolean(KEY_MIGRATED, false)) return
        val privacy = context.getSharedPreferences("yuuka.privacy", Context.MODE_PRIVATE)
        val theme = context.getSharedPreferences("yuuka.theme", Context.MODE_PRIVATE)
        val time = context.getSharedPreferences("yuuka.time_format", Context.MODE_PRIVATE)
        target.edit {
            if (privacy.contains("amounts_hidden")) putBoolean(KEY_AMOUNTS_HIDDEN, privacy.getBoolean("amounts_hidden", false))
            theme.getString("mode", null)?.let { putString(KEY_THEME_MODE, it) }
            time.getString("mode", null)?.let { putString(KEY_TIME_FORMAT_MODE, it) }
            time.getString("picker_mode", null)?.let { putString(KEY_TIME_PICKER_INPUT_MODE, it) }
            putBoolean(KEY_MIGRATED, true)
        }
    }
}
