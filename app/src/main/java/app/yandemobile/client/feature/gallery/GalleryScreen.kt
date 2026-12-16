package app.yandemobile.client.feature.gallery

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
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
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.core.data.GridStyle
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.util.ImageDownloader
import app.yandemobile.client.feature.downloads.CollectionPickerSheet
import app.yandemobile.client.feature.favorite.FavoriteFolderPickerSheet
import app.yandemobile.client.core.model.TagQuery
import app.yandemobile.client.feature.discover.FilterSheet
import app.yandemobile.client.feature.gallery.components.AddTagDialog
import app.yandemobile.client.feature.gallery.components.PostCard
import app.yandemobile.client.feature.gallery.components.QuickDownloadState
import app.yandemobile.client.feature.gallery.components.TagFilterBar
import app.yandemobile.client.ui.components.CollapsingTopHeader
import app.yandemobile.client.ui.components.EmptyView
import app.yandemobile.client.ui.components.ErrorRetry
import app.yandemobile.client.ui.components.LoadingBox
import app.yandemobile.client.ui.components.HeaderBarWindowInsets
import app.yandemobile.client.ui.components.headerBarColors
import app.yandemobile.client.ui.components.LocalVisiblePostIds
import app.yandemobile.client.ui.components.VisiblePosts
import app.yandemobile.client.ui.components.headerOffset
import app.yandemobile.client.ui.components.headerShownFraction
import app.yandemobile.client.ui.components.headerTranslation
import app.yandemobile.client.ui.components.pageOfIndex
import app.yandemobile.client.ui.components.rememberChromeHidden
import app.yandemobile.client.ui.components.rememberHeaderHideFraction
import app.yandemobile.client.ui.components.rememberVisiblePage
import app.yandemobile.client.ui.components.scrollOffsetOf
import app.yandemobile.client.ui.components.MESSAGE_TOP_FRACTION
import app.yandemobile.client.ui.components.MessageHost
import app.yandemobile.client.ui.components.MessageHostAlignment
import app.yandemobile.client.ui.navigation.LocalPagerJumpBus
import app.yandemobile.client.ui.navigation.PublishChrome
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

/** How many items before the end triggers the next page fetch. */
private const val LOAD_MORE_THRESHOLD = 8

/**
 * How close to the top triggers fetching the page above.
 *
 * Larger than the forward threshold because a prepend moves content: fetching too eagerly
 * would nudge the list while the user is reading near the top, whereas letting them reach
 * the first couple of rows makes the gesture deliberate.
 */
private const val LOAD_PREVIOUS_THRESHOLD = 4

/**
 * How long a scroll-to-top load waits for the list to grow before giving up.
 *
 * Long enough for a page request on a slow link (measured 6-9s end to end), short enough that
 * a failed request does not silence the feature for the rest of the session.
 */
