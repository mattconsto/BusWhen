package uk.consto.buswhen.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One number per route serving a stop, in natural order. Pills look the same everywhere;
 * they are only tappable where the caller supports filtering.
 */
@Composable
fun StopRoutePills(
    lines: List<String>,
    modifier: Modifier = Modifier,
    selected: Set<String> = emptySet(),
    onClick: ((String) -> Unit)? = null,
    startPadding: Dp = 0.dp,
    topPadding: Dp = 0.dp,
) {
    if (lines.isEmpty()) return
    Row(
        modifier =
            modifier
                .padding(start = startPadding)
                .offset(y = topPadding)
                .horizontalScroll(rememberScrollState()),
    ) {
        lines.forEach { line ->
            if (onClick != null) {
                FilterChip(
                    selected = line in selected,
                    onClick = { onClick(line) },
                    label = { Text(line, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.padding(end = 4.dp),
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.padding(end = 4.dp),
                ) {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}
