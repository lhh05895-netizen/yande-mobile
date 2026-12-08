package app.yandemobile.client.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import app.yandemobile.client.core.database.entity.ArtistStyleTagEntity
import app.yandemobile.client.core.database.entity.FavoriteArtistEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteArtistDao {

    /** Newest save first, matching the favourites grid. */
    @Query("SELECT * FROM favorite_artists ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<FavoriteArtistEntity>>

    /** One artist, observed; null once unfollowed. */
    @Query("SELECT * FROM favorite_artists WHERE id = :artistId")
    fun observeById(artistId: Long): Flow<FavoriteArtistEntity?>

    /** One-shot read of an artist row, for callers that act rather than render. */
    @Query("SELECT * FROM favorite_artists WHERE id = :artistId")
    suspend fun findById(artistId: Long): FavoriteArtistEntity?

    /** One-shot read of an artist's style notes, paired with [findById]. */
    @Query("SELECT * FROM artist_style_tags WHERE artistId = :artistId ORDER BY name ASC")
    suspend fun styleTagsOf(artistId: Long): List<ArtistStyleTagEntity>

    @Query("SELECT * FROM favorite_artists WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): FavoriteArtistEntity?

    /**
     * Whether this artist is already followed.
     *
     * Observed rather than read once because the detail screen's button has to flip when the
     * user follows the artist from a *different* screen and comes back.
     */
    @Query("SELECT EXISTS(SELECT 1 FROM favorite_artists WHERE name = :name)")
    fun observeIsFavorite(name: String): Flow<Boolean>

    @Query("SELECT COUNT(*) FROM favorite_artists")
    fun observeCount(): Flow<Int>

    /**
     * Saves an artist, or does nothing if that tag is already saved.
     *
     * `IGNORE` rather than `REPLACE` on purpose: `REPLACE` would delete the existing row and
     * insert a new one, which changes its generated id and silently drops every style tag
     * pointing at the old one. Re-following an already-followed artist must be a no-op.
     *
     * @return the new row id, or -1 when the name was already present.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: FavoriteArtistEntity): Long

    /**
     * Replaces the representative work.
     *
     * All seven fields move together: [coverPostId] is the identity and the rest is its
     * cache, so writing one without the others would leave a card showing one picture and
     * linking to another. All four URLs are stored because the cover is drawn at several
     * sizes - a grid tile, a full-width banner - and re-resolving them later is not
     * possible once the post has left the feed.
     */
    @Query(
        """
        UPDATE favorite_artists
        SET coverPostId = :postId, coverPreviewUrl = :preview, coverSampleUrl = :sample,
            coverJpegUrl = :jpeg, coverOriginalUrl = :original,
            coverWidth = :width, coverHeight = :height
        WHERE id = :artistId
        """
    )
    suspend fun updateCover(
        artistId: Long,
        postId: Long?,
        preview: String,
        sample: String,
        jpeg: String,
        original: String,
        width: Int,
        height: Int,
    )

    @Query("UPDATE favorite_artists SET totalWorks = :count WHERE id = :artistId")
    suspend fun updateTotalWorks(artistId: Long, count: Long)

    /**
     * Records [count] as the newest total the user has actually looked at.
     *
     * A separate statement from [updateTotalWorks] on purpose, because the two are written at
     * different moments and by different callers: the total is refreshed by the polling check,
     * while this one is advanced only when the artist's works are opened. Writing them
     * together would clear the badge the instant it was discovered.
     */
    @Query("UPDATE favorite_artists SET lastSeenWorks = :count WHERE id = :artistId")
    suspend fun updateLastSeenWorks(artistId: Long, count: Long)

    @Query("DELETE FROM favorite_artists WHERE id = :artistId")
    suspend fun deleteById(artistId: Long)

    /**
     * Unfollows an artist and drops their style notes in one transaction.
     *
     * Both statements or neither: a crash between them would leave orphaned tags that no
     * screen can reach and that would resurface if the artist were followed again.
     */
    @Transaction
    suspend fun deleteWithTags(artistId: Long) {
        deleteStyleTags(artistId)
        deleteById(artistId)
    }

    // --- Style tags ---------------------------------------------------------

    @Query("SELECT * FROM artist_style_tags WHERE artistId = :artistId ORDER BY name ASC")
    fun observeStyleTags(artistId: Long): Flow<List<ArtistStyleTagEntity>>

    /**
     * Every style tag, for the card grid.
     *
     * One query for the whole grid rather than one per card: the grid needs each artist's
     * tags at the same moment, so N queries would be N round-trips on every emission. The
     * caller groups by `artistId`.
     */
    @Query("SELECT * FROM artist_style_tags ORDER BY name ASC")
    fun observeAllStyleTags(): Flow<List<ArtistStyleTagEntity>>

    /** IGNORE: the composite key already makes a repeated note a duplicate. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addStyleTag(entity: ArtistStyleTagEntity)

    @Query("DELETE FROM artist_style_tags WHERE artistId = :artistId AND name = :name")
    suspend fun removeStyleTag(artistId: Long, name: String)

    @Query("DELETE FROM artist_style_tags WHERE artistId = :artistId")
    suspend fun deleteStyleTags(artistId: Long)
}
