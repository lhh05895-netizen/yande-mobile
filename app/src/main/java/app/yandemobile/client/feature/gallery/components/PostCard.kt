package app.yandemobile.client.feature.gallery.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import app.yandemobile.client.R
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post

/** Ratio for uniform grid cells; 3:4 reads as portrait without wasting width. */
private const val FIXED_CELL_RATIO = 0.75f

/**
 * Extreme panoramas and extreme skyscrapers are clamped, otherwise a single 10:1 image
 * would occupy a whole screen in the staggered layout.
 */
private const val MIN_RATIO = 0.35f
private const val MAX_RATIO = 2.5f

/** Matches the grid's default `gridSpacing`, used when a caller does not pass one. */
private const val DEFAULT_GRID_SPACING = 8

/**
 * One tile of the gallery.
 *
 * The aspect ratio comes from the API's `width`/`height` rather than the decoded bitmap, so
 * cells reserve their final size before the image arrives and the grid never jumps.
 *
 * @param fixedAspectRatio forces a uniform 3:4 cell for the fixed-column grids. Those
 *   layouts cannot absorb variable heights the way the staggered one does, so images are
 *   cropped to a constant ratio instead of stretching the row.
 * @param onLongClick optional long-press action, used by screens that offer removal.
 * @param quality which rendition to load; the caller passes the user's grid-quality setting.
 * @param isFavorite whether to draw the filled heart. Null hides the quick action entirely,
 *   which is what the favourites screen wants — there, every tile is already a favourite.
 * @param downloadState what the download shortcut should show. Null hides it.
 * @param onToggleFavorite quick favourite action, independent of opening the post.
 * @param onFavoriteLongPress long press on the heart; opens the folder picker.
 * @param onDownload quick download action, independent of opening the post.
 * @param onDownloadLongPress long press on the download button; opens the collection
 *   picker.
 */
