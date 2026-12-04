package app.leo.assistant.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.easterEggDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "leo_easter_eggs"
)

@Serializable
data class EasterEggDiscoveryRecord(
    val id: String,
    val unlockedAtEpochMs: Long,
    val triggerCount: Int = 1
)

/**
 * Persists only Easter egg IDs and timestamps—completely separate from session state or transcripts.
 */
class EasterEggProgressStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val keyRecords = stringPreferencesKey("unlocked_records_json")

    val discoveries: Flow<Map<String, EasterEggDiscoveryRecord>> =
        context.easterEggDataStore.data.map { prefs ->
            decodeRecords(prefs[keyRecords]).associateBy { it.id }
        }

    suspend fun recordDiscovery(eggId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        var newlyUnlocked = false
        context.easterEggDataStore.edit { prefs ->
            val current = decodeRecords(prefs[keyRecords]).associateBy { it.id }.toMutableMap()
            val existing = current[eggId]
            if (existing == null) {
                newlyUnlocked = true
                current[eggId] = EasterEggDiscoveryRecord(eggId, nowMs, 1)
            } else {
                current[eggId] = existing.copy(triggerCount = existing.triggerCount + 1)
            }
            prefs[keyRecords] = json.encodeToString(current.values.toList())
        }
        return newlyUnlocked
    }

    suspend fun clearAll() {
        context.easterEggDataStore.edit { it.clear() }
    }

    private fun decodeRecords(raw: String?): List<EasterEggDiscoveryRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<EasterEggDiscoveryRecord>>(raw) }
            .getOrDefault(emptyList())
    }
}
