package app.yandemobile.client.feature.gallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.core.data.GridStyle
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.model.TagQuery
import app.yandemobile.client.feature.discover.FilterSheet
import app.yandemobile.client.feature.gallery.components.AddTagDialog
import app.yandemobile.client.feature.gallery.components.PostCard
import app.yandemobile.client.feature.gallery.components.TagFilterBar
import app.yandemobile.client.ui.components.EmptyView
import app.yandemobile.client.ui.components.ErrorRetry
import app.yandemobile.client.ui.components.LoadingBox
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

/** How many items before the end triggers the next page fetch. */
private const val LOAD_MORE_THRESHOLD = 8

/**
 * Gallery screen bound to a [GalleryViewModel].
 *
 * @param showBack true for a pushed tag gallery, false for a bottom-bar root.
 * @param onTagSubmitted when non-null, submitting a tag pushes a new gallery instead of
 *   refining this one; the root uses it so back returns to the unfiltered feed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryRoute(
    modifier: Modifier = Modifier,
    initialQuery: TagQuery = TagQuery(),
    gridStyle: GridStyle = GridStyle.STAGGERED,
    gridSpacing: Int = 8,
    /** Which rendition grid tiles request; comes from the user's setting. */
    gridQuality: ImageQuality = ImageQuality.SAMPLE,
    showBack: Boolean = false,
    onBack: () -> Unit = {},
    /** Opens the full-screen search screen; falls back to the inline dialog when null. */
    onOpenSearch: (() -> Unit)? = null,
    /** Opens browsing history; null hides the entry point. */
    onOpenHistory: (() -> Unit)? = null,
    /**
     * Replaces the static "发现" title, so the caller can put a mode switcher there.
     * Null keeps the plain title, which is what a pushed tag gallery wants.
     */
    modeSelector: (@Composable () -> Unit)? = null,
    onTagSubmitted: ((TagQuery, PostFilter) -> Unit)? = null,
    onPostClick: (List<Post>, Int) -> Unit = { _, _ -> },
    viewModel: GalleryViewModel = viewModel(
        factory = GalleryViewModel.factory(initialQuery),
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Plain remember, not rememberSaveable: a sheet that was open when the process was
    // killed should not re-open by itself on restore. Restoring an already-expanded
    // ModalBottomSheet during the first frame is also a known source of window glitches.
    var showAddTagDialog by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }

    if (showAddTagDialog) {
        AddTagDialog(
            currentQuery = uiState.query,
            onDismiss = { showAddTagDialog = false },
            onConfirm = { tag ->
                if (onTagSubmitted != null) {
                    // Root: push a new gallery so back returns to the unfiltered feed.
                    onTagSubmitted(uiState.query.plus(tag), uiState.filter)
                } else {
                    // Pushed gallery: refine in place, keeping scroll state and back stack.
                    viewModel.addTag(tag)
                }
                showAddTagDialog = false
            },
        )
    }

    if (showFilterSheet) {
        FilterSheet(
            initial = uiState.filter,
            onDismiss = { showFilterSheet = false },
            onApply = { filter ->
                viewModel.applyFilter(filter)
                showFilterSheet = false
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    if (modeSelector != null && uiState.query.isEmpty) {
                        modeSelector()
                    } else {
                        Text(
                            text = when {
                                !uiState.query.isEmpty -> uiState.query.expression.orEmpty()
                                else -> "发现"
                            },
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                },
                navigationIcon = {
                    if (showBack) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                            )
                        }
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
                    IconButton(onClick = { onOpenSearch?.invoke() ?: run { showAddTagDialog = true } }) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = "搜索标签",
                            modifier = Modifier.size(Sizes.icon),
                        )
                    }
                    Box {
                        IconButton(onClick = { showFilterSheet = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.List,
                                contentDescription = "筛选",
                                modifier = Modifier.size(Sizes.icon),
                            )
                        }
                        // Badge: how many filters are active, so the user can see the feed
                        // is narrowed without opening the sheet.
                        if (uiState.filter.activeCount > 0) {
                            Surface(
                                shape = Radius.pillShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp),
                            ) {
                                Text(
                                    text = uiState.filter.activeCount.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 5.dp),
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding)) {
            if (uiState.isFiltered) {
                ActiveFilterBar(
                    query = uiState.query,
                    filter = uiState.filter,
                    onRemoveTag = viewModel::removeTag,
                    onRemoveFilter = { viewModel.applyFilter(PostFilter.Default) },
                    // Opens the same dialog the toolbar's search action does, so a tag can
                    // be added to the current combination without leaving this gallery.
                    onAddTag = { showAddTagDialog = true },
                )
            }

            GalleryScreen(
                uiState = uiState,
                gridStyle = gridStyle,
                gridSpacing = gridSpacing,
                gridQuality = gridQuality,
                onRefresh = viewModel::refresh,
                onRetry = viewModel::retry,
                onLoadMore = viewModel::loadMore,
                onPostClick = onPostClick,
                onToggleFavorite = viewModel::toggleFavorite,
                onDownload = viewModel::download,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Row of the active tag chips plus a single chip summarising the sheet filters.
 *
 * The sheet filters collapse into one removable chip rather than five, because they are set
 * in one place and cleared in one action anyway.
 */
@Composable
private fun ActiveFilterBar(
    query: TagQuery,
    filter: PostFilter,
    onRemoveTag: (String) -> Unit,
    onRemoveFilter: () -> Unit,
    onAddTag: () -> Unit,
) {
    Column {
        if (!query.isEmpty) {
            TagFilterBar(
                query = query,
                onRemoveTag = onRemoveTag,
                onAddTag = onAddTag,
            )
        }
        if (!filter.isDefault) {
            FilterChip(
                selected = true,
                onClick = onRemoveFilter,
                label = {
                    Text(
                        text = "${filter.activeCount} 项筛选",
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "清除筛选",
                        modifier = Modifier.size(FilterChipDefaults.IconSize),
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                ),
                modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    uiState: GalleryUiState,
    gridStyle: GridStyle,
    gridSpacing: Int,
    gridQuality: ImageQuality,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onPostClick: (List<Post>, Int) -> Unit,
    /** Quick actions from a tile; no-ops keep the grid usable on screens that omit them. */
    onToggleFavorite: (Post) -> Unit = {},
    onDownload: (Post) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val gap = gridSpacing.dp

    // Two state holders because the two layouts have different scroll models. Only the one
    // matching the current style is active, and both are saved by their own Savers.
    val staggeredState = rememberLazyStaggeredGridState()
    val gridState = rememberLazyGridState()

    val shouldLoadMore by remember(gridStyle) {
        derivedStateOf {
            val total: Int
            val lastVisible: Int
            if (gridStyle == GridStyle.STAGGERED) {
                total = staggeredState.layoutInfo.totalItemsCount
                lastVisible = staggeredState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: 0
            } else {
                total = gridState.layoutInfo.totalItemsCount
                lastVisible = gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: 0
            }
            total > 0 && lastVisible >= total - LOAD_MORE_THRESHOLD
        }
    }
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)

    LaunchedEffect(gridStyle) {
        snapshotFlow { shouldLoadMore }.collect { if (it) currentOnLoadMore() }
    }

    PullToRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        // The grid must fill the box, otherwise PullToRefreshBox has nothing to measure
        // against and the drag never converts into a refresh. Previously the `when` below
        // put content directly in the box, and the lazy container's own scroll consumed
        // the gesture before the pull could be recognised.
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                // Errors first: a failed initial load has isInitialLoading == false, and a
                // retry can leave a spinner up while the message is known. Checking the
                // error first guarantees the user never stares at an endless spinner.
                uiState.errorMessage != null && uiState.posts.isEmpty() ->
                    ErrorRetry(message = uiState.errorMessage, onRetry = onRetry)

                uiState.isInitialLoading -> LoadingBox()

                uiState.isEmpty -> EmptyView(
                    message = if (!uiState.filter.isDefault || !uiState.query.isEmpty) {
                        "没有符合条件的内容，试试放宽筛选"
                    } else {
                        "没有找到相关内容"
                    }
                )

                uiState.posts.isEmpty() -> LoadingBox()

                gridStyle == GridStyle.STAGGERED -> LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    state = staggeredState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(gap),
                    verticalItemSpacing = gap,
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    // contentType lets the lazy layout skip comparing items it has already
                    // measured, which matters most when a page is appended mid-scroll.
                    items(
                        items = uiState.posts,
                        key = { it.id },
                        contentType = { PostCardContentType },
                    ) { post ->
                        PostCard(
                            post = post,
                            quality = gridQuality,
                            isFavorite = uiState.quickActions.isFavorite(post.id),
                            downloadState = uiState.quickActions.downloadState(post.id),
                            onToggleFavorite = { onToggleFavorite(post) },
                            onDownload = { onDownload(post) },
                            // Resolved from the id at click time rather than captured
                            // here: capturing the index would require a scan per
                            // composition of every visible tile, and the click is rare
                            // enough to afford one lookup.
                            onClick = { onPostClick(uiState.posts, uiState.posts.indexOf(post)) },
                        )
                    }
                    if (uiState.isLoadingMore || uiState.endReached) {
                        item(span = StaggeredGridItemSpan.FullLine) {
                            Footer(isLoading = uiState.isLoadingMore)
                        }
                    }
                }

                else -> LazyVerticalGrid(
                    columns = if (gridStyle == GridStyle.THREE_COLUMNS) {
                        GridCells.Fixed(3)
                    } else {
                        GridCells.Fixed(2)
                    },
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    items(
                        items = uiState.posts,
                        key = { it.id },
                        contentType = { PostCardContentType },
                    ) { post ->
                        PostCard(
                            post = post,
                            fixedAspectRatio = true,
                            quality = gridQuality,
                            isFavorite = uiState.quickActions.isFavorite(post.id),
                            downloadState = uiState.quickActions.downloadState(post.id),
                            onToggleFavorite = { onToggleFavorite(post) },
                            onDownload = { onDownload(post) },
                            onClick = { onPostClick(uiState.posts, uiState.posts.indexOf(post)) },
                        )
                    }
                    if (uiState.isLoadingMore || uiState.endReached) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Footer(isLoading = uiState.isLoadingMore)
                        }
                    }
                }
            }
        }
    }
}

/**
 * One content type for every tile.
 *
 * Uniform on purpose: the lazy layout only reuses a pooled slot when the content type
 * matches, and the footer is the single exception it needs to keep separate.
 */
private const val PostCardContentType = "post"

@Composable
private fun Footer(isLoading: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.lg),
        contentAlignment = Alignment.Center,
    ) {
        if (isLoading) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
        } else {
            Text(
                text = "已经到底了",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
