package dev.gavenda.yuuka.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import dev.gavenda.yuuka.R
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class RevealAnchor { CLOSED, OPEN }

/** Provided inside [SwipeToRevealActions]' `actions` slot so invoking an action tucks the row back in. */
internal val LocalSwipeRevealClose = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Wraps a list row so its trailing [actions] stay hidden until the user swipes [content] left,
 * instead of always being visible. Swiping right, tapping the row while open, or invoking an action
 * closes it again.
 *
 * Pass [accessibilityActions] so TalkBack and Switch Access users can invoke the hidden row actions
 * directly without needing to perform a horizontal drag. While the row is closed, the hidden action
 * buttons are kept out of keyboard focus and accessibility traversal.
 *
 * [content] is measured first and its height is applied to [actions] directly (rather than via
 * `IntrinsicSize.Min` + `fillMaxHeight`), since intrinsic height doesn't reliably reflect the real
 * measured height of a row containing a weighted child, occasionally producing a much-too-tall row.
 */
@Composable
fun SwipeToRevealActions(
    modifier: Modifier = Modifier,
    accessibilityActions: List<CustomAccessibilityAction> = emptyList(),
    actions: @Composable RowScope.() -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    var actionsWidthPx by remember { mutableFloatStateOf(0f) }
    val state = remember { AnchoredDraggableState(initialValue = RevealAnchor.CLOSED) }
    val scope = rememberCoroutineScope()
    val close: () -> Unit = remember(scope, state) {
        { scope.launch { state.animateTo(RevealAnchor.CLOSED) } }
    }
    val isOpen = state.currentValue == RevealAnchor.OPEN || state.targetValue == RevealAnchor.OPEN

    LaunchedEffect(actionsWidthPx) {
        state.updateAnchors(
            DraggableAnchors {
                RevealAnchor.CLOSED at 0f
                RevealAnchor.OPEN at -actionsWidthPx
            },
        )
    }

    Layout(
        modifier = modifier,
        content = {
            CompositionLocalProvider(LocalSwipeRevealClose provides close) {
                Row(
                    modifier = Modifier
                        .layoutId("actions")
                        .onSizeChanged { actionsWidthPx = it.width.toFloat() }
                        .focusProperties { canFocus = isOpen }
                        .then(if (isOpen) Modifier else Modifier.clearAndSetSemantics {}),
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions,
                )
            }

            Box(
                modifier = Modifier
                    .layoutId("content")
                    .offset { IntOffset(x = if (state.offset.isNaN()) 0 else state.offset.roundToInt(), y = 0) }
                    .anchoredDraggable(state, Orientation.Horizontal)
                    .then(
                        if (accessibilityActions.isNotEmpty()) {
                            Modifier.semantics { customActions = accessibilityActions }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                content()

                if (isOpen) {
                    val closeActionsLabel = stringResource(R.string.cd_close_actions)
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClickLabel = closeActionsLabel,
                                onClick = close,
                            ),
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val contentPlaceable = measurables.first { it.layoutId == "content" }.measure(constraints.copy(minHeight = 0))
        val actionsPlaceable = measurables.first { it.layoutId == "actions" }.measure(
            Constraints(minHeight = contentPlaceable.height, maxHeight = contentPlaceable.height),
        )

        layout(contentPlaceable.width, contentPlaceable.height) {
            actionsPlaceable.placeRelative(contentPlaceable.width - actionsPlaceable.width, 0)
            contentPlaceable.placeRelative(0, 0)
        }
    }
}
