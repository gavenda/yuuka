package dev.gavenda.yuuka.ui.categories

import androidx.compose.ui.res.painterResource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.Category
import dev.gavenda.yuuka.data.model.CategoryKind
import dev.gavenda.yuuka.domain.isHexColour
import dev.gavenda.yuuka.domain.sameName
import dev.gavenda.yuuka.ui.common.*
import org.koin.compose.viewmodel.koinViewModel
import dev.gavenda.yuuka.domain.nextColor
import androidx.compose.ui.tooling.preview.Preview

@Composable
fun CategoriesScreen(modifier: Modifier = Modifier, viewModel: CategoriesViewModel = koinViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    CategoriesScreenContent(
        state = state,
        modifier = modifier,
        onToggleShowArchived = viewModel::toggleShowArchived,
        onCreateCategory = viewModel::createCategory,
        onUpdateCategory = viewModel::updateCategory,
        onSetArchived = viewModel::setArchived,
        onDeleteCategory = viewModel::deleteCategory,
    )
}

/** The screen itself, drawn from the state it is handed — which is what lets a preview show it without a view model. */
@Composable
internal fun CategoriesScreenContent(
    state: CategoriesUiState,
    modifier: Modifier = Modifier,
    onToggleShowArchived: () -> Unit = {},
    onCreateCategory: suspend (name: String, kind: CategoryKind, color: String, parentId: String?) -> Unit = { _, _, _, _ -> },
    onUpdateCategory: suspend (id: String, name: String, kind: CategoryKind, color: String, parentId: String?) -> Unit = { _, _, _, _, _ -> },
    onSetArchived: suspend (id: String, archived: Boolean) -> Unit = { _, _ -> },
    onDeleteCategory: suspend (id: String) -> Unit = {},
) {
    val busy = rememberBusyState()
    val snackbarHostState = LocalSnackbarHostState.current

    var creatingSectionKey by rememberSaveable { mutableStateOf<String?>(null) }
    var creatingParentId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val creatingIn = creatingSectionKey?.let { key -> state.sections.firstOrNull { it.key == key } }
    val editing = editingId?.let { id -> state.categories.firstOrNull { it.id == id } }
    val pendingDelete = pendingDeleteId?.let { id -> state.categories.firstOrNull { it.id == id } }
    LaunchedEffect(state.categories) {
        if (editingId != null && state.categories.none { it.id == editingId }) editingId = null
        if (pendingDeleteId != null && state.categories.none { it.id == pendingDeleteId }) pendingDeleteId = null
    }
    // One family shows its subcategories at a time; opening another closes it, and every family starts closed.
    var expandedFamily by rememberSaveable { mutableStateOf<String?>(null) }

    val categoryRestoredMessage = stringResource(R.string.category_restored)
    val categoryArchivedMessage = stringResource(R.string.category_archived)
    val categoryDeletedMessage = stringResource(R.string.category_deleted)
    val categoryUpdatedMessage = stringResource(R.string.category_updated)
    val categoryAddedMessage = stringResource(R.string.category_added)
    val undoLabel = stringResource(R.string.action_undo)


    Scaffold(
        // The shell's own Scaffold already keeps the page clear of the system bars and the bottom bar.
        contentWindowInsets = WindowInsets(0),
        modifier = modifier,
        topBar = { ScreenTopBar(stringResource(R.string.destination_categories), actions = {}) },
        
        floatingActionButton = {
            ScreenFab(
                label = stringResource(R.string.new_category),
                icon = R.drawable.add_48px,
                onClick = { editingId = null; creatingSectionKey = state.sections.first().key; creatingParentId = null },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxWidth(),
            // Sections sit apart the way the settings groups do: a heading, then one card of rows.
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
            // Rows a hair apart, the way a settings group is drawn; the space between sections is the heading's own.
            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
        ) {
            if (state.categories.isEmpty()) {
                item {
                    EmptyState(
                        stringResource(R.string.categories_empty_title),
                        YuukaMood.Neutral,
                        description = stringResource(R.string.categories_empty_description),
                        modifier = Modifier.fillParentMaxHeight(),
                    )
                }
                return@LazyColumn
            }

            state.sections.forEachIndexed { sectionIndex, section ->
                // Drawn as the settings screen draws its groups: the heading in the accent colour, then the section's
                // rows as one segmented list. Each row is an item of its own, so the list only composes what is on show.
                item(key = "section:${section.key}") {
                    val sectionTitle = stringResource(section.titleRes)
                    // Section headings sit closer to their own group than to the preceding one (20dp above, 8dp below).
                    Column(
                        modifier = Modifier.animateItem().padding(
                            top = if (sectionIndex > 0) SectionGap else 0.dp,
                            bottom = 6.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        SettingsGroupHeader(title = "$sectionTitle (${section.families.size})")
                        Text(
                            stringResource(section.descriptionRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                }
                if (section.families.isEmpty()) {
                    item(key = "empty:${section.key}") {
                        val sectionTitle = stringResource(section.titleRes)
                        GroupedItem(position = ItemPosition.Single, modifier = Modifier.animateItem().fillMaxWidth()) {
                            Text(
                                stringResource(R.string.no_section_categories_yet, sectionTitle.lowercase()),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                    }
                }
                section.families.forEachIndexed { familyIndex, family ->
                    val familyExpanded = expandedFamily == family.parent.id
                    val lastFamily = familyIndex == section.families.lastIndex
                    item(key = family.parent.id) {
                        val archiveKey = "archive:${family.parent.id}"
                        val deleteKey = "delete:${family.parent.id}"
                        CategoryRow(
                            family.parent,
                            // The list runs on through a family's open subcategories, so its parent ends it only while they are shut.
                            position = positionInGroup(
                                first = familyIndex == 0,
                                last = lastFamily && !(familyExpanded && family.children.isNotEmpty()),
                            ),
                            modifier = Modifier.animateItem(),
                            subCount = family.children.size,
                            expanded = familyExpanded,
                            archiving = busy.isBusy(archiveKey),
                            deleting = busy.isBusy(deleteKey),
                            selected = family.parent.id == editing?.id,
                            onClick = {
                                creatingSectionKey = null
                                editingId = family.parent.id
                            },
                            // One family is open at a time; opening another closes it.
                            onToggle = { expandedFamily = if (familyExpanded) null else family.parent.id },
                            onArchive = {
                                val nextArchived = !family.parent.archived
                                busy.run(
                                    archiveKey,
                                    snackbarHostState,
                                    successMessage = if (family.parent.archived) categoryRestoredMessage else categoryArchivedMessage,
                                    actionLabel = undoLabel,
                                    onAction = {
                                        busy.run(archiveKey, snackbarHostState) { onSetArchived(family.parent.id, !nextArchived) }
                                    },
                                ) { onSetArchived(family.parent.id, nextArchived) }
                            },
                            onDelete = { pendingDeleteId = family.parent.id },
                            onAddSub = { editingId = null; creatingSectionKey = section.key; creatingParentId = family.parent.id },
                        )
                    }
                    // An open family's subcategories are rows of the list too; they come and go with the item animation.
                    if (familyExpanded) {
                        itemsIndexed(family.children, key = { _, child -> child.id }) { childIndex, child ->
                            val childArchiveKey = "archive:${child.id}"
                            val childDeleteKey = "delete:${child.id}"
                            CategoryRow(
                                child,
                                position = positionInGroup(
                                    first = false,
                                    last = lastFamily && childIndex == family.children.lastIndex,
                                ),
                                modifier = Modifier.animateItem(),
                                indent = true,
                                archiving = busy.isBusy(childArchiveKey),
                                deleting = busy.isBusy(childDeleteKey),
                                selected = child.id == editing?.id,
                                onClick = { creatingSectionKey = null; editingId = child.id },
                                onArchive = {
                                    val nextArchived = !child.archived
                                    busy.run(
                                        childArchiveKey,
                                        snackbarHostState,
                                        successMessage = if (child.archived) categoryRestoredMessage else categoryArchivedMessage,
                                        actionLabel = undoLabel,
                                        onAction = {
                                            busy.run(childArchiveKey, snackbarHostState) { onSetArchived(child.id, !nextArchived) }
                                        },
                                    ) { onSetArchived(child.id, nextArchived) }
                                },
                                onDelete = { pendingDeleteId = child.id },
                            )
                        }
                    }
                }
            }

            if (state.archivedCount > 0) {
                item(key = "archived-toggle") {
                    TextButton(onClick = onToggleShowArchived, modifier = Modifier.animateItem().padding(top = SectionGap)) {
                        Text(
                            stringResource(
                                if (state.showArchived) R.string.archived_toggle_hide else R.string.archived_toggle_show,
                                state.archivedCount,
                            ),
                        )
                    }
                }
            }
        }
    }

    val section = creatingIn
    if (section != null || editing != null) key(editing?.id, section?.key, creatingParentId) {
        val formKey = "category-form"
        val submitting = busy.isBusy(formKey)
        CategoryFormContent(
            sections = state.sections,
            initialSection = section ?: editing?.let { edit -> state.sections.firstOrNull { it.kind == edit.kind } } ?: state.sections.first(),
            parentId = if (editing != null) editing.parentId else creatingParentId,
            editing = editing,
            existing = state.categories,
            submitting = submitting,
            parentOptionsFor = { s ->
                state.categories.filter {
                    it.parentId == null && !it.archived && it.system == null && it.kind == s.kind && it.id != editing?.id
                }
            },
            nextColorFor = { s -> nextColor(state.categories.count { it.kind == s.kind }) },
            onSave = { name, kind, color, chosenParentId ->
                busy.run(
                    formKey,
                    snackbarHostState,
                    successMessage = if (editing != null) categoryUpdatedMessage else categoryAddedMessage,
                    onSuccess = { creatingSectionKey = null; creatingParentId = null; editingId = null },
                ) {
                    if (editing != null) onUpdateCategory(editing.id, name, kind, color, chosenParentId)
                    else onCreateCategory(name, kind, color, chosenParentId)
                }
            },
            onCancel = { creatingSectionKey = null; creatingParentId = null; editingId = null },
        )
    }

    pendingDelete?.let { category ->
        val deleteKey = "delete:${category.id}"
        val subCount = state.categories.count { it.parentId == category.id }
        ConfirmDeleteDialog(
            title = stringResource(R.string.delete_confirm_title, category.name),
            body = if (subCount > 0) {
                pluralStringResource(R.plurals.delete_category_with_subs_body, subCount, subCount)
            } else {
                stringResource(R.string.delete_category_body)
            },
            deleting = busy.isBusy(deleteKey),
            onConfirm = {
                busy.run(
                    deleteKey,
                    snackbarHostState,
                    successMessage = categoryDeletedMessage,
                    onSuccess = { pendingDeleteId = null },
                ) { onDeleteCategory(category.id) }
            },
            onDismiss = { pendingDeleteId = null },
        )
    }
}

/** What a section stands apart by: from the one above, and from its own heading, on top of the list's hair gap. */
private val SectionGap = 16.dp - SegmentedGap

/**
 * One row of a section's card. Pressing it edits it; a parent with subcategories opens and closes them from the
 * chevron icon button at its end. Archive and delete are on the swipe. The row paints the card's own colour,
 * which is what keeps the swipe's actions hidden behind it until it is dragged.
 */
@Composable
private fun CategoryRow(
    category: Category,
    position: ItemPosition,
    onClick: () -> Unit,
    subCount: Int = 0,
    expanded: Boolean = false,
    indent: Boolean = false,
    archiving: Boolean = false,
    deleting: Boolean = false,
    selected: Boolean = false,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    onAddSub: (() -> Unit)? = null,
    onToggle: () -> Unit = {},
) {
    // A system category is kept for investments: it has nothing to swipe for and no form to open.
    val locked = category.system != null
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "family-chevron",
    )
    val row: @Composable () -> Unit = {
        CategoryListItem(
            onClick = onClick.takeUnless { locked },
            shapes = groupedListItemShapes(position, selected),
            // Selected category uses the M3 secondaryContainer selection role; an open family steps up on neutral surfaces.
            colors = when {
                selected -> groupedListItemColors(selected = true)
                expanded || indent -> ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                else -> ListItemDefaults.colors(containerColor = groupedItemColor)
            },
            leadingContent = {
                Icon(
                    painterResource(R.drawable.label_fill_48px),
                    contentDescription = null,
                    modifier = Modifier
                        .padding(start = if (indent) 20.dp else 0.dp)
                        .size(18.dp),
                    tint = harmonisedColor(
                        category.color,
                        if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            },
            supportingContent = when {
                locked -> {
                    { Text(stringResource(R.string.category_system_hint)) }
                }
                subCount > 0 -> {
                    { Text(pluralStringResource(R.plurals.subcategories_count, subCount, subCount)) }
                }
                else -> null
            },
            trailingContent = if (subCount > 0) {
                {
                    // Narrow small tonal icon button (secondaryContainer) so row toggles don't compete with the primary FAB.
                    FilledTonalIconButton(
                        onClick = onToggle,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(IconButtonDefaults.smallContainerSize(IconButtonDefaults.IconButtonWidthOption.Narrow)),
                    ) {
                        Icon(
                            painterResource(R.drawable.expand_more_48px),
                            contentDescription = if (expanded) {
                                stringResource(R.string.cd_collapse_section, category.name)
                            } else {
                                stringResource(R.string.cd_expand_section, category.name)
                            },
                            modifier = Modifier.graphicsLayer { rotationZ = chevron },
                        )
                    }
                }
            } else {
                null
            },
            content = {
                Text(
                    if (category.archived) stringResource(R.string.name_archived, category.name) else category.name,
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
        )
    }
    if (locked) {
        Box(modifier.fillMaxWidth()) { row() }
        return
    }
    val addSubLabel = stringResource(R.string.cd_add_sub_to, category.name)
    val archiveLabel = stringResource(if (category.archived) R.string.cd_restore_item else R.string.cd_archive_item, category.name)
    val deleteLabel = stringResource(R.string.cd_delete_item, category.name)
    SwipeToRevealActions(
        modifier = modifier.fillMaxWidth(),
        accessibilityActions = buildList {
            if (onAddSub != null) add(CustomAccessibilityAction(addSubLabel) { onAddSub(); true })
            add(CustomAccessibilityAction(archiveLabel) { onArchive(); true })
            add(CustomAccessibilityAction(deleteLabel) { onDelete(); true })
        },
        actions = {
            if (onAddSub != null) ActionIconButton(
                ActionIcon.ADD,
                addSubLabel,
                onAddSub,
            )
            ActionIconButton(
                if (category.archived) ActionIcon.RESTORE else ActionIcon.ARCHIVE,
                archiveLabel,
                onArchive,
                loading = archiving,
            )
            ActionIconButton(
                ActionIcon.DELETE,
                deleteLabel,
                onDelete,
                danger = true,
                loading = deleting
            )
        },
    ) { row() }
}

/** Material's list item, pressable unless [onClick] is null — a system category, which has no form to open. */
@Composable
private fun CategoryListItem(
    onClick: (() -> Unit)?,
    shapes: ListItemShapes,
    colors: ListItemColors,
    leadingContent: @Composable () -> Unit,
    supportingContent: (@Composable () -> Unit)?,
    trailingContent: (@Composable () -> Unit)?,
    content: @Composable () -> Unit,
) {
    // A subcategory stands as tall as the parent above it, which carries a count beneath its name.
    if (onClick == null) {
        ListItem(
            modifier = Modifier.fillMaxWidth(),
            shapes = shapes,
            colors = colors,
            leadingContent = leadingContent,
            supportingContent = supportingContent,
            trailingContent = trailingContent,
            content = content,
        )
    } else {
        ListItem(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            shapes = shapes,
            colors = colors,
            leadingContent = leadingContent,
            supportingContent = supportingContent,
            trailingContent = trailingContent,
            content = content,
        )
    }
}




@Composable
private fun CategoryFormContent(
    sections: List<CategorySection>,
    initialSection: CategorySection,
    parentId: String?,
    editing: Category?,
    /** Every category there is, archived ones included: a name is unique among its siblings whatever their state. */
    existing: List<Category>,
    submitting: Boolean,
    parentOptionsFor: (CategorySection) -> List<Category>,
    nextColorFor: (CategorySection) -> String,
    onSave: (String, CategoryKind, String, String?) -> Unit,
    onCancel: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(editing?.name ?: "") }
    var selectedSectionKey by rememberSaveable { mutableStateOf(initialSection.key) }
    var selectedParentId by rememberSaveable { mutableStateOf(parentId) }
    var color by rememberSaveable { mutableStateOf(editing?.color ?: nextColorFor(initialSection)) }
    val openedName by rememberSaveable { mutableStateOf(editing?.name ?: "") }
    val openedSectionKey by rememberSaveable { mutableStateOf(initialSection.key) }
    val openedParentId by rememberSaveable { mutableStateOf(parentId) }
    val selectedSection = sections.firstOrNull { it.key == selectedSectionKey } ?: initialSection
    val hasChildren = editing != null && existing.any { it.parentId == editing.id }

    val kind = selectedSection.kind

    // A subcategory takes its parent's kind, and its name has to be unique among its siblings of that kind.
    val siblingsParentId = selectedParentId
    val effectiveKind = siblingsParentId?.let { id -> existing.firstOrNull { it.id == id }?.kind } ?: kind
    val form = rememberFormValidation()
    val nameField = form.field(
        "name",
        nameProblem(name, R.string.error_name_taken_category) { taken ->
            existing.any { it.id != editing?.id && sameName(it.name, taken) && it.kind == effectiveKind && it.parentId == siblingsParentId }
        },
    )
    val colourField = form.field("colour", if (!isHexColour(color)) stringResource(R.string.hex_colour_hint) else null)

    FullScreenDialog(
        title = stringResource(if (editing != null) R.string.edit_category else R.string.new_category),
        onDismiss = onCancel,
        onSave = {
            if (!form.valid(nameField, colourField)) {
                form.touchAll(nameField, colourField)
            } else {
                onSave(name.trim(), effectiveKind, color, selectedParentId)
            }
        },
        saveEnabled = true,
        submitting = submitting,
        // A new category's colour follows its kind until one is picked, so choosing a kind alone is not an entry to lose.
        dirty = name != openedName ||
            selectedParentId != openedParentId ||
            (editing != null && selectedSectionKey != openedSectionKey) ||
            color != (editing?.color ?: nextColorFor(selectedSection)),
    ) {
        // What kind it is leads the form, as the shape of a transaction leads its own. Top-level categories (or
        // subcategories being promoted) can switch kind; a new subcategory started from a specific parent inherits its parent's.
        if ((editing == null && parentId == null) || (editing != null && selectedParentId == null)) {
            ConnectedButtonGroup(
                options = sections.map { it.key },
                selected = selectedSection.key,
                onSelect = { key ->
                    val previous = selectedSection
                    val option = sections.first { it.key == key }
                    selectedSectionKey = option.key
                    selectedParentId = null
                    // Only advance the default colour if the user hasn't picked a custom one yet.
                    if (editing == null && color == nextColorFor(previous)) {
                        color = nextColorFor(option)
                    }
                },
                label = { key -> stringResource(sections.first { it.key == key }.titleRes) },
            )
        }

        YuukaTextField(
            value = name,
            onValueChange = { name = it },
            label = stringResource(R.string.label_name),
            singleLine = true,
            field = nameField
        )

        val parents = parentOptionsFor(selectedSection)
        if (editing == null && parentId != null) {
            val parentName = parents.firstOrNull { it.id == parentId }?.name
            Text(
                stringResource(R.string.nested_under, parentName ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
        } else if (!hasChildren && parents.isNotEmpty()) {
            val noneLabel = stringResource(R.string.parent_category_none)
            DropdownField(
                label = stringResource(R.string.label_parent_category),
                value = parents.firstOrNull { it.id == selectedParentId }?.name ?: noneLabel,
                options = listOf(SelectOption<String?>(null, noneLabel)) + parents.map { SelectOption<String?>(it.id, it.name) },
                onSelect = { selectedParentId = it },
            )
        }

        ColourField(color = color, onColorChange = { color = it }, field = colourField)

        // Only a new one: Yuuka at the foot of the form.
        if (editing == null) {
            YuukaSays(YuukaMood.Neutral, stringResource(R.string.categories_form_line), Modifier.padding(top = 8.dp))
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CategoriesScreenPreview() {
    ScreenPreview {
        CategoriesScreenContent(CategoriesUiState(categories = PreviewData.categories))
    }
}
