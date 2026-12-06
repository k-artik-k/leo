package app.leo.assistant.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.leo.assistant.ui.theme.LeoControlShape

enum class SettingsCategory(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val keywords: List<String>
) {
    GENERAL(
        title = "General",
        subtitle = "Name, start screen, auto-listen, auto-dismiss, confirmations, reset",
        icon = Icons.Rounded.Tune,
        keywords = listOf("name", "start screen", "auto listen", "dismiss", "timeout", "speech", "confirmation", "reset", "about")
    ),
    APPEARANCE(
        title = "Appearance",
        subtitle = "Light, Dark, AMOLED, accent color, font size, density, animations",
        icon = Icons.Rounded.Palette,
        keywords = listOf("theme", "dark", "light", "amoled", "accent", "dynamic", "font", "density", "animation", "reduced motion", "haptic", "sound", "preview")
    ),
    FLOATING_WINDOW(
        title = "Floating Window",
        subtitle = "Movable shortcut bubble, overlay permission, drag expand/collapse",
        icon = Icons.Rounded.Layers,
        keywords = listOf("floating", "bubble", "shortcut", "overlay", "snap", "drag", "expand", "collapse", "opacity", "size")
    ),
    VOICE_SPEECH(
        title = "Voice & Speech",
        subtitle = "Vosk offline ASR, Android on-device recognizer, TTS voices & Piper packs",
        icon = Icons.Rounded.RecordVoiceOver,
        keywords = listOf("voice", "speech", "vosk", "offline", "model", "mic", "test", "tts", "piper", "pitch", "speed", "volume", "pronunciation", "male", "female")
    ),
    ACTIVATION(
        title = "Activation",
        subtitle = "Default assistant role, Quick Settings tile, opt-in Hey Leo wake word",
        icon = Icons.Rounded.Bolt,
        keywords = listOf("activation", "default assistant", "role", "wake word", "hey leo", "tile", "battery", "xos")
    ),
    SEARCH_BROWSER(
        title = "Search & Browser",
        subtitle = "Search engine, installed browsers, Tor disclaimer, Google Lens fallback",
        icon = Icons.Rounded.Search,
        keywords = listOf("search", "google", "bing", "duckduckgo", "brave", "browser", "chrome", "firefox", "tor", "lens", "ocr")
    ),
    COMMANDS_SHORTCUTS(
        title = "Commands & Shortcuts",
        subtitle = "Enable/disable commands, favorite chips, custom aliases",
        icon = Icons.Rounded.Extension,
        keywords = listOf("commands", "alias", "favorite", "shortcut", "disable")
    ),
    PRIVACY_PERMISSIONS(
        title = "Privacy & Permissions",
        subtitle = "Live permission dashboard for mic, contacts, DND, overlay, exact alarms",
        icon = Icons.Rounded.PrivacyTip,
        keywords = listOf("privacy", "permission", "microphone", "contacts", "phone", "camera", "location", "notification", "dnd", "overlay", "exact alarm")
    ),
    EASTER_EGGS(
        title = "Easter Eggs",
        subtitle = "Toggle discoveries, sound effects, reset progress",
        icon = Icons.Rounded.Explore,
        keywords = listOf("easter", "spell", "harry potter", "lumos", "discovery")
    ),
    NOTIFICATIONS_REMINDERS(
        title = "Notifications & Reminders",
        subtitle = "Reminder style, sound, vibration, exact scheduling & test alert",
        icon = Icons.Rounded.Notifications,
        keywords = listOf("reminder", "notification", "vibration", "lockscreen", "exact", "test")
    ),
    PERFORMANCE_DIAGNOSTICS(
        title = "Performance & Diagnostics",
        subtitle = "Versions, offline engine health, storage usage, scrubbed report",
        icon = Icons.Rounded.Speed,
        keywords = listOf("performance", "diagnostics", "version", "storage", "cache", "export", "report", "xos", "infinix")
    )
}

@Composable
fun SettingsSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp)
    )
}

@Composable
fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(LeoControlShape)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
fun SettingsSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp, horizontal = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(valueLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = valueRange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> SettingsChipSelector(
    title: String,
    subtitle: String? = null,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp, horizontal = 4.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { opt ->
                FilterChip(
                    selected = opt == selected,
                    onClick = { onSelect(opt) },
                    shape = LeoControlShape,
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = opt == selected,
                        borderColor = MaterialTheme.colorScheme.outline,
                        selectedBorderColor = MaterialTheme.colorScheme.primary
                    ),
                    label = { Text(labelOf(opt)) }
                )
            }
        }
    }
}

@Composable
fun SettingsCategoryRow(
    category: SettingsCategory,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(LeoControlShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, LeoControlShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            category.icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(category.title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = category.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun ConfirmDangerDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
