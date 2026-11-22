package info.travelwest.ui.screens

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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import info.travelwest.ui.MainViewModel

@Composable
fun FavouritesScreen(
    viewModel: MainViewModel,
    onOpenStop: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val favourites = state.favouriteStops

    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = "Favourite stops",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(16.dp),
        )
        if (favourites.isEmpty()) {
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
                itemsIndexed(favourites) { index, stop ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = "${index + 1}", modifier = Modifier.padding(horizontal = 8.dp))
                            androidx.compose.material3.TextButton(
                                onClick = { onOpenStop(stop.atcoCode) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = "${stop.commonName}  ·  ${stop.atcoCode}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (index > 0) {
                                        val copy = favourites.toMutableList()
                                        val tmp = copy[index]
                                        copy[index] = copy[index - 1]
                                        copy[index - 1] = tmp
                                        viewModel.reorderFavourites(copy.map { it.atcoCode })
                                    }
                                },
                                enabled = index > 0,
                            ) {
                                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move up")
                            }
                            IconButton(
                                onClick = {
                                    if (index < favourites.lastIndex) {
                                        val copy = favourites.toMutableList()
                                        val tmp = copy[index]
                                        copy[index] = copy[index + 1]
                                        copy[index + 1] = tmp
                                        viewModel.reorderFavourites(copy.map { it.atcoCode })
                                    }
                                },
                                enabled = index < favourites.lastIndex,
                            ) {
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move down")
                            }
                            IconButton(onClick = { viewModel.toggleFavourite(stop.atcoCode) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove favourite")
                            }
                        }
                    }
                }
            }
        }
    }
}
