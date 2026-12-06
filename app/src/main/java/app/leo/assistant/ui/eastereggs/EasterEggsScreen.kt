package app.leo.assistant.ui.eastereggs

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import app.leo.assistant.eastereggs.EasterEggDefinition
import app.leo.assistant.eastereggs.EasterEggTheme
import app.leo.assistant.storage.EasterEggDiscoveryRecord
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.ui.theme.LeoControlShape
import app.leo.assistant.ui.theme.LocalLeoMetrics
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EasterEggsScreen(
    definitions: List<EasterEggDefinition>,
    unlockedRecords: Map<String, EasterEggDiscoveryRecord>,
    prefs: LeoPreferences
) {
    val metrics = LocalLeoMetrics.current
    var selectedTheme by remember { mutableStateOf<EasterEggTheme?>(null) }

    val filtered = remember(definitions, selectedTheme) {
        definitions.filter { selectedTheme == null || it.theme == selectedTheme }
    }
    val totalCount = definitions.size
    val unlockedCount = definitions.count { unlockedRecords.containsKey(it.id) }
    val progress = if (totalCount == 0) 0f else unlockedCount.toFloat() / totalCount.toFloat()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = metrics.horizontalPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(14.dp))
            Text("Easter Eggs & Spells", style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (prefs.easterEggsEnabled) {
                    "Discover functional spells, hidden combos, time secrets, and classic nods."
                } else {
                    "Easter eggs are currently toggled off in Settings -> Easter Eggs."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                shape = LeoControlShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$unlockedCount of $totalCount Discovered",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "${(progress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = selectedTheme == null,
                    onClick = { selectedTheme = null },
                    shape = LeoControlShape,
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selectedTheme == null,
                        borderColor = MaterialTheme.colorScheme.outline,
                        selectedBorderColor = MaterialTheme.colorScheme.primary
                    ),
                    label = { Text("All") }
                )
                EasterEggTheme.entries.forEach { theme ->
                    val isSel = selectedTheme == theme
                    FilterChip(
                        selected = isSel,
                        onClick = { selectedTheme = if (isSel) null else theme },
                        shape = LeoControlShape,
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSel,
                            borderColor = MaterialTheme.colorScheme.outline,
                            selectedBorderColor = MaterialTheme.colorScheme.primary
                        ),
                        label = { Text(theme.label) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }

        items(filtered, key = { it.id }) { egg ->
            val record = unlockedRecords[egg.id]
            val unlocked = record != null

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(LeoControlShape)
                    .background(
                        if (unlocked) MaterialTheme.colorScheme.surface
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                    .border(
                        1.dp,
                        if (unlocked) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outline,
                        LeoControlShape
                    )
                    .padding(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = if (unlocked) Icons.Rounded.Explore else Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = if (unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (unlocked || !egg.isSecretUntilUnlocked) egg.title else "Undiscovered Secret",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = egg.mechanic.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    if (unlocked) {
                        Text(
                            text = egg.unlockedDescription,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        val dateText = Instant.ofEpochMilli(record!!.unlockedAtEpochMs)
                            .atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Unlocked $dateText • Triggered ${record.triggerCount}×",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Text(
                            text = "Hint: ${egg.hint}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}
