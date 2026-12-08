package app.yandemobile.client.feature.favorite

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.yandemobile.client.core.data.FavoriteArtist
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.ui.theme.Spacing

/**
 * The saved-artist collection, two columns.
 *
 * The same container as the picture grid, so scroll physics, overscroll and saved position
 * behave identically - a user moving between the two tabs should not feel a different list.
 * It is not, however, the same content: cards here are information first and artwork second.
 *
 * @param onArtistClick opens the artist's detail screen.
 * @param gridState the scroll state this list drives.
 *
 *   Hoisted rather than created here, for the same reason the picture grid's is: the page
 *   bar is drawn by the shell and only the screen knows which list is on top. When this
 *   composable owned its own state, the artist tab scrolled one list while the bar read
 *   (and moved) the picture grid's - so the number never changed and every page button was
 *   dead on this tab.
 */
@Composable
fun ArtistGrid(
    artists: List<FavoriteArtist>,
    onArtistClick: (FavoriteArtist) -> Unit,
    gridState: LazyStaggeredGridState,
    modifier: Modifier = Modifier,
    /** Which rendition card covers request; follows the user's 列表画质 setting. */
    gridQuality: ImageQuality = ImageQuality.SAMPLE,
) {
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        state = gridState,
        modifier = modifier
            .fillMaxSize()
            .testTag(TAG_ARTIST_GRID),
        contentPadding = PaddingValues(
            start = Spacing.sm,
            end = Spacing.sm,
            top = Spacing.xs,
            // Room for the floating bottom bar, which draws over this list rather than
            // below it. Without it the last row can never be scrolled clear of the bar.
            bottom = Spacing.lg,
        ),
        verticalItemSpacing = Spacing.sm,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        // Keyed by artist id so a cover change or a rename re-renders the one card instead
        // of rebuilding the visible window.
        items(items = artists, key = { it.id }) { artist ->
            ArtistCard(
                artist = artist,
                quality = gridQuality,
                onClick = { onArtistClick(artist) },
            )
        }
    }
}

/** Shown on the artist tab when nothing has been followed yet. */
const val EMPTY_ARTISTS_MESSAGE =
    "还没有收藏作者。\n在图片详情页有画师的作品上，点击「收藏作者」即可。"

const val TAG_ARTIST_GRID = "artist_grid"
