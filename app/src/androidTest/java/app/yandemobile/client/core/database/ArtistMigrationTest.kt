package app.yandemobile.client.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies the artist migration against the *exported* schema files.
 *
 * The 8→9 step is purely additive, so the interesting failures are not data loss inside the
 * new tables but (a) the upgrade being blocked at all, because a mistyped index name or a
 * column declared differently from the entity fails Room's schema validation, and (b) the
 * existing tables being disturbed by a statement that was supposed to add, not touch.
 *
 * Both are covered: the migration is run with validation on, and the rows that existed in
 * v8 are read back afterwards.
 */
@RunWith(AndroidJUnit4::class)
class ArtistMigrationTest {

    private val testDb = "artist-migration-test"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        YandeDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migratesEightToNineAndKeepsExistingData() {
        // Seed a v8 database with one favourite, one download and one history row - the
        // three tables a user would notice losing.
        helper.createDatabase(testDb, 8).use { db ->
            db.execSQL(
                """
                INSERT INTO favorites
                    (postId, previewUrl, sampleUrl, jpegUrl, originalUrl, width, height,
                     rating, score, tags, fileExtension, source, md5, author, createdAt,
                     savedAt, folderId)
                VALUES
                    (42, 'pv', 'sa', 'jp', 'or', 100, 200, 's', 5, 'original artist_name',
                     'jpg', NULL, 'abc', 'uploader', 1000, 2000, 0)
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO downloads
                    (postId, collectionId, fileName, uri, previewUrl, sourceUrl, width,
                     height, savedAt, status, progress, errorMessage)
                VALUES
                    (42, 0, 'yande_42.jpg', 'content://x', 'pv', 'src', 100, 200,
                     1000, 'DONE', 100, NULL)
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO history
                    (postId, previewUrl, sampleUrl, jpegUrl, originalUrl, width, height,
                     rating, score, tags, fileExtension, source, md5, author, createdAt,
                     viewedAt)
                VALUES
                    (42, 'pv', 'sa', 'jp', 'or', 100, 200, 's', 5, 'original artist_name',
                     'jpg', NULL, 'abc', 'uploader', 1000, 3000)
                """.trimIndent()
            )
        }

        val db = helper.runMigrationsAndValidate(
            testDb,
            9,
            true,
            YandeDatabase.MIGRATION_8_9,
        )

        // --- New tables exist and are empty ---
        db.query("SELECT COUNT(*) FROM favorite_artists").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("new artist table must start empty", 0, cursor.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM artist_style_tags").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("new style-tag table must start empty", 0, cursor.getInt(0))
        }

        // --- Existing data is intact ---
        db.query("SELECT tags, folderId FROM favorites WHERE postId = 42").use { cursor ->
            assertTrue("the favourite must survive the upgrade", cursor.moveToFirst())
            assertEquals("original artist_name", cursor.getString(0))
            assertEquals(0L, cursor.getLong(1))
        }
        db.query("SELECT fileName FROM downloads WHERE postId = 42").use { cursor ->
            assertTrue("the download must survive the upgrade", cursor.moveToFirst())
            assertEquals("yande_42.jpg", cursor.getString(0))
        }
        db.query("SELECT viewedAt FROM history WHERE postId = 42").use { cursor ->
            assertTrue("the history row must survive the upgrade", cursor.moveToFirst())
            assertEquals(3000L, cursor.getLong(0))
        }
    }

    @Test
    fun theArtistNameIndexRejectsDuplicates() {
        // The uniqueness of `name` is what makes re-saving an artist a no-op instead of a
        // second card. If the migration had created a plain index rather than a unique one,
        // every insert path would silently start allowing duplicates.
        helper.createDatabase(testDb, 8).close()
        val db = helper.runMigrationsAndValidate(
            testDb,
            9,
            true,
            YandeDatabase.MIGRATION_8_9,
        )

        fun insert(name: String) {
            db.execSQL(
                """
                INSERT INTO favorite_artists
                    (name, coverPostId, coverPreviewUrl, coverSampleUrl, coverWidth,
                     coverHeight, totalWorks, savedAt)
                VALUES ('$name', NULL, '', '', 0, 0, 0, 1000)
                """.trimIndent()
            )
        }

        insert("wlop")

        val duplicateRejected = runCatching { insert("wlop") }.isFailure

        assertTrue("a second row with the same artist name must be rejected", duplicateRejected)
    }
}