private const val PREVIOUS_LOAD_TIMEOUT_MILLIS = 15_000L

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
    /**
     * What the back arrow does. Defaults to the platform back action.
     *
     * **Previously an empty lambda**, which turned the arrow into a dead control on any
     * screen whose caller forgot to pass one - the pushed tag gallery did exactly that, so
     * searching a tag and then tapping back did nothing at all. Falling back to the back
     * dispatcher means a missed argument degrades to the behaviour the user expects rather
     * than to a button that silently does nothing.
     */
    onBack: (() -> Unit)? = null,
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
    /**
     * Opens the detail pager.
     *
     * The third argument is this gallery's **live** session key, not the one captured in
     * the route when it was pushed. Filters can change while the gallery is open, and the
     * session republishes under the new key; a stale key would send the pager to a
     * different list than the tile the user tapped.
     */
    onPostClick: (List<Post>, Int, String) -> Unit = { _, _, _ -> },
    /** True for the bottom-bar roots, which keep the pager visible under the grid. */
    showPager: Boolean = false,
    viewModel: GalleryViewModel = viewModel(
        factory = GalleryViewModel.factory(initialQuery),
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Lifted out of GalleryScreen so the pager can drive it: a jump has to scroll this
    // exact state, and the bar needs to read its position back to display the page.
    val staggeredState = rememberLazyStaggeredGridState()
    val gridState = rememberLazyGridState()

    // What the back arrow falls back to when the caller passes no [onBack]. The dispatcher
    // is the same thing the system back gesture would have done, so a missed argument now
    // behaves like back instead of doing nothing.
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val systemBack: () -> Unit = remember(backDispatcher) {
        { backDispatcher?.onBackPressed() }
    }

    // Plain remember, not rememberSaveable: a sheet that was open when the process was
    // killed should not re-open by itself on restore. Restoring an already-expanded
    // ModalBottomSheet during the first frame is also a known source of window glitches.
    var showAddTagDialog by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }

    // Feedback for the quick actions. Without this, tapping download on a post that is
    // already downloaded looked like a dead button: the queue refuses the request and
    // nothing on screen changes.
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.message) {
        val text = uiState.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text)
        viewModel.consumeMessage()
    }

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

    // The page the grid is showing, from scroll position.
    //
    // `derivedStateOf` rather than a helper that re-emits from a flow: it recomputes only
    // when one of the states it actually read changes, and reading the scroll state inside
    // the block is what registers that dependency.
    val visiblePage by remember(gridStyle) {
        derivedStateOf {
            val index = if (gridStyle == GridStyle.STAGGERED) {
                staggeredState.firstVisibleItemIndex
            } else {
                gridState.firstVisibleItemIndex
            }
            index
        }
    }
    // The bottom bar steps aside while the user reads, and comes back on any upward motion.
    // The chrome steps aside while the user reads, and comes back on any upward motion.
    val chromeHidden by rememberChromeHidden(
        scrollOffset = {
            if (gridStyle == GridStyle.STAGGERED) {
                scrollOffsetOf(
                    staggeredState.firstVisibleItemIndex,
                    staggeredState.firstVisibleItemScrollOffset,
                )
            } else {
                scrollOffsetOf(
                    gridState.firstVisibleItemIndex,
                    gridState.firstVisibleItemScrollOffset,
                )
            }
        },
        key = gridStyle,
        // Stops the end-of-list jitter from reading as an upward flick: once the grid has
        // no room ahead, its offset is bounce, not movement.
        canScrollForward = {
            if (gridStyle == GridStyle.STAGGERED) {
                staggeredState.canScrollForward
            } else {
                gridState.canScrollForward
            }
        },
    )

    // The index the grid is scrolled to; the page is resolved from it against the real page
    // boundaries, which the blacklist makes shorter than the nominal page size.
    val pager = uiState.pagerState(visibleIndex = visiblePage)
    if (showPager) {
        // The top bar follows the bottom bar rather than having a direction rule of its
        // own: one gesture, one moment, two surfaces leaving together. A second tracker
        // here would let the bars disagree by a frame and look like they belonged to
        // different screens.
        PublishChrome(pager = pager, hidden = chromeHidden, topBarHidden = chromeHidden)
    }

    // Page requests from the shell's pager bar, and the scroll that completes them.
    //
    // One effect, not two. Splitting "act on the request" and "scroll where it landed"
    // would make them race over the same slot. Doing the jump and its scroll in sequence
    // removes that entirely.
    //
    // `productionState` is read through `rememberUpdatedState`: this effect is launched once
    // and then suspended, so a plain capture of `uiState` would freeze at whatever it was on
    // first composition - and every `snapshotFlow` below would observe stale values forever.
    val jumpBus = LocalPagerJumpBus.current
    val latestState by rememberUpdatedState(uiState)
    LaunchedEffect(showPager, jumpBus, gridStyle) {
        if (!showPager) return@LaunchedEffect
        jumpBus.requests.collect { target ->
            viewModel.goToPage(target)

            // Wait until the fetch the jump may have started has finished *and* the list has
            // grown past the start of the target page. Reading the loaded page boundaries is
            // the honest signal: a lazy layout only knows about new items after it lays them
            // out, and scrolling before that clamps to the old count and leaves the user in
            // place while the bar claims a new page.
            snapshotFlow {
                val state = latestState
                val count = if (gridStyle == GridStyle.STAGGERED) {
                    staggeredState.layoutInfo.totalItemsCount
                } else {
                    gridState.layoutInfo.totalItemsCount
                }
                Triple(state.isPageLoading, count, state.pageStarts.containsKey(target))
            }.first { (loading, count, hasBoundary) ->
                !loading && hasBoundary && count > viewModel.indexOfPageStart(target)
            }

            val index = viewModel.indexOfPageStart(target)
            if (gridStyle == GridStyle.STAGGERED) {
                staggeredState.scrollToItem(index)
            } else {
                gridState.scrollToItem(index)
            }
        }
    }

    // Height of the top bar plus the active-filter strip, measured rather than assumed: the
    // chip row only exists while a filter is active, so the number changes at runtime.
    var headerHeightPx by remember { mutableIntStateOf(0) }

    // The header is drawn at y = 0 with no window inset, so it has to reserve the status
    // bar itself while it is on screen. Measured rather than assumed, because the inset
    // varies by device, cutout and orientation.
    val density = LocalDensity.current
    val statusBarInsetPx = with(density) {
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding().roundToPx()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        // No Scaffold top bar: a Scaffold reserves its top bar's height for ever, and this
        // one has to leave the layout while the user scrolls. The header is drawn as an
        // overlay below instead, and the list's padding makes room for it.
        contentWindowInsets = WindowInsets(0),
        // The message is positioned by hand at the end of the content instead of through
        // the Scaffold slot: the default host sits on the bottom edge, where the floating
        // pager bar covers it.
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // How far the list drops while the header is on screen.
            //
            // *Both* heights: the header occupies real space at the top rather than floating
            // over the content, so reserving only the system inset left the bar's own 56dp
            // covering row one. It collapses to zero while the header is away, which is what
            // gives the immersive state the full screen.
            val headerShiftDp = with(LocalDensity.current) {
                statusBarInsetPx.toDp() + headerHeightPx.toDp()
            }
            // One animated fraction drives BOTH the bar's travel and the list's drop - see
            // [rememberHeaderHideFraction]. Animating them separately left a window in which
            // the bar had already left but the content had not yet moved up, which is where
            // tiles showed through where the chrome should have been.
            val hideFraction by rememberHeaderHideFraction(chromeHidden)

            // Content: the full shift while shown, collapsing to nothing as the bar leaves.
            val statusBarShift = headerShiftDp * headerShownFraction(hideFraction)

            // Where the message sits: a fraction of the window height rather than a fixed
            // dp, so it lands in the same band on a tall phone and a short one. Reads the
            // container size rather than the configuration so a multi-window or foldable
            // split gives this pane's height, not the whole screen's.
            val windowHeightDp = with(LocalDensity.current) {
                LocalWindowInfo.current.containerSize.height.toDp()
            }
            val messageTopPadding = (windowHeightDp * MESSAGE_TOP_FRACTION)
                .coerceAtLeast(Spacing.xxl)

            // While the header is away, the list must still be able to scroll *up*
            // somewhere, or the user is trapped: a short feed that exactly fills the screen
            // has no scroll room, so there is no gesture that could bring the header back -
            // and the downward pull that would have done it is claimed by pull-to-refresh
            // instead, which reloads the list and leaves the bar hidden.
            //
            // So the immersive state always carries a screen's worth of trailing scroll
            // space. It is invisible while the content is long; it only matters for the
            // short lists, which is exactly where the dead end was.
            val rescueSpaceDp = with(LocalDensity.current) {
                if (chromeHidden) headerShiftDp else 0.dp
            }

            // The grid is clipped to the space *below* the header, and its top padding is
            // scroll padding rather than layout padding.
            //
            // The clip is what makes the header behave at every scroll position, not just at
            // the top. Scroll padding alone only shifts the resting position of row one: once
            // the user is halfway down and the header comes back on an upward flick, padding
            // has nothing left to reserve against and the bar simply lands on top of whatever
            // tile is under it. Clipping the grid's viewport to start below the header means
            // the bar can never overlap a tile - the content is cut off at the bar's bottom
            // edge, which is what "the list starts under the bar" has to mean while scrolled.
            //
            // It does not slice row one at rest, because the scroll padding above already
            // places the first row below the clip line. The two work as a pair: padding puts
            // the content in the right place, the clip keeps it there.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = statusBarShift)
                    .clipToBounds(),
            ) {
                GalleryScreen(
                    uiState = uiState,
                    gridStyle = gridStyle,
                    gridSpacing = gridSpacing,
                    gridQuality = gridQuality,
                    staggeredState = staggeredState,
                    gridState = gridState,
                    rescueSpaceDp = rescueSpaceDp,
                    onRefresh = viewModel::refresh,
                    onRetry = viewModel::retry,
        onLoadMore = viewModel::loadMore,
        onLoadPrevious = viewModel::loadPreviousPage,
            // The live session key is resolved here rather than by the caller: this is the
            // only place that knows which filters are applied right now. A key captured
            // when the route was pushed would name the list from before the user's last
            // filter change, and the pager would open on that older list at an index that
            // belongs to the new one.
            onPostClick = { posts, index ->
                onPostClick(posts, index, viewModel.currentGalleryKey())
            },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onDownload = viewModel::download,
                    // Long-press targets for the two tile shortcuts; the grid opens the same
                    // pickers the detail screen does.
                    onGridFavoriteInto = viewModel::favoriteInto,
                    onGridCreateFolderAndFavorite = viewModel::createFolderAndFavorite,
                    onGridDownloadInto = viewModel::downloadInto,
                    onGridCreateCollectionAndDownload = viewModel::createCollectionAndDownload,
                    favoriteFolders = uiState.favoriteFolders,
                    downloadCollections = uiState.downloadCollections,
                    modifier = Modifier.fillMaxSize(),
                )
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
                            // Same fraction as the list's drop above, so the bar and the grid
                            // move as one surface instead of the bar snapping away first.
                            y = headerTranslation(
                                hideFraction = hideFraction,
                                headerHeightPx = headerHeightPx,
                                statusBarInsetPx = statusBarInsetPx,
                            ),
                        )
                    },
            ) {
                TopAppBar(
                    // The caller has already moved this header below the status bar; letting
                    // the bar add its own inset would reserve that height a second time as
                    // empty space inside its surface, leaving the bar floating mid-screen
                    // with the grid visible above it.
                    windowInsets = HeaderBarWindowInsets,
                    // Painted with the header's own colour, not `surface`: see [headerBarColors].
                    colors = headerBarColors(),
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
                            IconButton(onClick = onBack ?: systemBack) {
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
                            // Badge: how many filters are active, so the user can see the
                            // feed is narrowed without opening the sheet.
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

                // Part of the header, not of the content: it is navigation chrome for the
                // feed, and it disappears with it, which is where most of the reclaimed
                // space comes from when tags are active.
                if (uiState.isFiltered) {
                    ActiveFilterBar(
                        query = uiState.query,
                        filter = uiState.filter,
                        onRemoveTag = viewModel::removeTag,
                        onRemoveFilter = { viewModel.applyFilter(PostFilter.Default) },
                        // Opens the same dialog the toolbar's search action does, so a tag
                        // can be added to the current combination without leaving here.
                        onAddTag = { showAddTagDialog = true },
                    )
                }
            }

            // Drawn last so it sits above the grid and the header. Anchored a fraction of
            // the way down instead of on the bottom edge: the floating pager bar and the
            // navigation bar both live down there, and the default position put the
            // message underneath the page control.
            MessageHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(MessageHostAlignment)
                    .padding(top = messageTopPadding),
            )
        }
    }
}

