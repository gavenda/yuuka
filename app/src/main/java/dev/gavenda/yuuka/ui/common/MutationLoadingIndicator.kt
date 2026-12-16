package dev.gavenda.yuuka.ui.common

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Compact progress indicator sized for buttons and icon buttons while a mutation is in flight, inheriting [LocalContentColor]. */
@Composable
fun MutationLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    CircularProgressIndicator(
        modifier = modifier.size(size),
        strokeWidth = 2.dp,
        color = LocalContentColor.current,
        trackColor = Color.Transparent,
    )
}
