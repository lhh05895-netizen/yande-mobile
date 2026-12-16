package app.yandemobile.client.feature.ranking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.util.ImageDownloader
import app.yandemobile.client.feature.downloads.CollectionPickerSheet
import app.yandemobile.client.feature.favorite.FavoriteFolderPickerSheet
import app.yandemobile.client.core.model.RankingKey
import app.yandemobile.client.core.model.RankingPeriod
import app.yandemobile.client.feature.gallery.components.PostCard
import app.yandemobile.client.ui.components.CollapsingTopHeader
import app.yandemobile.client.ui.components.EmptyView
import app.yandemobile.client.ui.components.ErrorRetry
import app.yandemobile.client.ui.components.LoadingBox
import app.yandemobile.client.ui.components.HeaderBarWindowInsets
import app.yandemobile.client.ui.components.headerBarColors
import app.yandemobile.client.ui.components.CHROME_MOVE_MILLIS
import app.yandemobile.client.ui.components.headerOffset
import app.yandemobile.client.ui.components.headerShownFraction
import app.yandemobile.client.ui.components.headerTranslation
import app.yandemobile.client.ui.components.rememberChromeHidden
import app.yandemobile.client.ui.components.rememberHeaderHideFraction
import app.yandemobile.client.ui.components.scrollOffsetOf
import app.yandemobile.client.ui.navigation.PublishChrome
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing
import java.util.Calendar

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
        onFavoriteInto = viewModel::favoriteInto,
        onCreateFolderAndFavorite = viewModel::createFolderAndFavorite,
        onDownloadInto = viewModel::downloadInto,
        onCreateCollectionAndDownload = viewModel::createCollectionAndDownload,
        onSelectPeriod = viewModel::selectPeriod,
        onPrevious = viewModel::goPrevious,
        onNext = viewModel::goNext,
        onSelectDate = viewModel::selectDate,
        onGoToCurrent = viewModel::goToCurrent,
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
    onFavoriteInto: (Post, Long) -> Unit = { _, _ -> },
    onCreateFolderAndFavorite: (Post, String) -> Unit = { _, _ -> },
    onDownloadInto: (Post, Long) -> Unit = { _, _ -> },
    onCreateCollectionAndDownload: (Post, String) -> Unit = { _, _ -> },
    onSelectPeriod: (RankingPeriod) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    /** Jumps straight to a picked calendar date, keeping the current period kind. */
    onSelectDate: (year: Int, month: Int, day: Int) -> Unit = { _, _, _ -> },
    /** Returns from a picked date to the period in progress. */
    onGoToCurrent: () -> Unit = {},
    onRetry: () -> Unit,
    /** Re-fetches the current period, ignoring the session cache. */
    onRefresh: () -> Unit = onRetry,
    onPostClick: (List<Post>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Keyed on the period: the grid state carries a scroll offset, and switching from a
    // long list to a shorter one (day -> week) left that offset pointing past the new
    // content. Keying the state itself gives each period its own offset, which is both
    // correct and cheaper than scrolling a shared one back — and unlike a scrollToItem
    // call it cannot race the first layout, where the item count is still zero.
    val gridState = rememberLazyStaggeredGridState()
    LaunchedEffect(uiState.key) {
        // No-op when already at the top; scrollToItem is only safe once items exist.
        if (gridState.firstVisibleItemIndex != 0 || gridState.firstVisibleItemScrollOffset != 0) {
            runCatching { gridState.scrollToItem(0) }
        }
    }

    // Long-press targets for the two tile shortcuts.
    var pendingFavorite by remember { mutableStateOf<Post?>(null) }
    var pendingDownload by remember { mutableStateOf<Post?>(null) }

    pendingFavorite?.let { post ->
        FavoriteFolderPickerSheet(
            folders = uiState.favoriteFolders,
            currentFolderId = FavoriteFolderEntity.DEFAULT_FOLDER_ID,
            caption = "#${post.id}",
            onDismiss = { pendingFavorite = null },
            onPick = { folderId ->
                onFavoriteInto(post, folderId)
                pendingFavorite = null
            },
            onCreateAndPick = { name ->
                onCreateFolderAndFavorite(post, name)
                pendingFavorite = null
            },
        )
    }

    pendingDownload?.let { post ->
        CollectionPickerSheet(
            collections = uiState.downloadCollections,
            selectedId = uiState.downloadCollectionId,
            fileName = ImageDownloader.fileNameFor(post.id, post.fileExtension),
            onDismiss = { pendingDownload = null },
            onPick = { collectionId ->
                onDownloadInto(post, collectionId)
                pendingDownload = null
            },
            onCreateAndPick = { name ->
                onCreateCollectionAndDownload(post, name)
                pendingDownload = null
            },
        )
    }

    // Height of the collapsed header (top bar + period strip), measured rather than
    // assumed. Zero until the first measure, which leaves the grid untouched on frame one.
    var headerHeightPx by remember { mutableIntStateOf(0) }

    // The header is drawn at y = 0 with no window inset of its own, so it reserves the
    // status bar itself while on screen. Measured, not assumed.
    val density = LocalDensity.current
    val statusBarInsetPx = with(density) {
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding().roundToPx()
    }

    // This screen had no chrome signal at all, so its top bar stayed put while the shared
    // bottom bar slid away - the two halves of the screen scrolled in different directions.
    // Publishing it now is also what gives the popular feed its top-bar hiding.
    val chromeHidden by rememberChromeHidden(
        scrollOffset = {
            scrollOffsetOf(
                gridState.firstVisibleItemIndex,
                gridState.firstVisibleItemScrollOffset,
            )
        },
        key = uiState.key,
        // Stops the end-of-list jitter from reading as an upward flick: once the list has
        // no room ahead, its offset is bounce, not movement.
        canScrollForward = { gridState.canScrollForward },
    )

    // Popular lists are addressed by calendar period, not by page, so there is no pager to
    // publish - the shell draws nothing - but the top bar still follows the scroll.
    PublishChrome(pager = null, hidden = chromeHidden, topBarHidden = chromeHidden)

    Box(modifier = modifier.fillMaxSize()) {
        // How far the list drops while the header is on screen: both heights, because the
        // header occupies real space rather than floating over the content.
        val headerShiftDp = with(LocalDensity.current) {
            statusBarInsetPx.toDp() + headerHeightPx.toDp()
        }

        // One animated fraction drives BOTH the bar's travel and the list's drop, which is
        // what keeps the two surfaces glued together for the whole transition. Driving them
        // from separate animations - an instant `offset { }` for the bar and a tweened value
        // here - left a window in which the bar had already left and the grid had not yet
        // risen, and that window is where tiles showed through where chrome should have been.
        // See [rememberHeaderHideFraction].
        val hideFraction by rememberHeaderHideFraction(chromeHidden)

        // Content: the full shift while shown, collapsing to nothing as the bar leaves.
        val statusBarShift = headerShiftDp * headerShownFraction(hideFraction)

        // Trailing scroll space granted only while the header is away.
        //
        // This is what makes the bar recoverable. A ranking that exactly fills the screen
        // has no scroll room, so no upward gesture exists to bring the header back - and a
        // downward pull is taken by pull-to-refresh, which reloads the list and leaves the
        // bar hidden, looking like the gesture did nothing but refresh.
        val rescueSpaceDp = if (chromeHidden) headerShiftDp else 0.dp

        // Padded *and* clipped to the space below the header: the padding places the first
        // row, the clip keeps the bar off the tiles at every other scroll position.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = statusBarShift)
                .clipToBounds(),
        ) {
        val showGrid = uiState.errorMessage == null && !uiState.isLoading &&
            !uiState.isEmpty && uiState.posts.isNotEmpty()

        // `weight(1f)`, not `fillMaxSize()`: inside a Column, fillMaxSize asks for the
        // whole parent height *in addition to* the app bar and period strip already laid
        // out above, so the grid was measured against a height it did not actually have
        // and its scrollable area ended up with nothing to scroll. weight() hands it the
        // remainder instead, which is what makes the grid draggable again.
        //
        // The grid is the direct child, with no intervening fillMaxSize Box. That box made
        // the lazy layout's own constraints undetermined under weight(), so the grid sized
        // its scrollable area from content that extended past the viewport: the tiles drew
        // correctly but the list could not move.
        PullToRefreshBox(
            isRefreshing = uiState.isLoading && uiState.posts.isNotEmpty(),
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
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
                    // The floating pager overlays the bottom of the list, so the last row
                    // needs room to scroll clear of it.
                    //
                    // Always reserved. An earlier attempt skipped it for short lists to stop
                    // a one-page week from being draggable into blank space, but that made the
                    // last row unreachable whenever the cut-off landed just wrong - the list
                    // had content past the viewport yet no padding under it, so the final tile
                    // could never be brought above the pager. Unreachable content is a much
                    // worse failure than a short list that can be nudged a little.
                    contentPadding = PaddingValues(
                        start = Spacing.sm,
                        end = Spacing.sm,
                        // No top inset: the viewport already starts below the header.
                        top = Spacing.sm,
                        // Pager room plus the rescue space while the header is away.
                        bottom = Spacing.sm + Sizes.pagerScrollInset + rescueSpaceDp,
                    ),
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
                                    // Prefetch in list order, top to bottom.
                                    order = index,
                                    isFavorite = uiState.quickActions.isFavorite(post.id),
                                    downloadState = uiState.quickActions.downloadState(post.id),
                                    onToggleFavorite = { onToggleFavorite(post) },
                                    onFavoriteLongPress = { pendingFavorite = post },
                                    onDownload = { onDownload(post) },
                                    onDownloadLongPress = { pendingDownload = post },
                                    onClick = { onPostClick(uiState.posts, index) },
                                )
                                RankBadge(
                                    rank = index + 1,
                                    // Bottom-start, the corner PostCard leaves bare: the
                                    // quick actions own the top-right, and since the score
                                    // badge was dropped there is nothing to collide with
                                    // bottom-right either - but keeping to the start side
                                    // keeps the rank clear of the thumb's travel path.
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp),
                                )
                            }
                        }

                        // Explains a list that ends early. Without this the screen looks
                        // like it failed to load the rest of the ranking, because there is
                        // no other sign that entries were withheld.
                        if (uiState.hiddenByFilter > 0) {
                            item(span = StaggeredGridItemSpan.FullLine) {
                                FilterNotice(hidden = uiState.hiddenByFilter)
                            }
                        }
                    }
                }
            }
        }

        // Drawn after the grid so it sits over it.
        CollapsingTopHeader(
            hidden = chromeHidden,
            heightPx = { headerHeightPx = it },
            modifier = Modifier
                .fillMaxWidth()
                .offset {
                    IntOffset(
                        x = 0,
                        // Driven by the SAME fraction as the list's drop above, so the bar and
                        // the grid travel together instead of the bar snapping away and the
                        // content catching up 220ms later.
                        y = headerTranslation(
                            hideFraction = hideFraction,
                            headerHeightPx = headerHeightPx,
                            statusBarInsetPx = statusBarInsetPx,
                        ),
                    )
                },
        ) {
            TopAppBar(
                // The caller has already moved this header below the status bar; letting the
                // bar add its own inset would reserve that height a second time as empty
                // space inside its surface, leaving the bar floating mid-screen.
                windowInsets = HeaderBarWindowInsets,
                // Painted with the header's own colour, not `surface`: see [headerBarColors].
                colors = headerBarColors(),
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

            // Part of the header rather than of the content: it is the ranking's own
            // navigation chrome, and hiding it with the bar is where the reclaimed height
            // comes from.
            PeriodBar(
                uiState = uiState,
                onSelectPeriod = onSelectPeriod,
                onPrevious = onPrevious,
                onNext = onNext,
                onSelectDate = onSelectDate,
                onGoToCurrent = onGoToCurrent,
            )
        }
    }
}

