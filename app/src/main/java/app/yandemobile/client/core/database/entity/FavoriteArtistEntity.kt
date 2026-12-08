package app.yandemobile.client.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A locally saved artist.
 *
 * Independent of [FavoriteEntity] on purpose: favouriting a picture and following the person
 * who drew it are different intentions, and a picture can be favourited without its artist
 * being followed or vice versa. Nothing in this table is derived from the favourites table,
 * and deleting one never touches the other.
 *
 * The identity of an artist is its yande.re **artist tag name**. That is the only handle the
 * API accepts for "everything this person drew", so it is what the row is looked up by and
 * why [name] is unique - the same artist saved twice is a data bug, not a state the UI
 * should have to reconcile.
 *
 * Note this is deliberately *not* `Post.author`, which is the uploader rather than the
 * artist. See [app.yandemobile.client.core.model.Post.author].
 */
@Entity(
    tableName = "favorite_artists",
    indices = [
        Index(value = ["savedAt"]),
        // Unique: the tag name is the identity. `OnConflictStrategy.IGNORE` on insert then
        // makes a double save a no-op instead of a duplicate card.
        Index(value = ["name"], unique = true),
    ],
)
data class FavoriteArtistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The yande.re artist tag. Also the query used to list this artist's works. */
    val name: String,
    /**
     * The representative work shown as this artist's cover.
     *
     * This is the source of truth, per the requirement that the cover be recorded as an id
     * rather than as a URL: a URL alone cannot be re-resolved, re-downloaded, or linked back
     * to the post the user actually chose. Null means none chosen yet, which the card
     * renders as a "tap to choose" placeholder rather than as a broken image.
     */
    val coverPostId: Long? = null,
    /**
     * Denormalised cover data, a cache of the post [coverPostId] points at.
     *
     * Denormalised for the same reason [FavoriteEntity] stores its URLs: the card has to
     * render with no network and after the original has vanished from the feed. It is a
     * cache, not the identity - changing the cover always rewrites [coverPostId] alongside.
     *
     * All four renditions are kept, not just the two the grid needs, because the cover is
     * drawn at full width on the detail screen and has to honour the user's 列表画质
     * setting - storing only `preview` and `sample` forced it to one fixed resolution
     * regardless of that setting.
     */
    val coverPreviewUrl: String = "",
    val coverSampleUrl: String = "",
    val coverJpegUrl: String = "",
    val coverOriginalUrl: String = "",
    /**
     * Dimensions of the cover, in pixels.
     *
     * Not decoration: the staggered grid sizes each card before its image arrives, and
     * without these the column would visibly re-flow as covers load.
     */
    val coverWidth: Int = 0,
    val coverHeight: Int = 0,
    /**
     * How many posts this artist has on the site, from the artist tag's `count`.
     *
     * The site-wide figure rather than a local one: it is the authoritative answer, and it
     * does not depend on how much the user has browsed. Zero means "not known" - the UI
     * omits the line entirely rather than printing "0 张", which reads as "this artist has
     * no works" and would be wrong.
     */
    val totalWorks: Long = 0,
    /** When the artist was saved; newest first, matching the favourites grid's ordering. */
    val savedAt: Long,
    /**
     * [totalWorks] as it stood the last time the user opened this artist's works.
     *
     * The whole update-detection mechanism rests on this one column. [totalWorks] is the
     * site's live figure, re-read whenever the artist tab is opened; this is the snapshot of
     * it the user has actually seen. `totalWorks > lastSeenWorks` therefore means "works
     * have appeared since I last looked", which is exactly what the cover badge reports.
     *
     * It is advanced only by the detail screen, not by the polling check: marking seen on the
     * strength of having *queried* would clear the badge in the same breath as discovering
     * it. Zero means "never recorded", which for a row saved before this column existed is
     * treated as unknown rather than as "zero works seen" - see
     * [app.yandemobile.client.core.data.FavoriteArtist.hasUpdate].
     */
    val lastSeenWorks: Long = 0,
)
