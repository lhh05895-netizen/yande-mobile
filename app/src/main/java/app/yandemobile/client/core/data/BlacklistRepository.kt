package app.yandemobile.client.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.yandemobile.client.core.model.Post
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Tags the user never wants to see.
 *
 * Stored in the settings DataStore rather than a Room table: the list is a short,
 * order-independent set of strings with no fields, so a table would add a schema version for
 * nothing.
 *
 * Two mechanisms cooperate:
 * * **Server side** — blocked tags are appended to every request as `-tag`, which is the
 *   only way to keep them out of *paged* results. Without it, a page of 40 could filter down
 *   to 5 and the user would scroll through pages to fill one screen.
 * * **Client side** — [applyTo] also filters the response, because some endpoints
 *   (`popular_by_*`) ignore every query parameter. The server handles the volume case; the
 *   client guarantees correctness.
 */
class BlacklistRepository(private val dataStore: DataStore<Preferences>) {

    /** Normalised, de-duplicated, sorted so the settings list does not reorder itself. */
    val observeBlocked: Flow<List<String>> = dataStore.data.map { prefs ->
        prefs[KEY_BLOCKED]
            ?.split(SEPARATOR)
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?.sorted()
            .orEmpty()
    }

    suspend fun add(tag: String) {
        val normalised = normalise(tag) ?: return
        dataStore.edit { prefs ->
            val current = prefs[KEY_BLOCKED]
                ?.split(SEPARATOR)
                ?.filter { it.isNotBlank() }
                .orEmpty()

            if (current.contains(normalised)) return@edit
            prefs[KEY_BLOCKED] = (current + normalised).joinToString(SEPARATOR)
        }
    }

    suspend fun remove(tag: String) {
        val normalised = normalise(tag) ?: return
        dataStore.edit { prefs ->
            val current = prefs[KEY_BLOCKED]
                ?.split(SEPARATOR)
                ?.filter { it.isNotBlank() }
                .orEmpty()

            prefs[KEY_BLOCKED] = current.filter { it != normalised }.joinToString(SEPARATOR)
        }
    }

    suspend fun clear() {
        dataStore.edit { it.remove(KEY_BLOCKED) }
    }

    companion object {
        /** `\n` cannot appear in a tag, so it is a safe delimiter. */
        private const val SEPARATOR = "\n"

        private val KEY_BLOCKED = stringPreferencesKey("blocked_tags")

        /**
         * The `tags` fragment that excludes every blocked tag.
         *
         * Empty when nothing is blocked, so callers can concatenate unconditionally.
         */
        fun negativeExpression(blocked: List<String>): String =
            blocked.joinToString(" ") { "-$it" }

        /**
         * Drops posts carrying any blocked tag.
         *
         * Used for endpoints that ignore server-side filtering. An empty blacklist is a
         * no-op, so this is safe to call on every response.
         */
        fun applyTo(posts: List<Post>, blocked: List<String>): List<Post> {
            if (blocked.isEmpty()) return posts
            val blockedSet = blocked.toSet()
            return posts.filterNot { post -> post.tags.any { it in blockedSet } }
        }

        /**
         * A blocked entry is always a bare tag.
         *
         * A leading `-` or a `rating:` operator would be reinterpreted by the server as a
         * different query, which would silently change the whole feed rather than hide one
         * thing.
         */
        private fun normalise(tag: String): String? {
            val trimmed = tag.trim().lowercase()
            if (trimmed.isEmpty()) return null
            if (trimmed.startsWith("-")) return null
            if (trimmed.contains(':') || trimmed.contains(' ')) return null
            return trimmed
        }

        /**
         * Builds the repository.
         *
         * Shares the settings DataStore: two DataStore instances over the same file throw at
         * runtime.
         */
        fun create(context: Context): BlacklistRepository =
            BlacklistRepository(SettingsRepository.dataStoreOf(context))
    }
}
