package uk.consto.buswhen.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import uk.consto.buswhen.ui.MainViewModel

/** Requests line numbers for the rows on screen plus a little overscan, never the whole list. */
@Composable
fun LoadVisibleStopLines(
    listState: LazyListState,
    codes: List<String>,
    viewModel: MainViewModel,
    visibleCount: Int = 10,
    overscan: Int = 3,
) {
    val window by remember(codes) {
        derivedStateOf {
            val first = listState.firstVisibleItemIndex
            val start = (first - overscan).coerceAtLeast(0)
            val end = (first + visibleCount + overscan).coerceAtMost(codes.lastIndex)
            (start..end).mapNotNull { codes.getOrNull(it) }.joinToString(",")
        }
    }
    LaunchedEffect(window) {
        viewModel.ensureStopLines(window.split(',').filter { it.isNotEmpty() })
    }
}
