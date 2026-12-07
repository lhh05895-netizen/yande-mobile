package app.yandemobile.client.feature.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.yandemobile.client.core.data.GridStyle
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.RankingKey
import app.yandemobile.client.core.model.RankingPeriod
import app.yandemobile.client.core.model.TagQuery
import app.yandemobile.client.feature.gallery.GalleryRoute
import app.yandemobile.client.feature.ranking.RankingRoute
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

/** What the discovery tab is currently showing. */
sealed interface DiscoverMode {
    data object Latest : DiscoverMode
    data object Popular : DiscoverMode

    val label: String
        get() = when (this) {
            Latest -> "最新"
            Popular -> "热门"
        }
}

/**
 * Discovery container.
 *
 * The switcher is a **floating dropdown on the title**, not a tab row: a tab row costs 48dp
 * on every screen and that space comes straight out of the images.
 *
 * Popular is a single entry rather than one per period, because the popular screen already
 * carries its own day/week/month selector and date stepper. Splitting the periods out here
 * would duplicate that control in two places.
 */
@Composable
fun DiscoverScreen(
    gridStyle: GridStyle,
    gridSpacing: Int,
    /** Which rendition grid tiles request; comes from the user's setting. */
    gridQuality: ImageQuality = ImageQuality.SAMPLE,
    onOpenSearch: () -> Unit,
    onOpenHistory: () -> Unit,
    onTagSubmitted: (TagQuery, PostFilter) -> Unit,
    onPostClick: (List<Post>, Int, String) -> Unit,
    /**
     * True when the shell should show a pager under this feed.
     *
     * Only the "latest" branch forwards it: the popular lists are addressed by calendar
     * period, not by page, so they deliberately publish no pager at all.
     */
    showPager: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var isPopular by rememberSaveable { mutableStateOf(false) }
    val mode: DiscoverMode = if (isPopular) DiscoverMode.Popular else DiscoverMode.Latest

    val selector: @Composable () -> Unit = {
        ModeSelector(
            current = mode,
            onSelect = { selected -> isPopular = selected == DiscoverMode.Popular },
        )
    }

    when (mode) {
        DiscoverMode.Latest -> GalleryRoute(
            modifier = modifier,
            gridStyle = gridStyle,
            gridSpacing = gridSpacing,
            gridQuality = gridQuality,
            showPager = showPager,
            onOpenSearch = onOpenSearch,
            onOpenHistory = onOpenHistory,
            onTagSubmitted = onTagSubmitted,
            modeSelector = selector,
            // `liveKey` rather than a constant: once a filter is applied the front page
            // republishes under that filter expression, so its session entry is no longer
            // keyed by FRONT_PAGE_KEY. Forcing the constant made the pager miss the entry
            // and fall back to refetching page 1 - which is why a filtered feed always
            // opened on its first page, whichever tile had been tapped.
            onPostClick = { posts, index, liveKey ->
                onPostClick(posts, index, liveKey)
            },
        )

        // Keyed so switching back and forth does not resurrect a stale ViewModel that is
        // still holding the previously selected period.
        DiscoverMode.Popular -> key("popular") {
            RankingRoute(
                modifier = modifier,
                initialKey = RankingKey.current(RankingPeriod.DAY),
                gridQuality = gridQuality,
                onPostClick = onPostClick,
                modeSelector = selector,
                onOpenHistory = onOpenHistory,
            )
        }
    }
}

/**
 * Title-area dropdown that swaps between the feed and the popular lists.
 *
 * Shows the active mode rather than a static "发现", so the user can always tell which feed
 * they are looking at.
 */
@Composable
fun ModeSelector(
    current: DiscoverMode,
    onSelect: (DiscoverMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .clip(Radius.chipShape)
                .clickable { expanded = true }
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                .testTag(TAG_MODE_SELECTOR),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = current.label,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = "切换内容来源",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(Sizes.iconSmall),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .widthIn(min = 200.dp)
                .shadow(8.dp, RoundedCornerShape(Radius.chip))
                .background(MaterialTheme.colorScheme.surface),
        ) {
            ModeMenuItem(
                label = "最新",
                description = "按发布时间排序的新作品",
                selected = current == DiscoverMode.Latest,
                onClick = {
                    onSelect(DiscoverMode.Latest)
                    expanded = false
                },
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = Spacing.xs),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            ModeMenuItem(
                label = "热门",
                description = "yande.re 官方日榜 / 周榜 / 月榜，可翻看历史",
                selected = current == DiscoverMode.Popular,
                onClick = {
                    onSelect(DiscoverMode.Popular)
                    expanded = false
                },
            )
        }
    }
}

@Composable
private fun ModeMenuItem(
    label: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        onClick = onClick,
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier
                        .padding(start = Spacing.sm)
                        .weight(1f),
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

const val TAG_MODE_SELECTOR = "discover_mode_selector"
