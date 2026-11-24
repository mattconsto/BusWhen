package info.travelwest.ui.screens

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import info.travelwest.data.model.StopPointEntity
import info.travelwest.ui.MainViewModel
import info.travelwest.ui.util.stopDisplayName

@Composable
fun FavouritesScreen(
    viewModel: MainViewModel,
    onOpenStop: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val favourites = state.favouriteStops

    var ordered by remember { mutableStateOf(favourites) }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragAccum by remember { mutableFloatStateOf(0f) }
    val rowHeightPx = with(LocalDensity.current) { 72.dp.toPx() }

    LaunchedEffect(favourites) {
        if (draggingIndex < 0) ordered = favourites
    }

    fun move(from: Int, to: Int) {
        if (to !in ordered.indices || from == to) return
        val copy = ordered.toMutableList()
        copy.add(to, copy.removeAt(from))
        ordered = copy
        dragAccum = 0f
    }

    fun commit() {
        viewModel.reorderFavourites(ordered.map { it.atcoCode })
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
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            ) {
                itemsIndexed(ordered) { index, stop: StopPointEntity ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.DragIndicator,
                                contentDescription = "Drag to reorder",
                                modifier = Modifier.pointerInput(index) {
                                    detectDragGestures(
                                        onDragStart = { draggingIndex = index; dragAccum = 0f },
                                        onDragEnd = {
                                            draggingIndex = -1
                                            dragAccum = 0f
                                            commit()
                                        },
                                        onDragCancel = {
                                            draggingIndex = -1
                                            dragAccum = 0f
                                        },
                                    ) { _, amount ->
                                        dragAccum += amount.y
                                        when {
                                            dragAccum >= rowHeightPx && index < ordered.lastIndex -> move(index, index + 1)
                                            dragAccum <= -rowHeightPx && index > 0 -> move(index, index - 1)
                                        }
                                    }
                                },
                            )
                            androidx.compose.material3.TextButton(
                                onClick = { onOpenStop(stop.atcoCode) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = stopDisplayName(stop),
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Start,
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
                    }
                }
            }
        }
    }
}
