package app.yandemobile.client.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Recently used search expressions, newest first.
 *
 * Stored as one newline-separated string rather than a Room table: the list is capped,
 * order-only, and never queried by field, so a table would add a schema version for no gain.
 *
 * Duplicates collapse onto the newest occurrence, which is what makes re-running a search
 * move it to the top instead of adding a second entry.
 */
class SearchHistoryRepository private constructor(
    private val dataStore: DataStore<Preferences>,
) {

    val observeRecent: Flow<List<String>> = dataStore.data.map { prefs ->
        prefs[KEY_RECENT]
            ?.split(SEPARATOR)
            ?.filter { it.isNotBlank() }
            .orEmpty()
    }

    suspend fun record(expression: String) {
        val normalised = expression.trim()
        if (normalised.isEmpty()) return

        dataStore.edit { prefs ->
            val current = prefs[KEY_RECENT]
                ?.split(SEPARATOR)
                ?.filter { it.isNotBlank() }
                .orEmpty()

            val updated = (listOf(normalised) + current.filter { it != normalised })
                .take(MAX_ENTRIES)

            prefs[KEY_RECENT] = updated.joinToString(SEPARATOR)
        }
    }

    suspend fun remove(expression: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_RECENT]
                ?.split(SEPARATOR)
                ?.filter { it.isNotBlank() }
                .orEmpty()

            prefs[KEY_RECENT] = current.filter { it != expression }.joinToString(SEPARATOR)
        }
    }

    suspend fun clear() {
        dataStore.edit { it.remove(KEY_RECENT) }
    }

    companion object {
        /** Enough to be useful, short enough that the list stays scannable. */
        const val MAX_ENTRIES = 20

        /** `\n` cannot appear in a tag expression, so it is a safe delimiter. */
        private const val SEPARATOR = "\n"

        private val KEY_RECENT = stringPreferencesKey("recent_searches")

        /**
         * Reuses the settings DataStore.
         *
         * Both repositories are thin views over the same preferences file, so sharing it
         * avoids a second DataStore instance, which would throw at runtime.
         */
        fun create(context: Context): SearchHistoryRepository =
            SearchHistoryRepository(SettingsRepository.dataStoreOf(context))
    }
}
