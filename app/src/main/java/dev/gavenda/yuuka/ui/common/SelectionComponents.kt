package dev.gavenda.yuuka.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.gavenda.yuuka.R
import java.util.Currency

@Composable
fun SettingsGroupHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 8.dp)
            .semantics { heading() },
    )
}

@Composable
fun SettingsGroupContainer(content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SegmentedGap), content = content)
}

@Composable
fun SettingItemRow(
    position: ItemPosition,
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    GroupedItem(position = position, modifier = Modifier.fillMaxWidth(), onClick = if (enabled) onClick else null) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
fun <T> ExpressiveButtonGroupSettingItem(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    labelProvider: @Composable (T) -> String,
    optionIcon: ((T) -> Int)? = null,
    position: ItemPosition,
) {
    SettingItemRow(position = position, onClick = {}, enabled = false) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                SettingIconAndText(icon, title, subtitle)
            }
            Spacer(modifier = Modifier.height(16.dp))
            ConnectedButtonGroup(
                options = options,
                selected = selectedOption,
                onSelect = onOptionSelected,
                label = { labelProvider(it) },
                icon = optionIcon,
            )
        }
    }
}

@Composable
fun ExpressiveSwitchSettingItem(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    position: ItemPosition,
) {
    GroupedItem(position = position, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingIconAndText(icon, title, subtitle)
            Spacer(modifier = Modifier.width(16.dp))
            YuukaSwitch(checked = checked, onCheckedChange = null)
        }
    }
}

@Composable
private fun RowScope.SettingIconAndText(@DrawableRes icon: Int, title: String, subtitle: String) {
    Icon(
        painter = painterResource(icon),
        contentDescription = null,
        modifier = Modifier.size(24.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.width(16.dp))
    Column(modifier = Modifier.weight(1f)) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Shared animated segmented selection row used by modal pickers (default account, currency, category,
 * filter options): morphs its corners and container color when selected and renders a trailing
 * checkmark badge (or checkbox when [multiSelect]).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SelectableGroupedRow(
    isSelected: Boolean,
    position: ItemPosition,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    multiSelect: Boolean = false,
    unselectedContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    startPadding: Dp = 16.dp,
    verticalPadding: Dp = 14.dp,
    horizontalSpacing: Dp = 16.dp,
    leading: @Composable (contentColor: Color) -> Unit,
    content: @Composable ColumnScope.(contentColor: Color, supportingColor: Color) -> Unit,
) {
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    val topRadius by animateDpAsState(
        targetValue = when {
            isSelected -> 20.dp
            position == ItemPosition.Top || position == ItemPosition.Single -> 16.dp
            else -> 4.dp
        },
        animationSpec = spatial,
        label = "selectionTopRadius",
    )
    val bottomRadius by animateDpAsState(
        targetValue = when {
            isSelected -> 20.dp
            position == ItemPosition.Bottom || position == ItemPosition.Single -> 16.dp
            else -> 4.dp
        },
        animationSpec = spatial,
        label = "selectionBottomRadius",
    )
    val itemShape = RoundedCornerShape(
        topStart = topRadius,
        topEnd = topRadius,
        bottomStart = bottomRadius,
        bottomEnd = bottomRadius,
    )
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else unselectedContainerColor,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "selectionBg",
    )
    val contentColor = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    val supportingColor = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant

    val interactionModifier = if (multiSelect) {
        Modifier.toggleable(value = isSelected, role = Role.Checkbox, onValueChange = { onClick() })
    } else {
        Modifier.selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(itemShape)
            .background(containerColor)
            .then(interactionModifier)
            .padding(start = startPadding, end = 16.dp, top = verticalPadding, bottom = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
    ) {
        leading(contentColor)
        Column(modifier = Modifier.weight(1f)) {
            content(contentColor, supportingColor)
        }
        if (multiSelect) {
            Checkbox(checked = isSelected, onCheckedChange = null)
        } else if (isSelected) {
            Box(
                modifier = Modifier.size(20.dp).background(MaterialTheme.colorScheme.onSecondaryContainer, shape = CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.check_48px),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.secondaryContainer,
                )
            }
        }
    }
}

@Composable
fun ExpressiveModalSelectionItem(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String? = null,
    isSelected: Boolean,
    position: ItemPosition,
    onClick: () -> Unit,
    multiSelect: Boolean = false,
) {
    SelectableGroupedRow(
        isSelected = isSelected,
        position = position,
        onClick = onClick,
        multiSelect = multiSelect,
        leading = { contentColor ->
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = if (isSelected) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        content = { contentColor, supportingColor ->
            Text(text = title, style = MaterialTheme.typography.bodyLarge, color = contentColor)
            if (subtitle != null) {
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = supportingColor)
            }
        },
    )
}

@Composable
fun ExpressiveCurrencyItemRow(
    currency: Currency,
    isSelected: Boolean,
    position: ItemPosition,
    onClick: () -> Unit,
) {
    val badgeBgColor = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    val badgeContentColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.onSurface
    SelectableGroupedRow(
        isSelected = isSelected,
        position = position,
        onClick = onClick,
        leading = {
            Box(
                modifier = Modifier.size(40.dp).background(color = badgeBgColor, shape = CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = currency.symbol,
                    style = if (currency.symbol.length <= 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
                    color = badgeContentColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        },
        content = { contentColor, supportingColor ->
            Text(text = currency.currencyCode, style = MaterialTheme.typography.bodyLarge, color = contentColor)
            Text(text = currency.displayName, style = MaterialTheme.typography.bodyMedium, color = supportingColor)
        },
    )
}
