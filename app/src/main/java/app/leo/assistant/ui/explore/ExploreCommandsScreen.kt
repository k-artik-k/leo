package app.leo.assistant.ui.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.leo.assistant.core.command.CommandCategory
import app.leo.assistant.core.command.CommandDefinition
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.ui.components.QuickCommandPill
import app.leo.assistant.ui.theme.LeoControlShape
import app.leo.assistant.ui.theme.LocalLeoMetrics

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExploreCommandsScreen(
    commands: List<CommandDefinition>,
    prefs: LeoPreferences,
    onRunExample: (String) -> Unit
) {
    val metrics = LocalLeoMetrics.current
    var search by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<CommandCategory?>(null) }

    val filtered = remember(commands, search, selectedCategory) {
        val q = search.trim().lowercase()
        commands.filter { def ->
            val matchesCat = selectedCategory == null || def.category == selectedCategory
            val matchesSearch = q.isEmpty() ||
                def.displayName.lowercase().contains(q) ||
                def.description.lowercase().contains(q) ||
                def.examples.any { it.lowercase().contains(q) }
            matchesCat && matchesSearch
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = metrics.horizontalPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(10.dp))
            Text("Commands", style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search commands...") },
                singleLine = true,
                shape = LeoControlShape,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    shape = LeoControlShape,
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selectedCategory == null,
                        borderColor = MaterialTheme.colorScheme.outline,
                        selectedBorderColor = MaterialTheme.colorScheme.primary
                    ),
                    label = { Text("All") }
                )
                CommandCategory.entries.forEach { cat ->
                    val isSel = selectedCategory == cat
                    FilterChip(
                        selected = isSel,
                        onClick = { selectedCategory = if (isSel) null else cat },
                        shape = LeoControlShape,
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSel,
                            borderColor = MaterialTheme.colorScheme.outline,
                            selectedBorderColor = MaterialTheme.colorScheme.primary
                        ),
                        label = { Text(cat.title) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }

        items(filtered, key = { it.id }) { def ->
            val isDisabled = def.id in prefs.disabledCommandIds
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(LeoControlShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, LeoControlShape)
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(def.displayName, style = MaterialTheme.typography.titleMedium)
                    val tag = when {
                        isDisabled -> "Disabled"
                        def.requiresInternet -> "Online"
                        else -> "Offline"
                    }
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isDisabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = def.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    def.examples.forEach { ex ->
                        QuickCommandPill(label = ex, onClick = { onRunExample(ex) })
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}