/**
 * Footer explaining that the ranking continues but some entries were filtered out.
 *
 * The popular endpoints ignore query parameters, so the rating gate is applied after the
 * response — the client cannot ask the server for "40 safe entries". A month filtered down
 * to a handful of tiles otherwise reads as a broken list rather than a filtered one.
 */
@Composable
private fun FilterNotice(hidden: Int) {
    Surface(
        shape = Radius.cardShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            // Both sides: the top gap separates it from the last row, the bottom gap keeps
            // the card from ending flush against the list edge when it is the final item.
            .padding(top = Spacing.sm, bottom = Spacing.sm),
    ) {
        Column(modifier = Modifier.padding(Spacing.md)) {
            Text(
                text = "已按内容过滤隐藏 $hidden 条",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "yande.re 的排行榜不支持筛选，只能下载后再在本地过滤。" +
                    "想看到完整榜单，可在设置里放宽「内容过滤」。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs),
            )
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
    onSelectDate: (year: Int, month: Int, day: Int) -> Unit,
    onGoToCurrent: () -> Unit,
) {
    var pickerOpen by remember { mutableStateOf(false) }

    if (pickerOpen) {
        RankingDatePicker(
            initialKey = uiState.key,
            onDismiss = { pickerOpen = false },
            onPick = { year, month, day ->
                pickerOpen = false
                onSelectDate(year, month, day)
            },
            onGoToCurrent = {
                pickerOpen = false
                onGoToCurrent()
            },
        )
    }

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

            // The label doubles as the entry point for the date picker. Stepping is fine for
            // the last few periods, but reaching a month a year back that way is dozens of
            // taps - so the date is tappable and opens a calendar.
            Box(
                modifier = Modifier
                    .clip(Radius.chipShape)
                    .clickable { pickerOpen = true }
                    .padding(horizontal = 2.dp, vertical = Spacing.xs)
                    .testTag(TAG_RANKING_LABEL),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = uiState.periodLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (uiState.key.isCurrent()) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        // A past period is a state worth noticing: the list on screen is not
                        // today's, and the tint is the only cue that it was stepped away.
                        MaterialTheme.colorScheme.primary
                    },
                    maxLines = 1,
                )
            }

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

/**
 * Calendar for jumping to an arbitrary period.
 *
 * Always wraps the chosen date in a [RankingKey] of the current period kind, so the picker
 * never has to know whether it is feeding a daily, weekly or monthly list - a week anchors on
 * any date inside it, a month ignores the day entirely.
 */
@Composable
private fun RankingDatePicker(
    initialKey: RankingKey,
    onDismiss: () -> Unit,
    onPick: (year: Int, month: Int, day: Int) -> Unit,
    onGoToCurrent: () -> Unit,
) {
    // Seeded from the period on screen, so reopening the picker resumes where the user is
    // rather than at today. Calendar avoids java.time, which needs API 26 and this app
    // still supports 24.
    val initialMillis = remember(initialKey) { initialKey.calendar().timeInMillis }
    val nowMillis = remember { System.currentTimeMillis() }
    val maxYear = remember { Calendar.getInstance()[Calendar.YEAR] }

    val state = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        // The site has no rankings before it existed, and none for periods that have not
        // happened yet - a future date would return an empty list that reads as a broken
        // screen, so both ends are clamped.
        yearRange = MIN_RANKING_YEAR..maxYear,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                utcTimeMillis <= nowMillis

            override fun isSelectableYear(year: Int): Boolean = year <= maxYear
        },
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val picked = state.selectedDateMillis
                    if (picked == null) {
                        onDismiss()
                    } else {
                    val date = Calendar.getInstance().apply { timeInMillis = picked }
                        onPick(
                            date.get(Calendar.YEAR),
                            date.get(Calendar.MONTH) + 1,
                            date.get(Calendar.DAY_OF_MONTH),
                        )
                    }
                },
                enabled = state.selectedDateMillis != null,
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onGoToCurrent) { Text("回到当前") }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    ) {
        DatePicker(
            state = state,
            title = {
                Text(
                    text = when (initialKey.period) {
                        RankingPeriod.DAY -> "选择日期"
                        RankingPeriod.WEEK -> "选择一周中的任意一天"
                        RankingPeriod.MONTH -> "选择月份"
                    },
                    modifier = Modifier.padding(start = 24.dp, top = 16.dp),
                )
            },
            showModeToggle = false,
        )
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

/**
 * Oldest year the date picker offers.
 *
 * yande.re has no popular lists from before it existed; picking earlier would only ever
 * land on an empty screen. Kept as a single named constant so widening the range later is
 * a one-line change rather than a magic number hunt.
 */
private const val MIN_RANKING_YEAR = 2007
