package uk.consto.buswhen.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import uk.consto.buswhen.data.model.StopPointEntity
import uk.consto.buswhen.ui.MainViewModel
import uk.consto.buswhen.ui.components.LoadVisibleStopLines
import uk.consto.buswhen.ui.components.StopRoutePills
import uk.consto.buswhen.ui.util.stopDisplayName

/** Drag ordering is persisted when the user lets go. */
@Composable
fun FavouritesScreen(
    viewModel: MainViewModel,
    onOpenStop: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val favourites = state.favouriteStops

    var ordered by remember { mutableStateOf<List<StopPointEntity>>(emptyList()) }
    LaunchedEffect(favourites) { ordered = favourites }

    val listState = rememberLazyListState()
    val reorderState =
        rememberReorderableLazyListState(listState) { from, to ->
            ordered = ordered.toMutableList().apply { add(to.index, removeAt(from.index)) }
        }

    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = "Favourite stops",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(16.dp),
        )
        if (ordered.isEmpty()) {
            Text(
                text = "No favourites yet. Open a stop on the map and tap the star to add it.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        } else {
            LoadVisibleStopLines(listState, ordered.map { it.atcoCode }, viewModel)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            ) {
                items(ordered, key = { it.atcoCode }) { stop ->
                    ReorderableItem(reorderState, key = stop.atcoCode) { isDragging ->
                        val elevation = if (isDragging) 8.dp else 0.dp
                        val handleModifier =
                            with(this) {
                                Modifier.draggableHandle(
                                    onDragStopped = {
                                        viewModel.reorderFavourites(ordered.map { it.atcoCode })
                                    },
                                )
                            }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            elevation =
                                androidx.compose.material3.CardDefaults.cardElevation(
                                    defaultElevation = elevation,
                                ),
                        ) {
                            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.DragIndicator,
                                        contentDescription = "Drag to reorder",
                                        modifier = handleModifier,
                                    )
                                    androidx.compose.material3.TextButton(
                                        onClick = { onOpenStop(stop.atcoCode) },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = stopDisplayName(stop),
                                            modifier = Modifier.fillMaxWidth(),
                                            textAlign = TextAlign.Start,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(onClick = {
                                        ordered = ordered.filterNot { it.atcoCode == stop.atcoCode }
                                        viewModel.toggleFavourite(stop.atcoCode)
                                    }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Remove favourite")
                                    }
                                }
                                StopRoutePills(
                                    state.stopLines[stop.atcoCode].orEmpty(),
                                    topPadding = (-2).dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
