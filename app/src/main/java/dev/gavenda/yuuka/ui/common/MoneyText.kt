package dev.gavenda.yuuka.ui.common

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import dev.gavenda.yuuka.domain.DEFAULT_CURRENCY
import dev.gavenda.yuuka.domain.maskMoney
import kotlin.math.abs

/** Whether monetary amounts are currently masked across the screen. */
val LocalAmountsHidden = staticCompositionLocalOf { false }

/** Formats [minor] in [currency], masking the digits whenever [LocalAmountsHidden] is true. */
@Composable
fun displayMoney(minor: Long, currency: String = DEFAULT_CURRENCY): String =
    maskMoney(minor, currency, LocalAmountsHidden.current)

/** Tone a figure reads in. [SIGNED_ALERT] adds `error` for negative values (balances, transaction amounts). */
enum class MoneyTone { NEUTRAL, SIGNED, TRANSFER, SIGNED_ALERT }

@Composable
private fun moneyColor(amount: Long, tone: MoneyTone): Color = when (tone) {
    MoneyTone.TRANSFER -> MaterialTheme.colorScheme.secondary
    MoneyTone.NEUTRAL -> LocalContentColor.current
    MoneyTone.SIGNED_ALERT -> when {
        amount > 0 -> MaterialTheme.colorScheme.primary
        amount < 0 -> MaterialTheme.colorScheme.error
        else -> LocalContentColor.current
    }
    MoneyTone.SIGNED -> when {
        amount > 0 -> MaterialTheme.colorScheme.primary
        else -> LocalContentColor.current
    }
}

/**
 * Renders an amount through [displayMoney] so the privacy toggle can never miss a figure.
 */
@Composable
fun MoneyText(
    amount: Long,
    modifier: Modifier = Modifier,
    currency: String = DEFAULT_CURRENCY,
    tone: MoneyTone = MoneyTone.NEUTRAL,
    /** Always show a leading + or -, even when [tone] is not [MoneyTone.SIGNED]. */
    explicit: Boolean = false,
    style: TextStyle = TextStyle.Default,
) {
    val text = displayMoney(abs(amount), currency)
    val prefix = when {
        explicit -> if (amount < 0) "−" else "+"
        amount < 0 -> "−"
        else -> ""
    }
    Text(
        text = "$prefix$text",
        modifier = modifier,
        style = style.copy(fontFeatureSettings = "tnum"),
        color = moneyColor(amount, tone),
        maxLines = 1,
        softWrap = false,
    )
}
