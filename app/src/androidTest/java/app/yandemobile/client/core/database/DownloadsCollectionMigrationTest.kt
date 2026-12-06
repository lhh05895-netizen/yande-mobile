package app.yandemobile.client.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies the download migrations against the *exported* schema files rather than a
 * hand-written approximation of the old tables.
 *
 * Both migrations rebuild `downloads` to change its primary key, which means data can be
 * lost in three different ways if they are wrong: the copy can drop rows, the column order
 * can be mismatched, or the recreated indexes can fail to match what Room expects and make
 * the database refuse to open. Each is covered below.
 */
@RunWith(AndroidJUnit4::class)
class DownloadsCollectionMigrationTest {

    private val testDb = "migration-test"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        YandeDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migratesFiveToSix() {
        // Seed a v5 database with two finished downloads and one that was mid-flight.
        helper.createDatabase(testDb, 5).use { db ->
            db.execSQL(
                """
                INSERT INTO downloads
                    (postId, fileName, uri, previewUrl, sourceUrl, width, height,
                     savedAt, status, progress, errorMessage)
                VALUES
                    (1, 'yande_1.jpg', 'content://a', 'p1', 's1', 100, 200, 1000, 'DONE', 100, NULL)
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO downloads
                    (postId, fileName, uri, previewUrl, sourceUrl, width, height,
                     savedAt, status, progress, errorMessage)
                VALUES
                    (2, 'yande_2.png', 'content://b', 'p2', 's2', 300, 400, 2000, 'DONE', 100, NULL)
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO downloads
                    (postId, fileName, uri, previewUrl, sourceUrl, width, height,
                     savedAt, status, progress, errorMessage)
                VALUES
                    (3, 'yande_3.jpg', '', 'p3', 's3', 500, 600, 3000, 'PENDING', 40, NULL)
                """.trimIndent()
            )
        }

        val db = helper.runMigrationsAndValidate(
            testDb,
            6,
            true,
            YandeDatabase.MIGRATION_5_6,
        )

        db.query("SELECT COUNT(*) FROM downloads").use { cursor ->
            cursor.moveToFirst()
            assertEquals("row count must be preserved", 3, cursor.getInt(0))
        }

        db.query("SELECT COUNT(*) FROM downloads WHERE collectionId = 0").use { cursor ->
            cursor.moveToFirst()
            assertEquals("all rows default to collection 0", 3, cursor.getInt(0))
        }

        // The URIs are what let a row still open its file; a mismatched column order in the
        // INSERT ... SELECT would show up here rather than as a count difference.
        db.query("SELECT uri FROM downloads WHERE postId = 2").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("content://b", cursor.getString(0))
        }

        db.query("SELECT status, progress FROM downloads WHERE postId = 3").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("PENDING", cursor.getString(0))
            assertEquals("progress is preserved for retryable rows", 40, cursor.getInt(1))
        }

        db.execSQL(
            "INSERT INTO download_collections (name, storageName, createdAt) " +
                "VALUES ('壁纸', '壁纸', 1)"
        )
        db.query("SELECT COUNT(*) FROM download_collections").use { cursor ->
            cursor.moveToFirst()
            assertEquals(1, cursor.getInt(0))
        }
    }

    @Test
    fun migratesSixToSevenNarrowingTheKey() {
        helper.createDatabase(testDb, 5).close()

        // Walk to 6 first, then seed a post that exists in two collections.
        val db = helper.runMigrationsAndValidate(
            testDb,
            6,
            true,
            YandeDatabase.MIGRATION_5_6,
        )

        db.execSQL(
            "INSERT INTO download_collections (id, name, storageName, createdAt) " +
                "VALUES (7, '壁纸', '壁纸', 1)"
        )
        // Same post, two collections: one finished, one queued, different timestamps.
        db.execSQL(
            """
            INSERT INTO downloads
                (postId, collectionId, fileName, uri, previewUrl, sourceUrl, width, height,
                 savedAt, status, progress, errorMessage)
            VALUES
                (42, 0, 'yande_42.jpg', 'content://done', 'p', 's', 1, 1, 100, 'DONE', 100, NULL),
                (42, 7, 'yande_42.jpg', '', 'p', 's', 1, 1, 200, 'PENDING', 0, NULL)
            """.trimIndent()
        )
        db.close()

        val migrated = helper.runMigrationsAndValidate(
            testDb,
            7,
            true,
            YandeDatabase.MIGRATION_6_7,
        )

        // The duplicate collapsed to one row...
        migrated.query("SELECT COUNT(*) FROM downloads WHERE postId = 42").use { cursor ->
            cursor.moveToFirst()
            assertEquals("a post must end up on exactly one row", 1, cursor.getInt(0))
        }

        // ...and it is the finished one, not the queued duplicate. Keeping the wrong row
        // would throw away the path to a file that is already on disk.
        migrated.query("SELECT status, uri, collectionId FROM downloads WHERE postId = 42")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("DONE", cursor.getString(0))
                assertEquals("content://done", cursor.getString(1))
                assertEquals(0L, cursor.getLong(2))
            }
    }

    @Test
    fun postIdIsUniqueAfterSixToSeven() {
        helper.createDatabase(testDb, 5).close()

        val db = helper.runMigrationsAndValidate(
            testDb,
            7,
            true,
            YandeDatabase.MIGRATION_5_6,
            YandeDatabase.MIGRATION_6_7,
        )

        db.execSQL(
            "INSERT INTO download_collections (id, name, storageName, createdAt) " +
                "VALUES (7, '壁纸', '壁纸', 1)"
        )
        insertRow(db, postId = 99, collectionId = 0)

        // REPLACE on the same post must overwrite rather than add a second row, which is
        // what makes "download once" enforceable at the storage level.
        db.execSQL(
            """
            INSERT OR REPLACE INTO downloads
                (postId, collectionId, fileName, uri, previewUrl, sourceUrl, width, height,
                 savedAt, status, progress, errorMessage)
            VALUES
                (99, 7, 'yande_99.jpg', '', 'p', 's', 1, 1, 2, 'PENDING', 0, NULL)
            """.trimIndent()
        )

        db.query("SELECT COUNT(*) FROM downloads WHERE postId = 99").use { cursor ->
            cursor.moveToFirst()
            assertEquals(1, cursor.getInt(0))
        }
        db.query("SELECT collectionId FROM downloads WHERE postId = 99").use { cursor ->
            cursor.moveToFirst()
            assertEquals("the replacement's collection wins", 7L, cursor.getLong(0))
        }
    }

    private fun insertRow(db: SupportSQLiteDatabase, postId: Long, collectionId: Long) {
        db.execSQL(
            """
            INSERT INTO downloads
                (postId, collectionId, fileName, uri, previewUrl, sourceUrl, width, height,
                 savedAt, status, progress, errorMessage)
            VALUES
                ($postId, $collectionId, 'yande_$postId.jpg', '', 'p', 's', 1, 1, 1, 'PENDING', 0, NULL)
            """.trimIndent()
        )
    }
}
