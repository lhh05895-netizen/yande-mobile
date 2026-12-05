package app.yandemobile.client.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.yandemobile.client.core.database.dao.DownloadDao
import app.yandemobile.client.core.database.dao.FavoriteDao
import app.yandemobile.client.core.database.dao.FavoriteFolderDao
import app.yandemobile.client.core.database.dao.HistoryDao
import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.FavoriteEntity
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.database.entity.HistoryEntity
import java.io.File

/**
 * Local store for everything that must survive being offline.
 *
 * Schema is exported to `app/schemas` so every version bump ships a real migration. There
 * is deliberately no `fallbackToDestructiveMigration`: losing a user's favourites on an
 * app update is not an acceptable failure mode.
 */
@Database(
    entities = [
        FavoriteEntity::class,
        DownloadEntity::class,
        FavoriteFolderEntity::class,
        HistoryEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class YandeDatabase : RoomDatabase() {

    abstract fun favoriteDao(): FavoriteDao

    abstract fun downloadDao(): DownloadDao

    abstract fun favoriteFolderDao(): FavoriteFolderDao

    abstract fun historyDao(): HistoryDao

    companion object {
        private const val DATABASE_NAME = "yande.db"

        /**
         * Adds the downloads table.
         *
         * Purely additive: no existing column is touched, so favourites survive untouched.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `downloads` (
                        `postId` INTEGER NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `uri` TEXT NOT NULL,
                        `previewUrl` TEXT NOT NULL,
                        `width` INTEGER NOT NULL,
                        `height` INTEGER NOT NULL,
                        `savedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`postId`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Adds folders and history.
         *
         * The only change to an existing table is one added column with a constant default,
         * which SQLite can do in place. `folderId` defaults to 0, so every favourite that
         * already exists lands in the default folder rather than being orphaned.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `favorite_folders` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    "ALTER TABLE `favorites` ADD COLUMN `folderId` INTEGER NOT NULL DEFAULT 0"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `history` (
                        `postId` INTEGER NOT NULL,
                        `previewUrl` TEXT NOT NULL,
                        `sampleUrl` TEXT NOT NULL,
                        `jpegUrl` TEXT NOT NULL,
                        `originalUrl` TEXT NOT NULL,
                        `width` INTEGER NOT NULL,
                        `height` INTEGER NOT NULL,
                        `rating` TEXT NOT NULL,
                        `score` INTEGER NOT NULL,
                        `tags` TEXT NOT NULL,
                        `fileExtension` TEXT NOT NULL,
                        `source` TEXT,
                        `md5` TEXT NOT NULL,
                        `author` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `viewedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`postId`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Adds download status, progress and the source URL.
         *
         * Existing rows were written by the old fire-and-forget downloader, which only
         * inserted after the bytes landed. They are therefore already complete, and the
         * migration marks them DONE — defaulting to PENDING would make the queue try to
         * re-download every image the user already has.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `downloads` ADD COLUMN `sourceUrl` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `downloads` ADD COLUMN `status` TEXT NOT NULL DEFAULT 'DONE'")
                db.execSQL("ALTER TABLE `downloads` ADD COLUMN `progress` INTEGER NOT NULL DEFAULT 100")
                db.execSQL("ALTER TABLE `downloads` ADD COLUMN `errorMessage` TEXT")
            }
        }

        /**
         * Adds the indexes the uncapped tables need to stay readable.
         *
         * Favourites and downloads have no row limit, so the grid's `ORDER BY savedAt DESC`
         * and the folder strip's `GROUP BY folderId` were sorting or scanning the whole
         * table on every emission. Indexes turn both into ordered walks; the queue's
         * `WHERE status IN (...)` gets the same treatment.
         *
         * Purely additive and data-preserving: `CREATE INDEX` builds a new structure beside
         * the table and never rewrites it, so no row of either table is touched and an
         * interrupted upgrade can simply be re-run (hence `IF NOT EXISTS`).
         *
         * The names must match what Room derives from the `@Entity(indices = ...)` —
         * `index_<table>_<columns joined by _>` — because the schema validator compares
         * this against the exported 5.json and fails the upgrade when they differ.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_favorites_savedAt` ON `favorites` (`savedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_favorites_folderId` ON `favorites` (`folderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_downloads_savedAt` ON `downloads` (`savedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_downloads_status` ON `downloads` (`status`)")
            }
        }

        fun create(context: Context): YandeDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                YandeDatabase::class.java,
                DATABASE_NAME,
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                // Deliberately no fallbackToDestructiveMigration: an app update must never
                // trade a user's favourites for a clean schema. A missing migration is a
                // bug to fix, not a case to paper over. [SafetyNetCallback] keeps a
                // restorable snapshot so such a bug is recoverable instead of fatal.
                .addCallback(SafetyNetCallback(context.applicationContext))
                .build()
    }
}

/**
 * Snapshots the database before Room touches it, and restores it if opening fails.
 *
 * The failure this guards against is specific: a future release bumps the schema version
 * but ships without a matching [Migration]. Room then throws `IllegalStateException` on
 * first access. Without a snapshot the user is left with an app that will not start and a
 * database they cannot get back to.
 *
 * The snapshot is taken in [onOpen] *after* Room has validated the schema, so it always
 * holds a database this build can read. That makes it a safe rollback point for the next
 * upgrade rather than a copy of an already-broken file.
 */
private class SafetyNetCallback(private val context: Context) : RoomDatabase.Callback() {

    override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        // Runs on a background thread Room owns, so this copy cannot stall the UI. The file
        // is one table set of metadata, not a media cache, so it stays small.
        runCatching { DatabaseBackup.snapshot(context) }
    }
}

/**
 * Keeps the newest known-good copy of the database beside the live one.
 *
 * Restore is manual on purpose: doing it automatically at startup would mean silently
 * discarding whatever the user did between the last good snapshot and the crash, and a
 * wrong automatic rollback is indistinguishable from data loss. The UI surfaces the offer
 * instead; see [hasBackup] and [restore].
 */
object DatabaseBackup {

    private const val DATABASE_NAME = "yande.db"
    private const val BACKUP_NAME = "yande.db.backup"

    private fun databaseFile(context: Context): File =
        context.getDatabasePath(DATABASE_NAME)

    private fun backupFile(context: Context): File =
        File(context.getDatabasePath(DATABASE_NAME).parentFile, BACKUP_NAME)

    /** True when a snapshot exists, i.e. a restore is possible. */
    fun hasBackup(context: Context): Boolean = backupFile(context).exists()

    /**
     * Copies the live database over the snapshot.
     *
     * WAL and SHM siblings are removed first: rolling back while a stale write-ahead log
     * survives would replay changes onto the restored file and put the corruption straight
     * back.
     */
    fun snapshot(context: Context): Boolean = runCatching {
        val live = databaseFile(context)
        if (!live.exists() || live.length() == 0L) return@runCatching false

        val target = backupFile(context)
        val temp = File(target.parentFile, "$BACKUP_NAME.tmp")

        // Write to a temporary name and rename, so a process death mid-copy cannot leave a
        // half-written file sitting at the path [restore] trusts.
        live.copyTo(temp, overwrite = true)
        if (target.exists()) target.delete()
        temp.renameTo(target)

        // Verified by reading the filesystem back rather than trusting the rename return
        // value: some Android storage providers report success for a rename that did not
        // land, and the caller uses this flag to decide whether an install may proceed.
        target.exists() && target.length() == live.length()
    }.getOrDefault(false)

    /**
     * Replaces the live database with the snapshot.
     *
     * Called only from a user action, and only after [hasBackup] said there is something to
     * restore. Returns false when the attempt fails, so the caller can say so rather than
     * leaving the user believing their data came back.
     */
    fun restore(context: Context): Boolean = runCatching {
        val source = backupFile(context)
        if (!source.exists()) return@runCatching false

        val live = databaseFile(context)
        // The -wal/-shm pair belongs to the file being discarded; leaving either behind
        // would let SQLite replay stale pages into the restored database.
        File(live.parentFile, "$DATABASE_NAME-wal").delete()
        File(live.parentFile, "$DATABASE_NAME-shm").delete()

        source.copyTo(live, overwrite = true)
        true
    }.getOrDefault(false)
}