/**
 * One tile with its quick actions wired to both gestures.
 *
 * Extracted so the staggered and fixed-column grids cannot drift apart: they differ only in
 * `fixedAspectRatio`, and duplicating ten parameters per branch is how one of them ends up
 * silently missing a handler.
 *
 * The index is resolved from the post rather than passed in, so the caller does not scan
 * the list once per composition of every visible tile.
 */
@Composable
private fun GalleryTile(
    post: Post,
    /**
     * Only the two per-tile flags are passed, not the whole [GalleryUiState].
     *
     * Handing the state object down meant every tile recomposed whenever anything in it
     * changed — another page arriving, the error banner, the pager position — even though
     * that tile's own inputs were untouched. Two booleans are stable, so a tile now skips
     * recomposition unless its own flags actually flip.
     */
    isFavorite: Boolean,
    downloadState: QuickDownloadState,
    quality: ImageQuality,
    onPostClick: (Post) -> Unit,
    onToggleFavorite: (Post) -> Unit,
    onDownload: (Post) -> Unit,
    onFavoriteLongPress: () -> Unit,
    onDownloadLongPress: () -> Unit,
    fixedAspectRatio: Boolean = false,
    /** Grid gutter in dp; only used to size the image request. */
    gridSpacing: Int = 8,
    /**
     * Position of this tile in the list, handed to the prefetch queue so a screenful loads
     * top-to-bottom rather than in whatever order the tiles happened to compose.
     */
    order: Int = 0,
) {
    PostCard(
        post = post,
        fixedAspectRatio = fixedAspectRatio,
        quality = quality,
        isFavorite = isFavorite,
        downloadState = downloadState,
        onToggleFavorite = { onToggleFavorite(post) },
        onFavoriteLongPress = onFavoriteLongPress,
        onDownload = { onDownload(post) },
        onDownloadLongPress = onDownloadLongPress,
        onClick = { onPostClick(post) },
        gridSpacing = gridSpacing,
        order = order,
    )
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
    staggeredState: LazyStaggeredGridState,
    gridState: LazyGridState,
    /**
     * Height of the system status bar, in pixels.
     *
     * Used by the caller to size the drop that keeps the list clear of the chrome; the grid
     * itself needs no top inset of its own because its viewport is already clipped to the
     * space below the header.
     */
    @Suppress("unused")
    statusBarInsetPx: Int = 0,
    /**
     * Extra trailing scroll space, in dp, added while the header is hidden.
     *
     * Its whole job is to keep an upward scroll possible. A feed that exactly fills the
     * screen has no scroll room at all, so nothing can bring the header back - and the
     * downward pull that should do it is consumed by pull-to-refresh, which reloads the list
     * and leaves the bar hidden. Reserving this space guarantees the escape gesture exists.
     */
    rescueSpaceDp: Dp = 0.dp,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    /**
     * Fetches the page above the loaded range, for a scroll to the top.
     *
     * Returns false when there is nothing above page 1 or another load owns the job, so the
     * caller knows not to wait for the list to grow.
     */
    onLoadPrevious: () -> Boolean = { false },
    onPostClick: (List<Post>, Int) -> Unit,
    /** Quick actions from a tile; no-ops keep the grid usable on screens that omit them. */
    onToggleFavorite: (Post) -> Unit = {},
    onDownload: (Post) -> Unit = {},
    onGridFavoriteInto: (Post, Long) -> Unit = { _, _ -> },
    onGridCreateFolderAndFavorite: (Post, String) -> Unit = { _, _ -> },
    onGridDownloadInto: (Post, Long) -> Unit = { _, _ -> },
    onGridCreateCollectionAndDownload: (Post, String) -> Unit = { _, _ -> },
    favoriteFolders: List<FavoriteFolder> = emptyList(),
    downloadCollections: List<DownloadCollection> = emptyList(),
    /** Pre-ticked row in the folder picker; the default bucket unless changed. */
    favoriteCurrentFolderId: Long = FavoriteFolderEntity.DEFAULT_FOLDER_ID,
    /** Pre-ticked row in the collection picker; mirrors the user's default. */
    downloadCollectionId: Long = DownloadCollectionEntity.DEFAULT_COLLECTION_ID,
    modifier: Modifier = Modifier,
) {
    val gap = gridSpacing.dp

    // Long-press on a tile's heart or download button. Holds the post being filed so the
    // sheet knows what it is acting on; null when closed.
    var pendingFavorite by remember { mutableStateOf<Post?>(null) }
    var pendingDownload by remember { mutableStateOf<Post?>(null) }

    pendingFavorite?.let { post ->
        FavoriteFolderPickerSheet(
            folders = favoriteFolders,
            currentFolderId = favoriteCurrentFolderId,
            caption = "#${post.id}",
            onDismiss = { pendingFavorite = null },
            onPick = { folderId ->
                onGridFavoriteInto(post, folderId)
                pendingFavorite = null
            },
            onCreateAndPick = { name ->
                onGridCreateFolderAndFavorite(post, name)
                pendingFavorite = null
            },
        )
    }

    pendingDownload?.let { post ->
        CollectionPickerSheet(
            collections = downloadCollections,
            selectedId = downloadCollectionId,
            fileName = ImageDownloader.fileNameFor(post.id, post.fileExtension),
            onDismiss = { pendingDownload = null },
            onPick = { collectionId ->
                onGridDownloadInto(post, collectionId)
                pendingDownload = null
            },
            onCreateAndPick = { name ->
                onGridCreateCollectionAndDownload(post, name)
                pendingDownload = null
            },
        )
    }

    // Extra bottom room so the last row can be scrolled clear of the floating pager. The
    // list still draws behind the bar - this is scroll padding, not a clipped window edge.
    val pagerScrollInset = Sizes.pagerScrollInset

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

    // ## Which tiles are on screen, for the progressive loader
    //
    // The grid is the only thing that knows this. A lazy container keeps a tile *composed*
    // for a while after it scrolls out - that buffer is what makes scrolling smooth - so a
    // tile asking "am I composed?" would say yes long after the user has moved on, and would
    // go on fetching full-resolution images for pictures nobody is looking at.
    //
    // ### Why a `derivedStateOf` State object, provided as such
    //
    // Both earlier shapes failed here and left the set permanently empty - which is what "the
    // full-quality image never arrives" looked like from the outside:
    //
    // * a `derivedStateOf` unwrapped with `by` and handed to `staticCompositionLocalOf` is
    //   read once, at composition time, by the provider - and since a static local does not
    //   drive recomposition of its readers, nothing ever read it again, so it stayed at its
    //   initial value for ever;
    // * `snapshotFlow { layoutInfo... }` never emitted more than once either - it captured
    //   the layout before the first measure and did not see later changes.
    //
    // Handing the *State* over fixes it: the tile reads `.value` itself, so that read is a
    // snapshot read like any other and the tile recomposes when the set changes. The state
    // is lazy, so it is only recomputed when a tile actually asks - which is exactly the
    // behaviour wanted: a scroll within one screenful recomputes nothing.
    //
    // The range carries a screenful of margin at each end: one screenful past the viewport
    // keeps the next from being all-blurry when a small flick brings it into view, without
    // paying to fetch the whole list. Margin in *items*, derived from what a screenful
    // holds, so the same code works for both grid styles.
    // ### Why `posts` is a key of the remember
    //
    // A `remember` block captures its inputs by value, and this lambda reads `uiState.posts`
    // to turn visible indexes into ids. Without the key, the captured list stayed frozen at
    // whatever it was when the block first ran - which on a cold start is *empty*, because
    // the grid composes before the first page arrives. The set then computed to nothing for
    // ever and no tile prefetched: "the full-quality image never arrives".
    //
    // Keying on the list rebuilds the derived state whenever a page lands, which is the only
    // time the index -> id mapping can change.
    val postsForVisibility = uiState.posts
    val visiblePostIds = remember(gridStyle, postsForVisibility) {
        derivedStateOf {
            if (gridStyle == GridStyle.STAGGERED) {
                visiblePostsOf(staggeredState.layoutInfo.visibleItemsInfo.map { it.index }, postsForVisibility)
            } else {
                visiblePostsOf(gridState.layoutInfo.visibleItemsInfo.map { it.index }, postsForVisibility)
            }
        }
    }

    // Scrolling to the top loads the page above the loaded range.
    //
    // The forward direction always had this; the backward one only had the pager's arrow
    // button. After a jump to page 500 the list held 499 and 500, so scrolling up stopped
    // dead at the top of 499 with 498 unreachable - which is the reported "it only loads one
    // page, I can reach 499 but never 498".
    //
    // Prepending shifts every item down by the number of entries added, so the scroll
    // position has to be moved by the same amount or the content the user was reading flies
    // off the bottom of the screen. Both are done in one place, right here, from the same
    // count.
    val currentOnLoadPrevious by rememberUpdatedState(onLoadPrevious)
    LaunchedEffect(gridStyle) {
        snapshotFlow {
            val firstVisible: Int
            val count: Int
            if (gridStyle == GridStyle.STAGGERED) {
                firstVisible = staggeredState.firstVisibleItemIndex
                count = staggeredState.layoutInfo.totalItemsCount
            } else {
                firstVisible = gridState.firstVisibleItemIndex
                count = gridState.layoutInfo.totalItemsCount
            }
            // Near the top, but not at item 0 itself: that is the resting state of a fresh
            // list, where there is nothing above to fetch and a request every time the user
            // bumps the edge would just be ignored by the guard.
            Triple(
                firstVisible,
                count,
                count > 0 && firstVisible <= LOAD_PREVIOUS_THRESHOLD && firstVisible > 0,
            )
        }.collect { (firstVisible, countBefore, nearTop) ->
            if (!nearTop) return@collect

            if (!currentOnLoadPrevious()) return@collect

            // The request is asynchronous; wait for the list to actually grow before
            // measuring how far the content moved.
            //
            // Bounded: a load that fails (network down) or that the view model declines
            // would otherwise leave this suspended forever, and the collector is the only
            // thing watching for the next top-of-list gesture - so the feature would die
            // silently on one bad request.
            val newCount = withTimeoutOrNull(PREVIOUS_LOAD_TIMEOUT_MILLIS) {
                snapshotFlow {
                    if (gridStyle == GridStyle.STAGGERED) {
                        staggeredState.layoutInfo.totalItemsCount
                    } else {
                        gridState.layoutInfo.totalItemsCount
                    }
                }.first { it > countBefore }
            } ?: return@collect

            // Keep the user looking at what they were looking at: the prepended entries sit
            // above the viewport, so move the viewport down by exactly that many.
            val added = newCount - countBefore
            if (added > 0) {
                val target = (firstVisible + added).coerceAtLeast(0)
                if (gridStyle == GridStyle.STAGGERED) {
                    staggeredState.scrollToItem(target)
                } else {
                    gridState.scrollToItem(target)
                }
            }
        }
    }

    // Published to the tiles so each one can tell whether it is worth fetching its
    // full-quality image - see [LocalVisiblePostIds]. Provided here, around the whole grid,
    // rather than passed down as a parameter: the tiles are several composables deep and
    // this is view state, not something any of them owns.
    CompositionLocalProvider(LocalVisiblePostIds provides visiblePostIds) {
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
                    // The status bar plus the animated shift: together they are exactly the
                    // height the list must clear at rest, and they shrink to nothing in the
                    // immersive state.
                    // No top inset: the viewport itself already starts below the header, so
                    // padding here would reserve the same space twice.
                    contentPadding = PaddingValues(
                        start = gap,
                        end = gap,
                        top = 0.dp,
                        bottom = gap + pagerScrollInset + rescueSpaceDp,
                    ),
                    verticalItemSpacing = gap,
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    // contentType lets the lazy layout skip comparing items it has already
                    // measured, which matters most when a page is appended mid-scroll.
                    //
                    // `itemsIndexed` rather than `items`: each tile needs its position to
                    // give the prefetch queue an order - see [GalleryTile].
                    itemsIndexed(
                        items = uiState.posts,
                        key = { _, post -> post.id },
                        contentType = { _, _ -> PostCardContentType },
                    ) { index, post ->
                        GalleryTile(
                            post = post,
                            isFavorite = uiState.quickActions.isFavorite(post.id),
                            downloadState = uiState.quickActions.downloadState(post.id),
                            quality = gridQuality,
                            order = index,
                            onPostClick = { tapped ->
                                onPostClick(uiState.posts, uiState.posts.indexOf(tapped))
                            },
                            onToggleFavorite = onToggleFavorite,
                            onDownload = onDownload,
                            onFavoriteLongPress = { pendingFavorite = post },
                            onDownloadLongPress = { pendingDownload = post },
                            gridSpacing = gridSpacing,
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
                    contentPadding = PaddingValues(
                        start = gap,
                        end = gap,
                        top = 0.dp,
                        bottom = gap + pagerScrollInset + rescueSpaceDp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(gap),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    items(
                        items = uiState.posts,
                        key = { it.id },
                        contentType = { PostCardContentType },
                    ) { post ->
                        GalleryTile(
                            post = post,
                            isFavorite = uiState.quickActions.isFavorite(post.id),
                            downloadState = uiState.quickActions.downloadState(post.id),
                            quality = gridQuality,
                            fixedAspectRatio = true,
                            onPostClick = { tapped ->
                                onPostClick(uiState.posts, uiState.posts.indexOf(tapped))
                            },
                            onToggleFavorite = onToggleFavorite,
                            onDownload = onDownload,
                            onFavoriteLongPress = { pendingFavorite = post },
                            onDownloadLongPress = { pendingDownload = post },
                            gridSpacing = gridSpacing,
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
}

/**
 * The ids a tile grid is showing, split into the viewport itself and the look-ahead margin.
 *
 * Takes the visible *indexes* rather than the grid state: the two lazy layouts' item info
 * types are unrelated, so the caller projects to indexes before calling in.
 *
 * The margin is the size of the visible range itself - the same "about a screenful" figure the
 * grid uses for pagination - which keeps the next screenful from being all-blurry when a
 * small flick brings it into view, without paying to fetch the whole list. It is kept
 * separate from the visible range; see [LocalVisiblePostIds] for how the difference becomes a
 * prefetch order.
 */
private fun visiblePostsOf(visibleIndexes: List<Int>, posts: List<Post>): VisiblePosts {
    if (visibleIndexes.isEmpty()) return VisiblePosts()
    val margin = visibleIndexes.size
    val onScreen = HashSet<Long>(margin * 2)
    for (i in visibleIndexes) {
        posts.getOrNull(i)?.let { onScreen += it.id }
    }
    val inMargin = HashSet<Long>(margin * 2)
    val lo = (visibleIndexes.min() - margin).coerceAtLeast(0)
    val hi = visibleIndexes.max() + margin
    for (i in lo..hi) {
        val post = posts.getOrNull(i) ?: continue
        if (post.id !in onScreen) inMargin += post.id
    }
    return VisiblePosts(onScreen = onScreen, inMargin = inMargin)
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
