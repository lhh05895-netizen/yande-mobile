package app.yandemobile.client.feature.ranking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.RankingKey
import app.yandemobile.client.core.model.RankingPeriod
import app.yandemobile.client.feature.gallery.components.PostCard
import app.yandemobile.client.ui.components.EmptyView
import app.yandemobile.client.ui.components.ErrorRetry
import app.yandemobile.client.ui.components.LoadingBox
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

/**
 * Popular list for one calendar period.
 *
 * The controls occupy a single 44dp row rather than a tab row plus a date row plus a title,
 * which is what the layout cost before. Every dp spent on chrome comes straight out of the
 * grid at two columns, so the period tabs and the date stepper share one line.
 */
@Composable
fun RankingRoute(
    onPostClick: (List<Post>, Int, String) -> Unit,
    modifier: Modifier = Modifier,
    initialKey: RankingKey = RankingKey.current(RankingPeriod.DAY),
    /** Which rendition grid tiles request; comes from the user's setting. */
    gridQuality: ImageQuality = ImageQuality.SAMPLE,
    /** Placed in the top bar so the feed/popular switch lives in one place. */
    modeSelector: (@Composable () -> Unit)? = null,
    /** Opens browsing history; null hides the entry point. */
    onOpenHistory: (() -> Unit)? = null,
    viewModel: RankingViewModel = viewModel(
        key = "ranking_${initialKey.period.name}",
        factory = RankingViewModel.factory(initialKey),
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    RankingScreen(
        uiState = uiState,
        modeSelector = modeSelector,
        gridQuality = gridQuality,
        onOpenHistory = onOpenHistory,
        onToggleFavorite = viewModel::toggleFavorite,
        onDownload = viewModel::download,
        onSelectPeriod = viewModel::selectPeriod,
        onPrevious = viewModel::goPrevious,
        onNext = viewModel::goNext,
        onRetry = viewModel::retry,
        onRefresh = viewModel::refresh,
        onPostClick = { posts, index ->
            onPostClick(posts, index, uiState.key.galleryKey)
        },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RankingScreen(
    uiState: RankingUiState,
    modeSelector: (@Composable () -> Unit)?,
    gridQuality: ImageQuality,
    onOpenHistory: (() -> Unit)?,
    onToggleFavorite: (Post) -> Unit = {},
    onDownload: (Post) -> Unit = {},
    onSelectPeriod: (RankingPeriod) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    /** Re-fetches the current period, ignoring the session cache. */
    onRefresh: () -> Unit = onRetry,
    onPostClick: (List<Post>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyStaggeredGridState()

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                if (modeSelector != null) {
                    modeSelector()
                } else {
                    Text("热门")
                }
            },
            actions = {
                if (onOpenHistory != null) {
                    IconButton(onClick = onOpenHistory) {
                        Icon(
                            imageVector = Icons.Filled.DateRange,
                            contentDescription = "浏览历史",
                            modifier = Modifier.size(Sizes.icon),
                        )
                    }
                }
            },
        )

        PeriodBar(
            uiState = uiState,
            onSelectPeriod = onSelectPeriod,
            onPrevious = onPrevious,
            onNext = onNext,
        )

        val showGrid = uiState.errorMessage == null && !uiState.isLoading &&
            !uiState.isEmpty && uiState.posts.isNotEmpty()

        // Same measure-then-scroll layering as the gallery: PullToRefreshBox needs a child
        // that fills it, and putting the lazy grid directly inside let the grid consume the
        // drag before it could be recognised as a refresh.
        PullToRefreshBox(
            isRefreshing = uiState.isLoading && uiState.posts.isNotEmpty(),
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    uiState.errorMessage != null && uiState.posts.isEmpty() ->
                        ErrorRetry(message = uiState.errorMessage, onRetry = onRetry)

                    uiState.isLoading && uiState.posts.isEmpty() -> LoadingBox()

                    uiState.isEmpty -> EmptyView(message = "这个时间段还没有热门内容，试试前一天")

                    showGrid -> LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(2),
                        state = gridState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(TAG_GRID),
                        contentPadding = PaddingValues(Spacing.sm),
                        verticalItemSpacing = Spacing.sm,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        itemsIndexed(
                            items = uiState.posts,
                            key = { _, post -> post.id },
                            contentType = { _, _ -> "ranked" },
                        ) { index, post ->
                            Box {
                                PostCard(
                                    post = post,
                                    quality = gridQuality,
                                    isFavorite = uiState.quickActions.isFavorite(post.id),
                                    downloadState = uiState.quickActions.downloadState(post.id),
                                    onToggleFavorite = { onToggleFavorite(post) },
                                    onDownload = { onDownload(post) },
                                    onClick = { onPostClick(uiState.posts, index) },
                                )
                                RankBadge(
                                    rank = index + 1,
                                    // Bottom-start: the top-right corner belongs to the
                                    // quick actions, and the score badge already sits
                                    // bottom-right.
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One-line control strip.
 *
 * Left: the three period tabs as plain text, so they cost no chip padding. Right: the date
 * stepper. The full date is only shown for daily rankings — a week or month label is long
 * enough that it would push the arrows off the row.
 */
@Composable
private fun PeriodBar(
    uiState: RankingUiState,
    onSelectPeriod: (RankingPeriod) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.sm)
            .testTag(TAG_PERIOD_BAR),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RankingPeriod.entries.forEach { period ->
            PeriodTab(
                label = period.label,
                selected = period == uiState.key.period,
                onClick = { onSelectPeriod(period) },
                modifier = Modifier.testTag("ranking_period_${period.name}"),
            )
        }

        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            StepperButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                description = "上一个${uiState.title}",
                enabled = uiState.canGoPrevious,
                onClick = onPrevious,
                modifier = Modifier.testTag(TAG_RANKING_PREV),
            )

            Text(
                text = uiState.periodLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .testTag(TAG_RANKING_LABEL),
            )

            StepperButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                description = "下一个${uiState.title}",
                enabled = uiState.canGoNext,
                onClick = onNext,
                modifier = Modifier.testTag(TAG_RANKING_NEXT),
            )
        }
    }
}

@Composable
private fun PeriodTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(Radius.chipShape)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

/**
 * Arrow button.
 *
 * Uses a plain clickable box instead of IconButton: IconButton enforces a 48dp minimum,
 * which on its own would make the whole bar taller than the 44dp it is allowed.
 */
@Composable
private fun StepperButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(Radius.chipShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
            modifier = Modifier.size(Sizes.iconSmall),
        )
    }
}

/**
 * Position marker.
 *
 * Only the top three are tinted; giving every row a coloured badge would turn the grid into
 * a scoreboard and compete with the artwork.
 */
@Composable
private fun RankBadge(rank: Int, modifier: Modifier = Modifier) {
    val highlight = rank <= 3

    Surface(
        modifier = modifier,
        shape = Radius.chipShape,
        color = if (highlight) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Black.copy(alpha = 0.55f)
        },
    ) {
        Text(
            text = rank.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

const val TAG_GRID = "ranking_grid"
const val TAG_PERIOD_BAR = "ranking_period_bar"
const val TAG_RANKING_PREV = "ranking_prev"
const val TAG_RANKING_NEXT = "ranking_next"
const val TAG_RANKING_LABEL = "ranking_label"
