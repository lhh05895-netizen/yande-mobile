package app.yandemobile.client.feature.gallery.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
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
 * @param onDownload quick download action, independent of opening the post.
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
    onDownload: (() -> Unit)? = null,
) {
    val context = LocalContext.current

    val ratio = if (fixedAspectRatio) {
        FIXED_CELL_RATIO
    } else {
        post.aspectRatio.coerceIn(MIN_RATIO, MAX_RATIO)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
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
        val request = remember(imageUrl) {
            ImageRequest.Builder(context)
                // Which rendition is decided by the caller from the user's grid-quality
                // setting; `preview_url` (150px) is too small for a ~500px cell.
                .data(imageUrl)
                .crossfade(true)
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
        if (isFavorite != null || downloadState != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(QUICK_ACTION_SIZE * 2),
            ) {
                if (isFavorite != null && onToggleFavorite != null) {
                    QuickAction(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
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
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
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

        Badge(
            text = post.score.toString(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
        )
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
 */
@Composable
private fun QuickAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(QUICK_ACTION_SIZE)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(onClick = onClick),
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
