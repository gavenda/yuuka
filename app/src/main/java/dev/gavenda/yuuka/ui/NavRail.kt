package dev.gavenda.yuuka.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalWideNavigationRail
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailState
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.annotation.DrawableRes
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.gavenda.yuuka.BuildConfig
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.auth.IdTokenClaims
import dev.gavenda.yuuka.domain.formatMonth
import dev.gavenda.yuuka.ui.common.CatFade
import dev.gavenda.yuuka.ui.common.CatPrint
import dev.gavenda.yuuka.ui.common.FabEntry
import dev.gavenda.yuuka.ui.common.catPattern
import dev.gavenda.yuuka.ui.common.MonthEntry
import dev.gavenda.yuuka.ui.common.RailSlot
import dev.gavenda.yuuka.ui.common.UserAvatar
import dev.gavenda.yuuka.ui.theme.ShapeXl

/** The gap Material's wide rail leaves between its header and its items (`HeaderSpaceMinimum`, which is not public). */
private val RAIL_HEADER_GAP = 40.dp

/** The strip of the print behind the open rail's name: how far above the mark it starts, and how wide it runs. */
private val RAIL_PRINT_RISE = 64.dp
private val RAIL_PRINT_WIDTH = 220.dp

/**
 * The navigation rail of a wide window, mirroring `NavRail.vue`: slim it shows the daily destinations
 * and the hide-amounts switch under a menu button; open, the same items gain their labels and a "More"
 * group (Budget, Categories, Tags, Subscriptions, Save the Change, Settings, Sign out) and the signed-in
 * account appear. A month-scoped screen's month button follows the hide-amounts switch, as it does in a
 * phone's bar.
 *
 * [docked] decides how it opens. Docked, it is a plain rail that pushes the page aside; otherwise it
 * is a modal rail that floats over the page behind a scrim, and closes again once a choice is made —
 * a floating rail is in the way once it has done its job.
 *
 * The items are one scrolling column rather than direct children of the rail, which lays out its
 * children without scrolling: on a short window the open rail would otherwise run off the bottom.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YuukaNavRail(
    docked: Boolean,
    state: WideNavigationRailState,
    currentRoute: NavKey?,
    claims: IdTokenClaims?,
    amountsHidden: Boolean,
    fabSlot: RailSlot<FabEntry>,
    monthSlot: RailSlot<MonthEntry>,
    onExpandedChange: (Boolean) -> Unit,
    onNavigate: (Route) -> Unit,
    onToggleAmounts: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val expanded = state.targetValue == WideNavigationRailValue.Expanded
    val afterChoice = { if (!docked && expanded) onExpandedChange(false) }
    val activeSecondary = remember(currentRoute) {
        NAV_GROUPS.asSequence().flatMap { it.items }.firstOrNull { it.isCurrent(currentRoute) }
            ?: DetailDestination.SETTINGS.takeIf { it.isCurrent(currentRoute) }?.let {
                NavItem(it.route, it.labelRes, it.icon, it.iconSelected, it::isCurrent)
            }
    }
    val lastPinned = remember { arrayOfNulls<NavItem>(1) }
    if (activeSecondary != null) lastPinned[0] = activeSecondary

    val header: @Composable () -> Unit = {
        val printAlpha by animateFloatAsState(
            targetValue = if (expanded) 1f else 0f,
            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
            label = "railPrint",
        )
        Column {
            // The app's mark, in either state, with its name and version beside it once the rail is open. It
            // is a mark rather than a control — no click, and never the menu button beneath it — so nothing
            // announces it or mistakes it for one.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    // Only in the open rail: a strip of the print behind the name, from the rail's top edge down
                    // to the menu button and thinning out towards the page.
                    .catPattern(CatPrint.Small, CatFade.Trailing, alpha = printAlpha) {
                        Rect(0f, -RAIL_PRINT_RISE.toPx(), RAIL_PRINT_WIDTH.toPx(), size.height)
                    }
                    .padding(start = 28.dp, bottom = 12.dp)
                    .clearAndSetSemantics {},
            ) {
                Image(
                    painter = painterResource(R.drawable.yuuka_logo),
                    contentDescription = null,
                    modifier = Modifier.size(40.dp).clip(CircleShape),
                )
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + shrinkHorizontally(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(start = 12.dp, end = 16.dp),
                    ) {
                        Text(
                            stringResource(R.string.brand_name),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            modifier = Modifier.alignByBaseline(),
                        )
                        Text(
                            "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }
                }
            }
            IconButton(modifier = Modifier.padding(start = 24.dp), onClick = { onExpandedChange(!expanded) }) {
                Icon(
                    painterResource(if (expanded) R.drawable.menu_open_48px else R.drawable.menu_48px),
                    contentDescription = stringResource(if (expanded) R.string.cd_collapse_navigation else R.string.cd_expand_navigation),
                )
            }
            RailFab(slot = fabSlot, railExpanded = expanded, afterRun = afterChoice)
        }
    }

    val items: @Composable () -> Unit = {
        // The rail spaces its children apart while slim and packs them once open; do the same by hand.
        val spacing by animateDpAsState(
            targetValue = if (expanded) 0.dp else 4.dp,
            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            label = "railItemSpacing",
        )

        // The rail measures its content to the space under the header, then places it a header gap lower
        // still, so without the gap taken back here the foot would sit under the rail's bottom edge.
        Column(modifier = Modifier.fillMaxHeight().padding(bottom = RAIL_HEADER_GAP)) {
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing),
            ) {
                RAIL_DESTINATIONS.forEach { destination ->
                    RailItem(
                        label = stringResource(destination.labelRes),
                        icon = if (destination.isCurrent(currentRoute)) destination.iconSelected else destination.icon,
                        selected = destination.isCurrent(currentRoute),
                        expanded = expanded,
                        onClick = {
                            onNavigate(destination.route)
                            afterChoice()
                        },
                    )
                }

                // When collapsed on a non-daily destination (Overview, Budget, Settings, etc.), pin it
                // below a subtle divider so the slim rail still shows where the user is without adding a top bar.
                AnimatedVisibility(
                    visible = !expanded && activeSecondary != null,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                    exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    val pinned = lastPinned[0] ?: return@AnimatedVisibility
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
                        RailItem(
                            label = stringResource(pinned.labelRes),
                            icon = pinned.iconSelected,
                            selected = true,
                            expanded = false,
                            onClick = {
                                onNavigate(pinned.route)
                                afterChoice()
                            },
                        )
                    }
                }

                // Everything past the daily destinations lives behind the menu, under the headings of NAV_GROUPS.
                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                    exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    Column {
                        NAV_GROUPS.forEach { group ->
                            Text(
                                stringResource(group.labelRes),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 32.dp, top = 16.dp, bottom = 8.dp),
                            )
                            group.items.forEach { item ->
                                val selected = item.isCurrent(currentRoute)
                                RailItem(
                                    label = stringResource(item.labelRes),
                                    icon = if (selected) item.iconSelected else item.icon,
                                    selected = selected,
                                    expanded = true,
                                    onClick = {
                                        onNavigate(item.route)
                                        afterChoice()
                                    },
                                )
                            }
                        }
                        // Settings and Sign out are about the app rather than the money, so they take no heading.
                        val settings = DetailDestination.SETTINGS
                        val settingsSelected = settings.isCurrent(currentRoute)
                        Spacer(Modifier.height(16.dp))
                        RailItem(
                            label = stringResource(settings.labelRes),
                            icon = if (settingsSelected) settings.iconSelected else settings.icon,
                            selected = settingsSelected,
                            expanded = true,
                            onClick = {
                                onNavigate(settings.route)
                                afterChoice()
                            },
                        )
                        RailItem(
                            label = stringResource(R.string.action_sign_out),
                            icon = R.drawable.logout_48px,
                            selected = false,
                            expanded = true,
                            onClick = {
                                afterChoice()
                                onSignOut()
                            },
                        )
                    }
                }

            }

            // The foot stays at the bottom of the rail however far the destinations above scroll. The display
            // switch is in reach in both states: a phone keeps it in its top bar, but a wide window has none.
            Column(verticalArrangement = Arrangement.spacedBy(spacing), modifier = Modifier.padding(vertical = 16.dp)) {
                // Not on a screen that shows no amount, where there is nothing for it to mask.
                if (currentRoute !in AMOUNT_FREE_ROUTES) {
                    RailItem(
                        label = stringResource(if (amountsHidden) R.string.cd_show_amounts else R.string.cd_hide_amounts),
                        icon = if (amountsHidden) R.drawable.money_off_48px else R.drawable.attach_money_48px,
                        selected = false,
                        expanded = expanded,
                        onClick = onToggleAmounts,
                        labelWhenSlim = false,
                    )
                }

                // On a month-scoped screen, the button that opens its month picker, which a phone keeps in the bar
                // after the switch above. Open, it is labelled with the month on show.
                monthSlot.value?.let { entry ->
                    val month = formatMonth(entry.month)
                    RailItem(
                        label = month,
                        icon = R.drawable.calendar_month_48px,
                        selected = false,
                        expanded = expanded,
                        onClick = {
                            afterChoice()
                            entry.onPick()
                        },
                        labelWhenSlim = false,
                        slimDescription = stringResource(R.string.cd_pick_month, month),
                    )
                }

                // Only in the open rail, which grows out of nothing rather than appearing.
                AnimatedVisibility(
                    visible = expanded && claims != null,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                    exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    Card(
                        modifier = Modifier.padding(vertical = 16.dp, horizontal = 24.dp),
                        shape = MaterialTheme.shapes.extraLarge,
                    ) {
                        AccountSummary(
                            claims = claims,
                            fallbackName = stringResource(R.string.brand_name),
                            modifier = Modifier
                                .widthIn(max = 220.dp)
                                .catPattern(CatPrint.Small, CatFade.None)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }

                }
            }
        }
    }

    if (docked) {
        WideNavigationRail(modifier = modifier, state = state, header = header, content = items)
    } else {
        ModalWideNavigationRail(modifier = modifier, state = state, header = header, content = items)
    }
}

/**
 * The screen's leading action, under the menu button as Material places it: an icon FAB while the rail is
 * slim, an extended one when open. Its slot opens when a screen brings a button and closes when the last
 * one goes, sliding the destinations with it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RailFab(slot: RailSlot<FabEntry>, railExpanded: Boolean, afterRun: () -> Unit) {
    val entry = slot.value
    // The slot animates shut after the entry is gone, so remember what it last held to draw while it does.
    val lastShown = remember { arrayOfNulls<FabEntry>(1) }
    if (entry != null) lastShown[0] = entry

    AnimatedVisibility(
        visible = entry != null,
        enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
        exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
    ) {
        val shown = lastShown[0] ?: return@AnimatedVisibility
        ExtendedFloatingActionButton(
            onClick = {
                shown.onClick()
                afterRun()
            },
            expanded = railExpanded,
            elevation = FloatingActionButtonDefaults.loweredElevation(),
            icon = { Icon(painterResource(shown.icon), contentDescription = if (railExpanded) null else shown.label) },
            text = { Text(shown.label) },
            modifier = Modifier.padding(start = 20.dp, top = 12.dp, end = 8.dp, bottom = 8.dp),
        )
    }
}

@Composable
private fun RailItem(
    label: String,
    @DrawableRes icon: Int,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    /** A slim rail labels its items under the icon; an action too wordy for that goes bare, its label said only to accessibility. */
    labelWhenSlim: Boolean = true,
    /** What a bare item says of itself, where its label alone would not say what pressing it does. */
    slimDescription: String = label,
) {
    val labelled = expanded || labelWhenSlim
    WideNavigationRailItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(painterResource(icon), contentDescription = if (labelled) null else slimDescription) },
        label = if (labelled) ({ Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }) else null,
        railExpanded = expanded,
    )
}

/**
 * Who is signed in: the avatar, their name and — only when the name isn't already standing in for it —
 * their email. Shared by the phone's drawer header and the open rail, in place of a Profile screen.
 */
@Composable
fun AccountSummary(claims: IdTokenClaims?, fallbackName: String, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier,
    ) {
        UserAvatar(name = claims?.name ?: claims?.email, pictureUrl = claims?.picture, size = 40)
        Column {
            Text(
                claims?.name ?: claims?.email ?: fallbackName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (claims?.name != null && claims.email != null) {
                Text(
                    claims.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
