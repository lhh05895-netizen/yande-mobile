package app.yandemobile.client.core.database.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * A style note the user attached to one of their saved artists.
 *
 * Personal vocabulary, not site data: "厚涂", "赛璐璐", "线条细腻" are things the user noticed
 * about an artist's work, which yande.re's tag database does not describe and must never be
 * written back to. Nothing in this table is ever sent anywhere.
 *
 * Keyed by `(artistId, name)` rather than by a surrogate id. Two identical notes on one
 * artist are a duplicate, not a second fact, so the composite primary key makes the
 * de-duplication a property of the schema instead of something every write path has to
 * remember. It also means removal needs no query first - `DELETE ... WHERE artistId = ? AND
 * name = ?` is exact.
 *
 * No Room `ForeignKey` to [FavoriteArtistEntity]: deleting an artist removes their tags in
 * the same transaction (see `FavoriteArtistDao.deleteWithTags`). A declared foreign key
 * would make Room want to rebuild tables whenever the parent schema changes, which turns
 * every future artist change into a migration of this table too.
 */
@Entity(
    tableName = "artist_style_tags",
    indices = [Index(value = ["artistId"])],
    primaryKeys = ["artistId", "name"],
)
data class ArtistStyleTagEntity(
    val artistId: Long,
    /** The note itself, stored verbatim as the user typed it. */
    val name: String,
)
