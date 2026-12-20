package dev.gavenda.yuuka.ui.common

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.gavenda.yuuka.R

/** Compact progress indicator sized for buttons and icon buttons while a mutation is in flight, inheriting [LocalContentColor]. */
@Composable
fun MutationLoadingIndicator(modifier: Modifier = Modifier) {
    val label = stringResource(R.string.loading_ellipsis)
    CircularProgressIndicator(
        modifier = modifier
            .size(18.dp)
            .semantics { contentDescription = label },
        strokeWidth = 2.dp,
        color = LocalContentColor.current,
        trackColor = Color.Transparent,
    )
}
