package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.FavoriteArtistDao
import app.yandemobile.client.core.database.entity.ArtistStyleTagEntity
import app.yandemobile.client.core.database.entity.FavoriteArtistEntity
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * A saved artist, as the UI needs them.
 *
 * The style tags are joined onto the row here rather than fetched per card: the grid draws
 * every artist at once, and one look-up per card would mean one query per card on every
 * emission.
 */
data class FavoriteArtist(
    val id: Long,
    val name: String,
    val coverPostId: Long?,
    val coverPreviewUrl: String,
    val coverSampleUrl: String,
    val coverJpegUrl: String,
    val coverOriginalUrl: String,
    val coverWidth: Int,
    val coverHeight: Int,
    val totalWorks: Long,
    val savedAt: Long,
    /** [totalWorks] as it stood when the user last opened this artist's works. */
    val lastSeenWorks: Long = 0,
    /** Newest-first is not meaningful for a personal vocabulary; these are alphabetical. */
    val styleTags: List<String>,
) {
    /**
     * True when works have appeared since the user last looked.
     *
     * Two guards, both load-bearing:
     *
     * * `lastSeenWorks == 0` means the baseline was never recorded - a row saved before the
     *   column existed. Reporting an update there would light up every artist the user
     *   follows on the first launch after upgrading, which is noise about this app's
     *   release rather than about the artist.
     * * `totalWorks == 0` means the site count is unknown, so there is nothing to compare.
     *
     * Comparison is strictly greater: a count that *fell* (a work was deleted on the site)
     * is not an update, and must not pin a badge that can never be cleared.
     */
    val hasUpdate: Boolean
        get() = lastSeenWorks > 0 && totalWorks > lastSeenWorks
    /** Portrait vs landscape, for sizing the card before its cover loads. */
    val coverAspectRatio: Float
        get() = if (coverWidth > 0 && coverHeight > 0) {
            coverWidth.toFloat() / coverHeight
        } else {
            DEFAULT_ASPECT_RATIO
        }

    val hasCover: Boolean get() = coverPostId != null && coverPreviewUrl.isNotBlank()

    /**
     * The cover at the rendition the user's list quality asks for.
     *
     * Mirrors [app.yandemobile.client.core.model.Post.imageUrl]'s fallback chain, including
     * its blanks: a row written before the higher renditions were stored has them empty, so
     * falling back to the sample is what keeps those covers drawing.
     *
     * @return the URL, or empty when this artist has no cover at all.
     */
    fun coverUrl(quality: ImageQuality): String = when (quality) {
        ImageQuality.PREVIEW -> coverPreviewUrl.ifBlank { coverSampleUrl }
        ImageQuality.SAMPLE -> coverSampleUrl.ifBlank { coverJpegUrl.ifBlank { coverPreviewUrl } }
        ImageQuality.JPEG -> coverJpegUrl.ifBlank { coverSampleUrl.ifBlank { coverPreviewUrl } }
        ImageQuality.ORIGINAL ->
            coverOriginalUrl.ifBlank { coverJpegUrl.ifBlank { coverSampleUrl } }
    }

    private companion object {
        /** Matches `Post`'s fallback, so a coverless card sizes like an ordinary tile. */
        const val DEFAULT_ASPECT_RATIO = 0.7f
    }
}

/**
 * The user's saved artists and the notes they keep about them.
 *
 * Completely separate from [FavoriteRepository]. Following an artist and favouriting one of
 * their pictures are unrelated decisions: nothing here reads the favourites table, and
 * unfollowing an artist neither knows nor cares whether any of their work is favourited.
 */
