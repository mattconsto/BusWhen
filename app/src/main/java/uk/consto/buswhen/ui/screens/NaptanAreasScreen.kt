package uk.consto.buswhen.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import uk.consto.buswhen.data.model.AtcoAreas
import uk.consto.buswhen.ui.MainViewModel
import uk.consto.buswhen.ui.util.naturalCompare

/** Selected regions determine the next NaPTAN download size. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NaptanAreasScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val saved by viewModel.naptanAreas.collectAsState()
    var selected by remember(saved) { mutableStateOf(saved.split(',').filter { it.isNotBlank() }.toSet()) }
    var query by remember { mutableStateOf("") }

    val areas =
        remember(query, selected) {
            val q = query.trim()
            val filtered =
                if (q.isBlank()) {
                    AtcoAreas.all
                } else {
                    AtcoAreas.all.filter {
                        it.code.contains(q, ignoreCase = true) ||
                            it.name.contains(q, ignoreCase = true) ||
                            it.region.contains(q, ignoreCase = true)
                    }
                }
            filtered.sortedWith(
                compareByDescending<uk.consto.buswhen.data.model.AtcoArea> { it.code in selected }
                    .then { a, b ->
                        naturalCompare("${a.code} – ${a.name}", "${b.code} – ${b.name}")
                    },
            )
        }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Stop data regions") },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = onBack) {
                        androidx.compose.material3.Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
            )
        },
        bottomBar = {
            androidx.compose.material3.Surface(tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        if (selected.isEmpty()) return@Button
                        viewModel.setNaptanAreas(selected.sorted().joinToString(","))
                        onBack()
                    },
                    enabled = selected.isNotEmpty(),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                ) {
                    Text("Save regions (${selected.size} selected)")
                }
            }
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                placeholder = { Text("Search region name, code or area") },
                singleLine = true,
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                contentPadding =
                    androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 0.dp,
                        vertical = 12.dp,
                    ),
            ) {
                items(areas) { area ->
                    val isSelected = area.code in selected
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = if (isSelected) selected - area.code else selected + area.code
                                }
                                .padding(vertical = 4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = null,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "${area.code} – ${area.name}", style = MaterialTheme.typography.bodyMedium)
                            Text(text = area.region, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
