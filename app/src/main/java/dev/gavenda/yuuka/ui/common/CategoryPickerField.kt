package dev.gavenda.yuuka.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.Category
import dev.gavenda.yuuka.domain.CategoryGroup
import dev.gavenda.yuuka.domain.filterCategoryGroups

/**
 * Hybrid category picker for forms (Transaction, Transfer fee, Subscription):
 * - Displays the chosen category's harmonised colour tag icon, `"Parent › Child"` breadcrumb
 *   (preserving archived category names when editing old entries), and a one-tap clear button.
 * - Shows a compact single-row strip of [frequentIds] quick-pick chips beneath the field when
 *   history exists, so everyday categories take a single tap.
 * - Tapping the field opens a searchable, colour-coded grouped dialog with segmented parent/child
 *   blocks and zero bottom sheets.
 */
@Composable
fun CategoryPickerField(
    label: String,
    selectedId: String,
    groups: List<CategoryGroup>,
    allCategories: List<Category>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    frequentIds: List<String> = emptyList(),
    enabled: Boolean = true,
) {
    var open by rememberSaveable { mutableStateOf(false) }

    val uncategorizedLabel = stringResource(R.string.category_uncategorized)
    val categoriesById = remember(allCategories) { allCategories.associateBy { it.id } }
    val selectedCategory = selectedId.takeIf { it.isNotBlank() }?.let { categoriesById[it] }
    val parentCategory = selectedCategory?.parentId?.let { categoriesById[it] }

    val displayValue = if (selectedCategory == null) {
        uncategorizedLabel
    } else {
        val selfLabel = if (selectedCategory.archived) {
            stringResource(R.string.name_archived, selectedCategory.name)
        } else {
            selectedCategory.name
        }
        if (parentCategory != null) "${parentCategory.name} › $selfLabel" else selfLabel
    }

    val frequentCategories = remember(frequentIds, categoriesById) {
        frequentIds.mapNotNull { id -> categoriesById[id]?.takeIf { !it.archived } }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val focusManager = LocalFocusManager.current
    val openPicker: () -> Unit = { if (enabled) open = true }
    val currentOpenPicker by rememberUpdatedState(openPicker)
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect {
            if (it is PressInteraction.Release) {
                focusManager.clearFocus()
                currentOpenPicker()
            }
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = displayValue,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            label = { Text(label) },
            leadingIcon = {
                val tint = if (selectedCategory != null) {
                    harmonisedColor(selectedCategory.color, MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Icon(
                    painterResource(if (selectedCategory != null) R.drawable.label_fill_48px else R.drawable.block_48px),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = tint,
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (enabled && selectedId.isNotBlank()) {
                        IconButton(onClick = { onSelect("") }) {
                            Icon(
                                painterResource(R.drawable.cancel_48px),
                                contentDescription = stringResource(R.string.cd_clear),
                            )
                        }
                    }
                    Icon(
                        painterResource(R.drawable.keyboard_arrow_right_48px),
                        contentDescription = null,
                        modifier = Modifier.padding(end = 12.dp).size(24.dp),
                    )
                }
            },
            interactionSource = interactionSource,
            modifier = Modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    if (enabled && event.type == KeyEventType.KeyUp && (event.key == Key.Enter || event.key == Key.Spacebar)) {
                        currentOpenPicker()
                        true
                    } else {
                        false
                    }
                }
                .semantics {
                    role = Role.Button
                    if (enabled) {
                        onClick(label = label) {
                            currentOpenPicker()
                            true
                        }
                    }
                },
        )

        if (enabled && frequentCategories.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(frequentCategories, key = { it.id }) { category ->
                    val isSelected = category.id == selectedId
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelect(if (isSelected) "" else category.id) },
                        label = { Text(category.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = {
                            if (isSelected) {
                                Icon(
                                    painterResource(R.drawable.done_48px),
                                    contentDescription = null,
                                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                                )
                            } else {
                                Icon(
                                    painterResource(R.drawable.label_fill_48px),
                                    contentDescription = null,
                                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                                    tint = harmonisedColor(category.color, MaterialTheme.colorScheme.onSurfaceVariant),
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    if (open) {
        CategoryPickerDialog(
            title = label,
            selectedId = selectedId,
            groups = groups,
            onSelect = { chosen ->
                onSelect(chosen)
                open = false
            },
            onDismiss = { open = false },
        )
    }
}

@Composable
private fun CategoryPickerDialog(
    title: String,
    selectedId: String,
    groups: List<CategoryGroup>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val searchState = rememberTextFieldState("")
    val query = searchState.text.toString()
    val filteredGroups = remember(groups, query) { filterCategoryGroups(groups, query) }
    val uncategorizedLabel = stringResource(R.string.category_uncategorized)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { currentOnDismiss() } }
                .safeDrawingPadding()
                .imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .padding(24.dp)
                    .widthIn(min = 280.dp, max = 560.dp)
                    .heightIn(max = 640.dp)
                    .pointerInput(Unit) { detectTapGestures {} },
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(modifier = Modifier.padding(top = 24.dp, bottom = 24.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )

                    if (groups.isNotEmpty()) {
                        TextField(
                            state = searchState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 12.dp),
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = CircleShape,
                            colors = pillTextFieldColors(),
                            placeholder = { Text(stringResource(R.string.search_categories)) },
                            leadingIcon = { Icon(painterResource(R.drawable.search_48px), contentDescription = null) },
                            trailingIcon = {
                                if (searchState.text.isNotEmpty()) {
                                    IconButton(onClick = { searchState.clearText() }) {
                                        Icon(painterResource(R.drawable.close_48px), contentDescription = stringResource(R.string.cd_clear))
                                    }
                                }
                            },
                        )
                    } else {
                        Spacer(Modifier.height(12.dp))
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .selectableGroup(),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    ) {
                        if (query.isBlank()) {
                            item(key = "uncategorized") {
                                CategoryPickerRow(
                                    name = uncategorizedLabel,
                                    colorHex = null,
                                    isChild = false,
                                    isSelected = selectedId.isBlank(),
                                    position = ItemPosition.Single,
                                    onClick = { onSelect("") },
                                )
                            }
                        }

                        if (filteredGroups.isEmpty() && query.isNotBlank()) {
                            item(key = "empty") {
                                Text(
                                    stringResource(R.string.no_category_matches, query.trim()),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 20.dp),
                                )
                            }
                        } else {
                            filteredGroups.forEachIndexed { groupIndex, group ->
                                val children = group.children
                                item(key = "spacer:${group.parent.id}") {
                                    if (query.isBlank() || groupIndex > 0) Spacer(Modifier.height(8.dp))
                                }
                                item(key = group.parent.id) {
                                    CategoryPickerRow(
                                        name = group.parent.name,
                                        colorHex = group.parent.color,
                                        isChild = false,
                                        isSelected = group.parent.id == selectedId,
                                        position = if (children.isEmpty()) ItemPosition.Single else ItemPosition.Top,
                                        onClick = { onSelect(group.parent.id) },
                                    )
                                }
                                itemsIndexed(children, key = { _, child -> child.id }) { childIndex, child ->
                                    CategoryPickerRow(
                                        name = child.name,
                                        colorHex = child.color,
                                        isChild = true,
                                        isSelected = child.id == selectedId,
                                        position = positionInGroup(childIndex + 1, children.size),
                                        onClick = { onSelect(child.id) },
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CategoryPickerRow(
    name: String,
    colorHex: String?,
    isChild: Boolean,
    isSelected: Boolean,
    position: ItemPosition,
    onClick: () -> Unit,
) {
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    val topRadius by animateDpAsState(
        targetValue = when {
            isSelected -> 20.dp
            position == ItemPosition.Top || position == ItemPosition.Single -> 16.dp
            else -> 4.dp
        },
        animationSpec = spatial,
        label = "categoryRowTopRadius",
    )
    val bottomRadius by animateDpAsState(
        targetValue = when {
            isSelected -> 20.dp
            position == ItemPosition.Bottom || position == ItemPosition.Single -> 16.dp
            else -> 4.dp
        },
        animationSpec = spatial,
        label = "categoryRowBottomRadius",
    )
    val shape = RoundedCornerShape(
        topStart = topRadius,
        topEnd = topRadius,
        bottomStart = bottomRadius,
        bottomEnd = bottomRadius,
    )

    val targetContainer = when {
        isSelected -> MaterialTheme.colorScheme.secondaryContainer
        isChild -> MaterialTheme.colorScheme.surfaceContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "categoryRowBg",
    )
    val contentColor = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(containerColor)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .padding(start = if (isChild) 36.dp else 16.dp, end = 16.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painterResource(if (colorHex != null) R.drawable.label_fill_48px else R.drawable.block_48px),
            contentDescription = null,
            modifier = Modifier.size(if (isChild) 16.dp else 18.dp),
            tint = if (colorHex != null) {
                harmonisedColor(colorHex, contentColor)
            } else {
                if (isSelected) contentColor else MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Text(
            text = name,
            style = if (isChild) {
                MaterialTheme.typography.bodyMedium
            } else {
                MaterialTheme.typography.bodyLargeEmphasized
            },
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (isSelected) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .background(MaterialTheme.colorScheme.onSecondaryContainer, shape = CircleShape),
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