class ArtistRepository(
    private val dao: FavoriteArtistDao,
) {

    /**
     * Every saved artist, each with its style tags attached.
     *
     * Joined in memory from two flows rather than by a Room relation: the tag table is tiny
     * and grouping it once per emission is cheaper than a `@Transaction` query that would
     * re-run the join for every row.
     *
     * **Order: artists with new works first, then newest-followed first.**
     *
     * The badge alone was not enough. With a long follow list the marked artists sat
     * wherever `savedAt` happened to put them, so finding one meant scrolling the whole grid
     * looking for a red dot - and a badge you have to hunt for is a badge that gets missed.
     * Sorting them to the top is what makes the notification actually work.
     *
     * The secondary key stays [FavoriteArtist.savedAt] descending, so within the two groups
     * the order is unchanged and stable - an update never reshuffles artists relative to each
     * other, it only lifts the whole group.
     */
    val artists: Flow<List<FavoriteArtist>> =
        combine(dao.observeAll(), dao.observeAllStyleTags()) { rows, tags ->
            val byArtist = tags.groupBy({ it.artistId }, { it.name })
            rows.map { it.toFavoriteArtist(byArtist[it.id].orEmpty()) }
                .sortedWith(ARTIST_ORDER)
        }

    /** Just the count, for the favourites screen's tab label. */
    val count: Flow<Int> = dao.observeCount()

    private companion object {
        /**
         * The artist grid's order: updated first, then newest-followed first.
         *
         * `compareByDescending` on a Boolean puts `true` before `false`, which is what lifts
         * the artists with new works to the top.
         *
         * The tie-breaker is `savedAt` descending, matching the query's own order - so within
         * either group the list is exactly what it was before, and an update arriving never
         * reorders two artists against each other, it only moves one group above the other.
         */
        val ARTIST_ORDER: Comparator<FavoriteArtist> =
            compareByDescending<FavoriteArtist> { it.hasUpdate }
                .thenByDescending { it.savedAt }
    }

    fun observeArtist(artistId: Long): Flow<FavoriteArtist?> =
        combine(dao.observeById(artistId), dao.observeStyleTags(artistId)) { row, tags ->
            row?.toFavoriteArtist(tags.map { it.name })
        }

    /**
     * One-shot read of an artist, for callers that act rather than render.
     *
     * The observed version is right for a screen, which wants to follow the row as it
     * changes. A caller that only needs the current value at a single moment - marking an
     * artist seen, for instance - should not have to start a collection and cancel it again,
     * and more importantly must not resolve against a nullable UI field that may not have
     * received its first emission yet.
     */
    suspend fun findArtist(artistId: Long): FavoriteArtist? {
        val row = dao.findById(artistId) ?: return null
        return row.toFavoriteArtist(dao.styleTagsOf(artistId).map { it.name })
    }

    /** Whether [name] is already followed; drives the detail screen's button state. */
    fun observeIsFavorite(name: String): Flow<Boolean> = dao.observeIsFavorite(name)

    /**
     * Saves [post]'s artist [name] with that post as the cover.
     *
     * Recording the post the user was looking at as the initial cover is deliberate: it is
     * the one work they have demonstrably seen, so the card is never born blank. It is only
     * a cover - the post is not added to the favourites grid.
     *
     * @param totalWorks the artist tag's site-wide count, or 0 when unknown.
     * @return the new artist's id, or null when the artist was already followed.
     */
    suspend fun follow(
        name: String,
        cover: Post?,
        totalWorks: Long,
        savedAt: Long = System.currentTimeMillis(),
    ): Long? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val id = dao.insert(
            FavoriteArtistEntity(
                name = trimmed,
                coverPostId = cover?.id,
                coverPreviewUrl = cover?.urls?.preview.orEmpty(),
                coverSampleUrl = cover?.urls?.sample.orEmpty(),
                coverJpegUrl = cover?.urls?.jpeg.orEmpty(),
                coverOriginalUrl = cover?.urls?.original.orEmpty(),
                coverWidth = cover?.width ?: 0,
                coverHeight = cover?.height ?: 0,
                totalWorks = totalWorks,
                savedAt = savedAt,
                // Following an artist is itself a look: the user is on their works right
                // now. Recording the baseline here means a freshly followed artist never
                // starts with a badge for works that were already there when it was saved.
                lastSeenWorks = totalWorks,
            )
        )
        // -1 means the unique name index refused it: already followed, nothing changed.
        return id.takeIf { it > 0 }
    }

    suspend fun unfollow(artistId: Long) = dao.deleteWithTags(artistId)

    /**
     * Replaces an artist's cover.
     *
     * Null clears it, which the card renders as "tap to choose" rather than as a broken
     * image. The caller passes a null post when the chosen work cannot be resolved any more.
     */
    suspend fun setCover(artistId: Long, post: Post?) {
        // Every rendition is written together. The cover is drawn at several sizes and the
        // screen honours the user's list-quality setting, so storing only one would pin it
        // to a fixed resolution - which is what made a full-width banner look soft.
        dao.updateCover(
            artistId = artistId,
            postId = post?.id,
            preview = post?.urls?.preview.orEmpty(),
            sample = post?.urls?.sample.orEmpty(),
            jpeg = post?.urls?.jpeg.orEmpty(),
            original = post?.urls?.original.orEmpty(),
            width = post?.width ?: 0,
            height = post?.height ?: 0,
        )
    }

    /** Fills in the site-wide count once `/tag.json` has answered for this artist. */
    suspend fun setTotalWorks(artistId: Long, count: Long) =
        dao.updateTotalWorks(artistId, count)

    /**
     * Records what the user has now seen, clearing the update badge.
     *
     * Called when this artist's works are opened, with the count actually on screen. Passing
     * [count] rather than reading `totalWorks` here means opening an artist marks exactly
     * what the screen was able to show, not whatever a concurrent refresh had just written.
     */
    suspend fun markSeen(artistId: Long, count: Long) = dao.updateLastSeenWorks(artistId, count)

    suspend fun findByName(name: String): FavoriteArtistEntity? = dao.findByName(name)

    // --- Style tags ---------------------------------------------------------

    /**
     * Adds a personal style note.
     *
     * Rejects blanks and trims surrounding space. Duplicates need no check here - the
     * composite primary key already makes a repeated note a no-op, so this is safe to call
     * on every tap.
     */
    suspend fun addStyleTag(artistId: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        dao.addStyleTag(ArtistStyleTagEntity(artistId = artistId, name = trimmed))
    }

    suspend fun removeStyleTag(artistId: Long, name: String) =
        dao.removeStyleTag(artistId, name)
}

private fun FavoriteArtistEntity.toFavoriteArtist(styleTags: List<String>) = FavoriteArtist(
    id = id,
    name = name,
    coverPostId = coverPostId,
    coverPreviewUrl = coverPreviewUrl,
    coverSampleUrl = coverSampleUrl,
    coverJpegUrl = coverJpegUrl,
    coverOriginalUrl = coverOriginalUrl,
    coverWidth = coverWidth,
    coverHeight = coverHeight,
    totalWorks = totalWorks,
    savedAt = savedAt,
    lastSeenWorks = lastSeenWorks,
    styleTags = styleTags.distinct().sorted(),
)
