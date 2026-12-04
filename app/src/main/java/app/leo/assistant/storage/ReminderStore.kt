package app.leo.assistant.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.reminderDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "leo_reminders"
)

@Serializable
data class ReminderRecord(
    val id: Int,
    val title: String,
    val triggerAtEpochMs: Long,
    val isExactScheduled: Boolean,
    val createdAtEpochMs: Long
)

class ReminderStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val keyReminders = stringPreferencesKey("reminders_json")

    val reminders: Flow<List<ReminderRecord>> = context.reminderDataStore.data.map { prefs ->
        decode(prefs[keyReminders]).sortedBy { it.triggerAtEpochMs }
    }

    suspend fun getAll(): List<ReminderRecord> = reminders.first()

    suspend fun upsert(record: ReminderRecord) {
        context.reminderDataStore.edit { prefs ->
            val list = decode(prefs[keyReminders]).filterNot { it.id == record.id } + record
            prefs[keyReminders] = json.encodeToString(list.sortedBy { it.triggerAtEpochMs })
        }
    }

    suspend fun remove(id: Int) {
        context.reminderDataStore.edit { prefs ->
            val list = decode(prefs[keyReminders]).filterNot { it.id == id }
            prefs[keyReminders] = json.encodeToString(list)
        }
    }

    suspend fun clearExpired(nowMs: Long = System.currentTimeMillis()) {
        context.reminderDataStore.edit { prefs ->
            val list = decode(prefs[keyReminders]).filter { it.triggerAtEpochMs > nowMs }
            prefs[keyReminders] = json.encodeToString(list)
        }
    }

    private fun decode(raw: String?): List<ReminderRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<ReminderRecord>>(raw) }
            .getOrDefault(emptyList())
    }
}
