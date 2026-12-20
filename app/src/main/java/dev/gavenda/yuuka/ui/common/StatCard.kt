package dev.gavenda.yuuka.ui.common

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.gavenda.yuuka.domain.DEFAULT_CURRENCY

/** The container a [StatCard] is drawn on. */
enum class StatTone { Surface, Secondary, Tertiary }

/** One hero figure per view: everything else on the screen explains it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StatCard(
    label: String,
    amount: Long,
    modifier: Modifier = Modifier,
    currency: String = DEFAULT_CURRENCY,
    caption: String? = null,
    signed: Boolean = false,
    hero: Boolean = false,
    /** Draws the card on a secondary or tertiary container, with its figure in the container's own content colour. */
    tone: StatTone = StatTone.Surface,
    /** Lets the cat into the card's bottom corner, for the one card a screen leads with. */
    watermark: Boolean = false,
) {
    // The inflow colour (primary) is not made for a tinted container, so the figure keeps the content colour and the sign carries the direction.
    val tinted = tone != StatTone.Surface
    val scheme = MaterialTheme.colorScheme
    val cardColors = when (tone) {
        StatTone.Surface -> CardDefaults.cardColors(containerColor = scheme.surfaceContainer, contentColor = scheme.onSurface)
        StatTone.Secondary -> CardDefaults.cardColors(containerColor = scheme.secondaryContainer, contentColor = scheme.onSecondaryContainer)
        StatTone.Tertiary -> CardDefaults.cardColors(containerColor = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer)
    }

    Card(modifier = modifier.fillMaxWidth(), colors = cardColors) {
        val mark = if (watermark) Modifier.fillMaxWidth().catWatermark(LocalContentColor.current) else Modifier
        Column(modifier = mark.padding(20.dp)) {
            val secondaryColor = if (tinted) LocalContentColor.current.copy(alpha = 0.8f) else scheme.onSurfaceVariant
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = secondaryColor,
            )
            MoneyText(
                amount = amount,
                modifier = Modifier.padding(top = 8.dp),
                currency = currency,
                tone = if (signed && !tinted) MoneyTone.SIGNED else MoneyTone.NEUTRAL,
                style = if (hero) MaterialTheme.typography.displaySmallEmphasized else MaterialTheme.typography.headlineMediumEmphasized,
            )
            if (caption != null) {
                Text(
                    text = caption,
                    modifier = Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryColor,
                )
            }
        }
    }
}
