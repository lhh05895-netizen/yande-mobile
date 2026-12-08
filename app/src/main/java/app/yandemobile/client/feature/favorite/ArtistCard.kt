package app.yandemobile.client.feature.favorite

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import app.yandemobile.client.core.data.FavoriteArtist
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.ui.theme.Spacing

/**
 * One saved artist, as a tile in the staggered grid.
 *
 * The cover is sized from the representative work's own aspect ratio, clamped, so the column
 * staggers like the picture grid does - the covers are pictures, and forcing them all to one
 * shape would waste the tall ones. The clamp is what stops the stagger becoming a layout
 * accident: an unbounded 10:1 panorama would occupy a whole screen and push every other card
 * out of sight.
 *
 * The text block below never affects the card's height differently between cards: the name
 * is one line and the tag row is one line, so two artists with equally shaped covers always
 * come out the same height.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtistCard(
    artist: FavoriteArtist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Which rendition the cover requests; follows the user's 列表画质 setting. */
    quality: ImageQuality = ImageQuality.SAMPLE,
) {
    val context = LocalContext.current
    val ratio = artist.coverAspectRatio.coerceIn(MIN_COVER_RATIO, MAX_COVER_RATIO)

    // Remembered on the url: this composable recomposes while scrolling, and a rebuilt
    // ImageRequest is a new cache key, which restarts the load and the crossfade.
    //
    // Was pinned to `preview`, which is a 150px thumbnail - drawn at roughly 340px here, it
    // was visibly soft. It now takes the same rendition the user picked for the grid below.
    val coverUrl = remember(artist.id, artist.coverPostId, quality) {
        artist.coverUrl(quality)
    }
    val request = remember(coverUrl) {
        ImageRequest.Builder(context)
            .data(coverUrl)
            .crossfade(true)
            .build()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CARD_RADIUS))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .clickable(onClick = onClick)
            .testTag(TAG_ARTIST_CARD),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (artist.hasCover) {
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(ratio),
                )
            } else {
                // A card with no cover is still a card the user can open and fix, so it
                // says what to do rather than showing a broken-image box.
                Text(
                    text = "点击设置封面",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // New-works badge. Drawn *inside* the cover box, so it is clipped with the
            // picture's rounded corners and never escapes the card.
            //
            // Anchored to the child Box rather than the outer Column on purpose: the
            // Column also contains the name and tag rows, and "top-end of the card" would
            // then mean "top-end of the whole tile" - which is the same point numerically
            // but would drift the moment the text block changed height.
            if (artist.hasUpdate) {
                NewWorksBadge(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(BADGE_INSET),
                )
            }
        }

        Column(
            modifier = Modifier.padding(
                horizontal = Spacing.sm,
                vertical = Spacing.sm,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(
                text = artist.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (artist.styleTags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    // One row only: a second row of chips would make cards unequal in
                    // height and push the count line off the bottom of the visible area.
                    maxLines = 1,
                ) {
                    artist.styleTags.take(MAX_VISIBLE_TAGS).forEach { tag ->
                        StyleTagChip(text = tag)
                    }
                    val hidden = artist.styleTags.size - MAX_VISIBLE_TAGS
                    if (hidden > 0) {
                        StyleTagChip(text = "+$hidden", muted = true)
                    }
                }
            }

            // Omitted entirely when the count is unknown (0). Printing "0 张" would read as
            // "this artist has no works", which is a claim the app cannot make.
            if (artist.totalWorks > 0) {
                Text(
                    text = "全站 ${artist.totalWorks} 张",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The red dot that says this artist has posted since the user last looked.
 *
 * A bare dot, no count. The exact number of new works is not something the user acts on -
 * the action is always "open it and see" - and a numeral here would be unreadable at this
 * size against an unpredictable photograph. The colour is a fixed red rather than a theme
 * token for the same reason: it sits on artwork, not on a themed surface, so it has to read
 * the same against a white sky and a black background.
 *
 * White ring, because a red dot on a red cover is otherwise invisible; the ring is what
 * makes it legible on any picture rather than only on dark ones.
 */
@Composable
private fun NewWorksBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(BADGE_SIZE + BADGE_RING * 2)
            .background(Color.White, CircleShape)
            .padding(BADGE_RING)
            .background(BadgeRed, CircleShape)
            .testTag(TAG_ARTIST_UPDATE_BADGE),
    )
}

/**
 * One style note.
 *
 * Small and low-contrast on purpose: these are the user's own shorthand, useful for
 * scanning a column of artists, and they must not compete with the cover or the name. Two
 * fit on one line at two columns; anything longer is dropped rather than wrapped.
 */
@Composable
fun StyleTagChip(
    text: String,
    muted: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(CHIP_RADIUS))
            .background(
                MaterialTheme.colorScheme.primary.copy(alpha = if (muted) 0.08f else 0.14f)
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.sm, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary.copy(alpha = if (muted) 0.7f else 1f),
            maxLines = 1,
        )
    }
}

/**
 * Card covers are clamped far tighter than picture tiles (`0.35..2.5`).
 *
 * A picture tile is the artwork, so an extreme shape is the point. A card carries a name and
 * a count below the cover, and letting one postcard-shaped panorama claim a whole screen
 * would break the scanability the grid exists for.
 */
private const val MIN_COVER_RATIO = 0.6f
private const val MAX_COVER_RATIO = 1.2f

/** Covers show at most two notes plus a `+N`; more than that is noise at this size. */
private const val MAX_VISIBLE_TAGS = 2

private val CARD_RADIUS = 12.dp
private val CHIP_RADIUS = 6.dp

/** Dot diameter and the white ring that keeps it visible on a dark cover. */
private val BADGE_SIZE = 10.dp
private val BADGE_RING = 2.dp
private val BADGE_INSET = 8.dp

/** Fixed red, deliberately not a theme token: see [NewWorksBadge]. */
private val BadgeRed = Color(0xFFE53935)

const val TAG_ARTIST_CARD = "artist_card"
const val TAG_ARTIST_UPDATE_BADGE = "artist_update_badge"
