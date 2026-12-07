package app.yandemobile.client.feature.favorite

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.yandemobile.client.ui.theme.Spacing

/**
 * A segmented switch: a rounded track holding one filled segment per option.
 *
 * Shared by the favourites screen (pictures versus artists) and the downloads screen
 * (all / done / in progress / failed), so the two screens' navigation looks like the same
 * control doing the same job. Previously the downloads screen used Material's `TabRow`
 * with an underline indicator while favourites used this pill; both switch which list is
 * shown, so drawing them differently was decoration rather than meaning.
 *
 * A segmented control rather than a TabRow for a specific reason: a TabRow spreads its
 * labels to the screen edges and draws a full-width indicator, which reads as *page*
 * navigation. These switches are filters - the lists are siblings, none is a page of
 * another - and a contained track says that.
 *
 * @param options one entry per segment, in display order.
 */
@Composable
fun <T> SegmentedBar(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    /** Per-option count, or null to draw the label alone. Zero is drawn, not hidden. */
    count: ((T) -> Int)? = null,
    testTag: ((T) -> String)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
            // The track: a subtle inset holding every segment, so the control reads as
            // one thing with a moving selection rather than a row of loose buttons.
            .clip(RoundedCornerShape(SEGMENT_RADIUS))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(SEGMENT_PADDING),
        horizontalArrangement = Arrangement.spacedBy(SEGMENT_PADDING),
    ) {
        options.forEach { option ->
            SegmentedOption(
                label = label(option),
                count = count?.invoke(option),
                selected = option == selected,
                onClick = { onSelect(option) },
                modifier = Modifier
                    .weight(1f)
                    .then(
                        testTag?.let { Modifier.testTag(it(option)) } ?: Modifier
                    ),
            )
        }
    }
}

@Composable
private fun SegmentedOption(
    label: String,
    count: Int?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The selected segment fills with the accent while the unselected ones sit on the
    // track. Animating the colour rather than sliding a pill keeps the label from moving
    // under the finger, and colour alone is enough affordance for a short segmented list.
    val background by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = SELECT_ANIMATION_MILLIS),
        label = "segmentBackground",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = SELECT_ANIMATION_MILLIS),
        label = "segmentContent",
    )

    Box(
        modifier = modifier
            .heightIn(min = SEGMENT_HEIGHT)
            .clip(RoundedCornerShape(SEGMENT_RADIUS))
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            modifier = Modifier.padding(horizontal = Spacing.sm),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                // Only the selected side is emphasised; bolding both turns the track into
                // a pair of headings and loses the hierarchy the fill already provides.
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                color = contentColor,
                // Three options on a narrow phone leaves each segment tight; ellipsising
                // keeps the track a fixed height instead of letting one label wrap.
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (count != null) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor.copy(alpha = if (selected) 0.85f else 0.7f),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The favourites screen's pictures/artists switch.
 *
 * A thin wrapper over [SegmentedBar]: the only thing it adds is the mapping from
 * [FavoriteCategory] to its label, which belongs here rather than in the generic component.
 *
 * Both counts are always shown, including zero. That is the point of putting them here: a
 * user with twelve followed artists and no favourites should be able to see that the artist
 * side is worth opening, and a hidden-at-zero count would read as "this feature is empty".
 */
@Composable
fun CategoryBar(
    selected: FavoriteCategory,
    pictureCount: Int,
    artistCount: Int,
    onSelect: (FavoriteCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    SegmentedBar(
        options = FavoriteCategory.entries,
        selected = selected,
        label = { it.label() },
        onSelect = onSelect,
        modifier = modifier,
        count = { category ->
            when (category) {
                FavoriteCategory.PICTURES -> pictureCount
                FavoriteCategory.ARTISTS -> artistCount
            }
        },
        testTag = { category ->
            when (category) {
                FavoriteCategory.PICTURES -> TAG_CATEGORY_PICTURES
                FavoriteCategory.ARTISTS -> TAG_CATEGORY_ARTISTS
            }
        },
    )
}

/** The word shown on each segment. */
fun FavoriteCategory.label(): String = when (this) {
    FavoriteCategory.PICTURES -> "图片收藏"
    FavoriteCategory.ARTISTS -> "作者收藏"
}

/** Test tags, so instrumentation need not match on screen text. */
const val TAG_CATEGORY_PICTURES = "favorite_category_pictures"
const val TAG_CATEGORY_ARTISTS = "favorite_category_artists"

/** Kept clear of the folder chips' radius so the two rows do not read as one control. */
private val SEGMENT_RADIUS = 10.dp

/** Above the 48dp touch minimum once the track's padding is counted in. */
private val SEGMENT_HEIGHT = 40.dp

/** Inset of the segments inside the track. */
private val SEGMENT_PADDING = 3.dp

private const val SELECT_ANIMATION_MILLIS = 180
