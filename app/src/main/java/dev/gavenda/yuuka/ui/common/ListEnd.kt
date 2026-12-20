package dev.gavenda.yuuka.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.gavenda.yuuka.R

/**
 * The end of a scrollable ledger list (Transactions and Investment Activity): Yuuka asleep over
 * closed books so the last row reads cleanly as the end.
 */
@Composable
fun ListEnd(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp, start = 16.dp, end = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        YuukaSays(YuukaMood.Asleep, stringResource(R.string.transactions_end), width = 96.dp)
    }
}
