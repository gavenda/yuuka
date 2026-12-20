package dev.gavenda.yuuka.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.domain.PALETTE
import dev.gavenda.yuuka.domain.PaletteSlot
import dev.gavenda.yuuka.domain.isHexColour

/** Extra curated swatches offered alongside the hex input when opting out of the primary 8-color palette. */
private val EXTRA_SWATCHES = listOf(
    PaletteSlot("Crimson", "#be123c"),
    PaletteSlot("Coral", "#f97316"),
    PaletteSlot("Amber", "#d97706"),
    PaletteSlot("Gold", "#ca8a04"),
    PaletteSlot("Lime", "#65a30d"),
    PaletteSlot("Emerald", "#059669"),
    PaletteSlot("Teal", "#0d9488"),
    PaletteSlot("Cyan", "#0891b2"),
    PaletteSlot("Sky", "#0284c7"),
    PaletteSlot("Indigo", "#4f46e5"),
    PaletteSlot("Purple", "#7c3aed"),
    PaletteSlot("Orchid", "#c026d3"),
    PaletteSlot("Rose", "#e11d48"),
    PaletteSlot("Brown", "#92400e"),
    PaletteSlot("Slate", "#64748b"),
    PaletteSlot("Charcoal", "#334155"),
)

private const val CUSTOM_START = "#64748b"

/**
 * Color selector for tags and categories: the primary 8-color palette as a row of swatches plus
 * a custom slot that expands into additional curated swatches and an exact `#RRGGBB` hex field.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColourField(color: String, onColorChange: (String) -> Unit, field: FieldState) {
    val isCustomColor = PALETTE.none { it.light.equals(color, ignoreCase = true) }
    val isValidColor = isHexColour(color)
    val customLabel = stringResource(R.string.custom_colour)

    Text(stringResource(R.string.label_colour), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        PALETTE.forEach { slot ->
            ColorSwatch(
                label = slot.name,
                color = colorFromHex(slot.light),
                selected = color.equals(slot.light, ignoreCase = true),
                onClick = { onColorChange(slot.light) },
            )
        }

        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .semantics { contentDescription = customLabel }
                .selectable(selected = isCustomColor, role = Role.RadioButton) { if (!isCustomColor) onColorChange(CUSTOM_START) },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (isCustomColor && isValidColor) colorFromHex(color) else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(
                        width = if (isCustomColor) 2.dp else 1.dp,
                        color = if (isCustomColor) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (!isCustomColor) {
                    Icon(
                        painterResource(R.drawable.add_48px),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }

    if (isCustomColor) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            EXTRA_SWATCHES.forEach { slot ->
                ColorSwatch(
                    label = slot.name,
                    color = colorFromHex(slot.light),
                    selected = color.equals(slot.light, ignoreCase = true),
                    onClick = { onColorChange(slot.light) },
                )
            }
        }

        YuukaTextField(
            value = color,
            onValueChange = onColorChange,
            label = stringResource(R.string.custom_colour_hex),
            placeholder = stringResource(R.string.placeholder_hex_sample),
            singleLine = true,
            field = field,
        )
    }
}

@Composable
private fun ColorSwatch(label: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics { contentDescription = label }
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(color)
                .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
        )
    }
}

@Composable
private fun colorFromHex(hex: String): Color =
    runCatching { Color(hex.toColorInt()) }.getOrDefault(MaterialTheme.colorScheme.onSurfaceVariant)