@Composable
fun PostCard(
    post: Post,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fixedAspectRatio: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    quality: ImageQuality = ImageQuality.SAMPLE,
    isFavorite: Boolean? = null,
    downloadState: QuickDownloadState? = null,
    onToggleFavorite: (() -> Unit)? = null,
    onFavoriteLongPress: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onDownloadLongPress: (() -> Unit)? = null,
    /**
     * Gutter of the grid this tile sits in, in dp.
     *
     * Only used to work out the tile's pixel width for the image request. Passed in rather
     * than measured with BoxWithConstraints: inside a lazy staggered grid, measuring forces
     * a second layout pass per tile whose height depends on its content, and the size churn
     * that follows scrambled the grid's scroll position.
     */
    gridSpacing: Int = DEFAULT_GRID_SPACING,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current

    val ratio = if (fixedAspectRatio) {
        FIXED_CELL_RATIO
    } else {
        post.aspectRatio.coerceIn(MIN_RATIO, MAX_RATIO)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            // Clipped to the card, not merely rounded. `clip` alone shapes the background and
            // the image but does not stop a child from drawing *outside* the bounds - and the
            // quick-action column is positioned from the top-right corner, so anything that
            // pushed it upward escaped the tile and painted over the row above it. Bounding it
            // here keeps every part of the tile inside its own cell.
            .clip(RoundedCornerShape(12.dp))
            .clipToBounds()
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier.clickable(onClick = onClick)
                }
            ),
    ) {
        // `remember` on the request and the url is what keeps scrolling smooth. Building an
        // ImageRequest on every recomposition allocates a new key, so Coil treats each
        // frame as a fresh load and restarts the crossfade - which is exactly the stutter
        // a long page produces. Keyed on the two inputs that actually change.
        val imageUrl = remember(post.id, quality) { post.imageUrl(quality) }

        // The request names its target pixels, but the SIZE is not measured here.
        //
        // An earlier version wrapped this in a `BoxWithConstraints` to learn the cell's
        // width. That was wrong for a lazy staggered grid: BoxWithConstraints reports its
        // own constraints, and inside a staggered grid the height of a cell depends on the
        // height of what it contains - so reading the width forced a second measure pass
        // per tile, and on a long list the resulting size churn scrambled the grid's scroll
        // position (a downward swipe could land the user back at the top).
        //
        // Instead the size is derived from the density-scaled density-independent cell
        // width, which is what the layout already uses to place tiles. No measurement, no
        // extra pass, and the decode target is still the same number of pixels.
        val screenWidthDp = configuration.screenWidthDp
        val widthPx = remember(density, screenWidthDp, gridSpacing) {
            // Two columns, `gridSpacing` between them and the same on each side - see the
            // grid's contentPadding and horizontalArrangement.
            //
            // Only a decode target, so an inexact figure is harmless: the image is clipped
            // to the cell either way and Coil rounds the result down to a power of two
            // anyway. Being wrong here would cost a little memory, never correctness - which
            // is the whole reason this is preferred over measuring the cell.
            val cellDp = ((screenWidthDp - gridSpacing * 3) / 2).coerceAtLeast(1)
            with(density) { cellDp.dp.roundToPx() }
        }
        val heightPx = remember(widthPx, ratio) { (widthPx / ratio).toInt() }

        val request = remember(imageUrl, widthPx, heightPx) {
            ImageRequest.Builder(context)
                // Which rendition is decided by the caller from the user's grid-quality
                // setting; `preview_url` (150px) is too small for a ~500px cell.
                .data(imageUrl)
                .crossfade(true)
                // EXACT: decode for these pixels and no more. Also lets Coil pick a
                // sampled decode path instead of loading the full bitmap and scaling it.
                .size(widthPx, heightPx)
                .precision(Precision.EXACT)
                .build()
        }

        AsyncImage(
            model = request,
            contentDescription = "post ${post.id}",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )

        // Animated/video posts only have a still preview here; flag them so the tile is not
        // mistaken for a broken image.
        if (post.isVideo || post.isAnimatedImage) {
            Badge(
                text = if (post.isVideo) "VIDEO" else "GIF",
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
            )
        }

        // Quick actions sit in the top-right corner, stacked vertically so the two targets
        // never overlap each other on a narrow cell. They are drawn over the image rather
        // than in a strip below it, so the grid keeps its height.
        //
        // The column is sized to wrap, never to a fixed box. A hard `size(QUICK_ACTION_SIZE
        // * 2)` looked right but was one gap short of holding two buttons: the overflow went
        // *upward* out of the tile, and on the first row that landed in the status bar, where
        // it appeared as a fragment of a button floating above the grid.
        if (isFavorite != null || downloadState != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (isFavorite != null && onToggleFavorite != null) {
                    QuickAction(
                        onClick = onToggleFavorite,
                        onLongClick = onFavoriteLongPress,
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("card_favorite_${post.id}"),
                    ) {
                        Icon(
                            imageVector = if (isFavorite) {
                                Icons.Filled.Favorite
                            } else {
                                Icons.Filled.FavoriteBorder
                            },
                            contentDescription = if (isFavorite) "取消收藏" else "收藏",
                            tint = if (isFavorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White
                            },
                            modifier = Modifier.size(QUICK_ACTION_ICON),
                        )
                    }
                }

                if (downloadState != null && onDownload != null) {
                    QuickAction(
                        onClick = onDownload,
                        onLongClick = onDownloadLongPress,
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("card_download_${post.id}"),
                    ) {
                        when (downloadState) {
                            QuickDownloadState.IDLE -> Icon(
                                // A custom vector: material-icons-core only offers a bare
                                // chevron, which reads as "expand" next to the heart.
                                painter = painterResource(R.drawable.ic_download),
                                contentDescription = "下载",
                                tint = Color.White,
                                modifier = Modifier.size(QUICK_ACTION_ICON),
                            )

                            // A spinner in the same slot rather than a different glyph, so
                            // the button does not jump or change size while working.
                            QuickDownloadState.RUNNING -> CircularProgressIndicator(
                                modifier = Modifier.size(QUICK_ACTION_ICON),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )

                            QuickDownloadState.DONE -> Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "已下载",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(QUICK_ACTION_ICON),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** What the download shortcut shows for a post. */
enum class QuickDownloadState {
    IDLE,
    RUNNING,
    DONE,
}

/**
 * One round shortcut button.
 *
 * Deliberately 32dp: large enough to hit reliably on a ~500px-wide cell, small enough that
 * two of them plus padding do not cover a meaningful part of the artwork. The scrim behind
 * the glyph is what keeps it visible over both light and dark images.
 *
 * Tap and hold mirror the detail toolbar exactly — tap performs the action into the current
 * default, hold chooses the destination. Without this the grid's shortcuts would be the
 * only place in the app where the gesture did nothing.
 */
@Composable
private fun QuickAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(QUICK_ACTION_SIZE)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier.clickable(onClick = onClick)
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = Color.Black.copy(alpha = 0.55f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

private val QUICK_ACTION_SIZE = 32.dp
private val QUICK_ACTION_ICON = 18.dp

