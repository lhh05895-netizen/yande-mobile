package app.yandemobile.client.feature.artist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import app.yandemobile.client.core.data.FavoriteArtist
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.util.ImageDownloader
import app.yandemobile.client.feature.downloads.CollectionPickerSheet
import app.yandemobile.client.feature.favorite.FavoriteFolderPickerSheet
import app.yandemobile.client.feature.favorite.StyleTagChip
import app.yandemobile.client.feature.gallery.components.PostCard
import app.yandemobile.client.ui.components.CollapsingTopHeader
import app.yandemobile.client.ui.components.EmptyView
import app.yandemobile.client.ui.components.HeaderBarWindowInsets
import app.yandemobile.client.ui.components.headerBarColors
import app.yandemobile.client.ui.components.headerOffset
import app.yandemobile.client.ui.components.headerShownFraction
import app.yandemobile.client.ui.components.headerTranslation
import app.yandemobile.client.ui.components.LoadingBox
import app.yandemobile.client.ui.components.MessageHost
import app.yandemobile.client.ui.components.MessageHostAlignment
import app.yandemobile.client.ui.components.indexOfPage
import app.yandemobile.client.ui.components.rememberChromeHidden
import app.yandemobile.client.ui.components.rememberHeaderHideFraction
import app.yandemobile.client.ui.components.scrollOffsetOf
import app.yandemobile.client.ui.navigation.LocalPagerJumpBus
import app.yandemobile.client.ui.navigation.PublishChrome
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

/**
 * A followed artist's own screen.
 *
 * One scrolling list holds both the header (cover, notes, counts) and the works grid, so the
 * header scrolls away as the user browses instead of permanently claiming a third of the
 * screen. The header is an item in the grid, not a separate column above it.
 */
@Composable
fun ArtistDetailRoute(
    artistId: Long,
    artistName: String,
    onBack: () -> Unit,
    onPostClick: (List<Post>, Int) -> Unit,
    modifier: Modifier = Modifier,
    gridQuality: ImageQuality = ImageQuality.SAMPLE,
    viewModel: ArtistDetailViewModel = viewModel(
        factory = ArtistDetailViewModel.factory(artistId, artistName),
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    ArtistDetailScreen(
        uiState = uiState,
        gridQuality = gridQuality,
        onBack = onBack,
        onPostClick = onPostClick,
        onLoadMore = viewModel::loadNextPage,
        onGoToPage = viewModel::goToPage,
        onRetry = viewModel::retry,
        onOpenCoverPicker = viewModel::openCoverPicker,
        onDismissCoverPicker = viewModel::dismissCoverPicker,
        onChooseCover = viewModel::chooseCover,
        onAddStyleTag = viewModel::addStyleTag,
        onRemoveStyleTag = viewModel::removeStyleTag,
        onUnfollow = viewModel::unfollow,
        onMessageShown = viewModel::consumeMessage,
        onMarkSeen = viewModel::markArtistSeen,
        onToggleFavorite = viewModel::toggleFavorite,
        onDownload = viewModel::download,
        onFavoriteInto = viewModel::favoriteInto,
        onCreateFolderAndFavorite = viewModel::createFolderAndFavorite,
        onDownloadInto = viewModel::downloadInto,
        onCreateCollectionAndDownload = viewModel::createCollectionAndDownload,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistDetailScreen(
    uiState: ArtistDetailUiState,
    gridQuality: ImageQuality,
    onBack: () -> Unit,
    onPostClick: (List<Post>, Int) -> Unit,
    onLoadMore: () -> Unit,
    /** Fetches [page] for the pager; pages already in memory are scrolled to instead. */
    onGoToPage: (Int) -> Unit,
    onRetry: () -> Unit,
    onOpenCoverPicker: () -> Unit,
    onDismissCoverPicker: () -> Unit,
    onChooseCover: (Post) -> Unit,
    onAddStyleTag: (String) -> Unit,
    onRemoveStyleTag: (String) -> Unit,
    onUnfollow: () -> Unit,
    onMessageShown: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Records this artist as seen, clearing the update badge on the favourites card.
     *
     * Called from an effect keyed on the screen's presence, not from the ViewModel's load:
     * the ViewModel survives navigation, so a load-time hook only ever fired on the first
     * visit and the dot could never be dismissed on any later one.
     */
    onMarkSeen: () -> Unit = {},
    /** Toggles the heart on a work's tile; goes through the favourite/download gate. */
    onToggleFavorite: (Post) -> Unit = {},
    /** Queues a work's tile for download into the default collection. */
    onDownload: (Post) -> Unit = {},
    /** Long press on a tile's heart: file the work into an explicit folder. */
    onFavoriteInto: (Post, Long) -> Unit = { _, _ -> },
    /** The picker's "new folder" path. */
    onCreateFolderAndFavorite: (Post, String) -> Unit = { _, _ -> },
    /** Long press on a tile's download button: queue into an explicit collection. */
    onDownloadInto: (Post, Long) -> Unit = { _, _ -> },
    /** The picker's "new collection" path. */
    onCreateCollectionAndDownload: (Post, String) -> Unit = { _, _ -> },
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmUnfollow by remember { mutableStateOf(false) }
    var showAddTag by remember { mutableStateOf(false) }

    // Opening this screen *is* seeing the artist's works, so the update badge clears here.
    //
    // Keyed on Unit rather than on the artist: this runs once per entry into the composition,
    // which is once per visit to the screen. That is the right granularity - the ViewModel
    // (and its back stack entry) outlive a trip to another tab, so a load-time hook would
    // fire only on the first visit and leave the dot lit on every return.
    LaunchedEffect(Unit) { onMarkSeen() }

    // Long-press on a tile's heart or download button. Holds the post being filed so the
    // sheet knows what it is acting on; null when closed. Same two slots the gallery grid
    // keeps, so the gesture does the same thing on both screens.
    var pendingFavorite by remember { mutableStateOf<Post?>(null) }
    var pendingDownload by remember { mutableStateOf<Post?>(null) }

    // Hoisted here rather than inside the grid so the screen can derive a page number from
    // it and move it when the pager asks for a jump - the same arrangement the favourites
    // grid uses.
    val gridState = rememberLazyStaggeredGridState()

    // The first item actually on screen. `derivedStateOf` so the page number only recomposes
    // the bar when the index changes rather than on every scroll frame.
    val visibleIndex by remember {
        derivedStateOf { gridState.firstVisibleItemIndex }
    }

    // Page numbers come from the ViewModel, which recorded where each server page actually
    // landed. They used to be derived here by dividing the grid index by the pager's
    // screen-chunk size, which ignored both the 40-row page size actually requested and the
    // full-span header item at index 0 - so a 400-work artist reported a single page, and
    // every jump landed a row short.
    val pager = uiState.pagerState(visibleIndex = visibleIndex)

    // The top bar follows the grid the same way every other scrolling screen's does:
    // scrolling down gives its ~56dp of height back to the pictures, scrolling up brings it
    // straight back.
    //
    // This screen previously published `hidden = false` unconditionally, which is why the
    // sheet of chrome looked broken here rather than merely absent: the shell still slid
    // the *bottom* bar away on a downward fling, while this screen's top bar stayed put. Two
    // strips answering "is the user reading?" with different answers is what read as
    // flicker, and it also left the header cover image sliding under a bar that was meant
    // to have left.
    val chromeHidden by rememberChromeHidden(
        scrollOffset = {
            scrollOffsetOf(
                gridState.firstVisibleItemIndex,
                gridState.firstVisibleItemScrollOffset,
            )
        },
        // Keyed on the artist's name rather than on the post list: appending a page replaces
        // `posts` (and would restart the tracker mid-scroll, snapping the bar back in), while
        // the name is fixed for the whole life of this screen - it comes from the route, so
        // unlike `artist` it is never null while the favourite row is still loading.
        key = uiState.artistName,
        // Stops the end-of-list jitter from reading as an upward flick: once the grid has
        // no room ahead, its offset is bounce, not movement. This matters more here than
        // elsewhere because the header is item 0 - a short artist has nothing below it to
        // scroll, and the bar would otherwise pop in and out against the end of the list.
        canScrollForward = { gridState.canScrollForward },
    )

    // Top and bottom chrome share one signal, exactly as on the gallery, favourites and
    // ranking screens: one downward gesture sends both away, one upward brings both back.
    PublishChrome(pager = pager, hidden = chromeHidden, topBarHidden = chromeHidden)

    // A jump asks the ViewModel for the page first and only then moves the scroll position:
    // pages that are already in memory scroll immediately, and pages that are not are fetched
    // (target plus its predecessor, so scrolling back up still finds real works). Merely
    // scrolling - which is what this did - pinned every jump to the handful of pages the
    // scroll had happened to fetch, so the bar went dead past them.
    //
    // The page that is waiting for its data lives here rather than in the ViewModel: it is a
    // view concern ("scroll once this arrives") and would outlive the screen otherwise.
    var pendingJumpPage by remember { mutableStateOf<Int?>(null) }

    // Scrolls to [target] if it is loaded, and otherwise asks for it and remembers to scroll
    // when it lands. Reads the latest state through `rememberUpdatedState` because
    // `LaunchedEffect(jumpBus)` starts once, on the frame where the list is still empty; a
    // captured `uiState` would freeze at that first value forever.
    val scope = rememberCoroutineScope()
    val currentUiState by rememberUpdatedState(uiState)
    val currentOnGoToPage by rememberUpdatedState(onGoToPage)
    val jumpToPage: (Int) -> Unit = { target ->
        val index = currentUiState.indexOfPageStart(target)
        if (index != null) {
            // `+1` because item 0 is the full-span header, not a work.
            val lastIndex = (gridState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            scope.launch {
                gridState.scrollToItem((index + HEADER_ITEM_COUNT).coerceIn(0, lastIndex))
            }
        } else {
            pendingJumpPage = target
            currentOnGoToPage(target)
        }
    }

    val jumpBus = LocalPagerJumpBus.current
    LaunchedEffect(jumpBus) {
        jumpBus.requests.collect { target ->
            // Nothing fetched yet (first frame): there is no page to move to.
            if (currentUiState.pageStarts.isEmpty()) return@collect
            jumpToPage(target)
        }
    }

    // Completes a fetched jump: scrolls to the page the moment its rows arrive. Keyed on the
    // boundary map so it runs only when the list's shape actually changed.
    LaunchedEffect(uiState.pageStarts) {
        val target = pendingJumpPage ?: return@LaunchedEffect
        val index = uiState.indexOfPageStart(target) ?: return@LaunchedEffect
        val lastIndex = (gridState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
        gridState.scrollToItem((index + HEADER_ITEM_COUNT).coerceIn(0, lastIndex))
        pendingJumpPage = null
    }

    LaunchedEffect(uiState.message) {
        val message = uiState.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onMessageShown()
    }

    // Unfollowing from the overflow menu always asks first: it removes the artist and every
    // note attached to them, and there is no undo.
    if (confirmUnfollow) {
        AlertDialog(
            onDismissRequest = { confirmUnfollow = false },
            title = { Text("取消收藏「${uiState.artistName}」？") },
            text = { Text("作者信息和画风标签会一起删除。作品本身不受影响。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUnfollow = false
                        onUnfollow()
                        onBack()
                    }
                ) { Text("取消收藏") }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnfollow = false }) { Text("保留") }
            },
        )
    }

    if (showAddTag) {
        StyleTagDialog(
            onConfirm = { name ->
                onAddStyleTag(name)
                showAddTag = false
            },
            onDismiss = { showAddTag = false },
        )
    }

    // The two long-press pickers. Both are the same sheets the gallery and favourites grids
    // open, so a work's tile files itself identically wherever it is found.
    pendingFavorite?.let { post ->
        FavoriteFolderPickerSheet(
            folders = uiState.favoriteFolders,
            currentFolderId = uiState.favoriteCurrentFolderId,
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

    Scaffold(
        modifier = modifier.fillMaxSize(),
        // No Scaffold top bar, and no Scaffold insets.
        //
        // A Scaffold top bar reserves its own height for ever, so the header cover image
        // could never scroll under it - which also made the bar's appearance and
        // disappearance look like the picture *jumping* rather than the bar moving, because
        // the content was being re-padded at the same instant. The bar is drawn as an
        // overlay below instead, and the grid is shifted and clipped to match it.
        contentWindowInsets = WindowInsets(0),
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Height of the collapsed header (top bar only), measured rather than assumed.
            // Zero until the first measure, which leaves the grid untouched on frame one.
            var headerHeightPx by remember { mutableIntStateOf(0) }

            // The header is drawn at y = 0 with no window inset of its own, so it reserves
            // the status bar itself while on screen. Measured, not assumed, because the
            // inset varies by device, cutout and orientation.
            val density = LocalDensity.current
            val statusBarInsetPx = with(density) {
                WindowInsets.statusBars.asPaddingValues().calculateTopPadding().roundToPx()
            }

            // How far the content sits below the true top edge while the header is on
            // screen: both heights, because the header occupies real space at the top rather
            // than floating over it.
            val headerShiftDp = with(density) {
                statusBarInsetPx.toDp() + headerHeightPx.toDp()
            }

            // ## One animation, two surfaces
            //
            // The grid's drop and the header's travel are driven by the *same* animating
            // value, and that is the whole point of this block.
            //
            // The symptom this fixes: the header used to be offset with the plain
            // `Modifier.offset { }` lambda (instant, no animation) while the grid was
            // animated over CHROME_MOVE_MILLIS. So on a downward scroll the bar vanished in
            // one frame while the content below took another 220ms to rise into its place,
            // and for those 220ms the artwork sat visibly *above* where the bar had been -
            // reading as the picture sliding over the navigation bar. Upwards the same gap
            // ran in reverse: the bar snapped back while the grid was still sliding down,
            // so it flashed in over tiles.
            //
            // Animating a single fraction and deriving both surfaces from it removes the
            // window entirely: at every frame of the transition the bar has moved exactly as
            // far as the content beneath it, so there is never a moment when one has arrived
            // and the other has not.
            val hideFraction by rememberHeaderHideFraction(chromeHidden)

            // Content: full shift while shown, none while hidden. Derived from the same
            // fraction the bar uses - see [rememberHeaderHideFraction].
            val statusBarShift = headerShiftDp * headerShownFraction(hideFraction)

            // Trailing scroll space granted only while the header is away.
            //
            // An artist with a single short page has no scroll room at all, so no upward
            // gesture would exist to bring the bar back - and this screen has no
            // pull-to-refresh to be relied on either. The space disappears again the moment
            // the header returns.
            val rescueSpaceDp = if (chromeHidden) headerShiftDp else 0.dp

            // Padded *and* clipped to the space below the header.
            //
            // The padding is what puts the first row (the cover) below the bar at rest. The
            // clip is what keeps the bar off the pictures at every other scroll position:
            // padding alone only moves where row one comes to rest, so once the user is
            // halfway down and the bar returns on an upward flick it would simply land on
            // top of whatever tile is under it. Clipping means the grid is cut off exactly
            // at the bar's bottom edge - which is also what stops artwork from ever being
            // drawn over the status bar.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = statusBarShift)
                    .clipToBounds(),
            ) {
                when {
                    uiState.isLoading -> LoadingBox(Modifier.weight(1f))

                    uiState.errorMessage != null && uiState.posts.isEmpty() -> EmptyView(
                        message = uiState.errorMessage,
                        modifier = Modifier.weight(1f),
                    )

                    else -> WorksGrid(
                        uiState = uiState,
                        gridQuality = gridQuality,
                        gridState = gridState,
                        // Extra bottom room while the header is away, so the escape gesture
                        // always exists - see [rescueSpaceDp].
                        extraBottomSpace = rescueSpaceDp,
                        onPostClick = onPostClick,
                        onOpenCoverPicker = onOpenCoverPicker,
                        onAddStyleTag = { showAddTag = true },
                        onRemoveStyleTag = onRemoveStyleTag,
                        onLoadMore = onLoadMore,
                        onRetry = onRetry,
                        onToggleFavorite = onToggleFavorite,
                        onDownload = onDownload,
                        onFavoriteLongPress = { pendingFavorite = it },
                        onDownloadLongPress = { pendingDownload = it },
                        // `weight(1f)`, not `fillMaxSize()`: inside a Column, fillMaxSize
                        // asks for the whole parent height in addition to what is already
                        // laid out above it, so the grid would be measured against a height
                        // it does not have and lose its ability to scroll.
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Drawn after the grid so it sits over it, and translated out of the way while
            // hidden.
            //
            // Computed from [hideFraction] rather than from `chromeHidden`, so this surface
            // stays in step with the grid for the whole transition instead of teleporting on
            // the first frame and leaving the content to catch up. The two end points are
            // still owned by `headerOffset` via [headerTranslation], so this cannot drift
            // from the other screens.
            CollapsingTopHeader(
                hidden = chromeHidden,
                heightPx = { headerHeightPx = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .offset {
                        IntOffset(
                            x = 0,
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
                    // Painted with the header's own colour, not `surface`: see
                    // [headerBarColors].
                    colors = headerBarColors(),
                    title = {
                        Text(
                            text = uiState.artistName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                            )
                        }
                    },
                    actions = {
                        Box {
                            IconButton(
                                onClick = { menuOpen = true },
                                modifier = Modifier.testTag(TAG_ARTIST_MENU),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MoreVert,
                                    contentDescription = "更多",
                                    modifier = Modifier.size(Sizes.icon),
                                )
                            }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("取消收藏作者") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Delete, contentDescription = null)
                                    },
                                    onClick = {
                                        menuOpen = false
                                        confirmUnfollow = true
                                    },
                                )
                            }
                        }
                    },
                )
            }

            MessageHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(MessageHostAlignment),
            )
        }
    }

    if (uiState.coverPickerOpen) {
        CoverPickerSheet(
            posts = uiState.posts,
            currentCoverId = uiState.artist?.coverPostId,
            gridQuality = gridQuality,
            onPick = onChooseCover,
            onDismiss = onDismissCoverPicker,
        )
    }
}

/**
 * The header plus the works, in one staggered grid.
 *
 * The header is a full-span item rather than a `Scaffold` top bar: it belongs to the content
 * and should scroll away with it. `span = { GridItemSpan(maxLineSpan) }` is what lets it
 * cross both columns.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorksGrid(
    uiState: ArtistDetailUiState,
    gridQuality: ImageQuality,
    /** Hoisted so the screen can derive a page number from it and drive jumps. */
    gridState: LazyStaggeredGridState,
    onPostClick: (List<Post>, Int) -> Unit,
    onOpenCoverPicker: () -> Unit,
    onAddStyleTag: () -> Unit,
    onRemoveStyleTag: (String) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onToggleFavorite: (Post) -> Unit,
    onDownload: (Post) -> Unit,
    /** Long press on a tile's heart; the screen opens the folder picker. */
    onFavoriteLongPress: (Post) -> Unit,
    /** Long press on a tile's download button; the screen opens the collection picker. */
    onDownloadLongPress: (Post) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Trailing scroll space granted only while the top header is hidden.
     *
     * An artist with one short page has no scroll room, so there would be no upward gesture
     * that could bring the header back. This guarantees the escape gesture always exists and
     * collapses to zero the moment the header returns.
     */
    extraBottomSpace: androidx.compose.ui.unit.Dp = 0.dp,
) {
    // Paging is driven by "the last item came into view" rather than by a button. The
    // threshold is a small leading window so the next page starts loading before the user
    // hits the bottom, which is what makes the scroll feel continuous.
    val shouldLoadMore by remember {
        androidx.compose.runtime.derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= gridState.layoutInfo.totalItemsCount - PREFETCH_DISTANCE
        }
    }
    LaunchedEffect(shouldLoadMore, uiState.reachedEnd) {
        if (shouldLoadMore && !uiState.reachedEnd) onLoadMore()
    }

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        state = gridState,
        modifier = modifier
            .fillMaxSize()
            .testTag(TAG_ARTIST_WORKS_GRID),
        contentPadding = PaddingValues(
            start = Spacing.sm,
            end = Spacing.sm,
            // No top inset: the viewport already starts below the header, which is what
            // makes the cover image scroll under the bar instead of being pushed by it.
            top = Spacing.xs,
            // Room for the floating pager bar, which draws *over* this list rather than
            // below it. Without this the last row could never be scrolled clear of the bar
            // - the list would believe it had reached its end while the page control was
            // still covering the bottom of it - plus the rescue space while the header is
            // away, so the bar is always recoverable.
            bottom = Sizes.pagerScrollInset + extraBottomSpace,
        ),
        verticalItemSpacing = Spacing.sm,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        item(span = StaggeredGridItemSpan.FullLine) {
            ArtistHeader(
                artist = uiState.artist,
                artistName = uiState.artistName,
                workCount = uiState.posts.size,
                reachedEnd = uiState.reachedEnd,
                gridQuality = gridQuality,
                onOpenCoverPicker = onOpenCoverPicker,
                onAddStyleTag = onAddStyleTag,
                onRemoveStyleTag = onRemoveStyleTag,
            )
        }

        itemsIndexed(
            items = uiState.posts,
            key = { _, post -> post.id },
        ) { index, post ->
            PostCard(
                post = post,
                quality = gridQuality,
                // Prefetch in list order, top to bottom.
                order = index,
                // Both shortcuts are shown here, with the same gestures they carry in the
                // gallery and favourites grids. This grid used to pass neither, which left
                // the artist's own screen as the one place in the app where a work could be
                // opened but not saved or downloaded without leaving for the picture and
                // coming back.
                isFavorite = uiState.quickActions.isFavorite(post.id),
                downloadState = uiState.quickActions.downloadState(post.id),
                onToggleFavorite = { onToggleFavorite(post) },
                onFavoriteLongPress = { onFavoriteLongPress(post) },
                onDownload = { onDownload(post) },
                onDownloadLongPress = { onDownloadLongPress(post) },
                onClick = { onPostClick(uiState.posts, index) },
            )
        }

        if (uiState.isLoadingMore) {
            item(span = StaggeredGridItemSpan.FullLine) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(Spacing.md),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
        }

        if (uiState.errorMessage != null && uiState.posts.isNotEmpty()) {
            item(span = StaggeredGridItemSpan.FullLine) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(Spacing.md),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = uiState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onRetry) { Text("重试") }
                }
            }
        }
    }
}

/** Cover, name, counts, and the editable style notes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArtistHeader(
    artist: FavoriteArtist?,
    artistName: String,
    workCount: Int,
    reachedEnd: Boolean,
    /** Which rendition the cover requests; follows the user's 列表画质 setting. */
    gridQuality: ImageQuality,
    onOpenCoverPicker: () -> Unit,
    onAddStyleTag: () -> Unit,
    onRemoveStyleTag: (String) -> Unit,
) {
    val context = LocalContext.current
    // The cover is drawn at the full grid width, so it wants whatever the user's list
    // quality is - the same picture, at the same size, as a tile in the grid below it.
    // Requesting `sample` unconditionally ignored that setting, and a 1500px sample
    // stretched across a full-width banner was the visible result.
    val coverUrl = remember(artist?.id, gridQuality, artist?.coverPostId) {
        artist?.coverUrl(gridQuality).orEmpty()
    }

    Column(modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.sm)) {
        // Tap to change: the cover is the one element on this screen whose purpose is
        // representative rather than navigational, so it is also the affordance for
        // replacing itself.
        //
        // Wrapped in `BoxWithConstraints` so the image request can name its target size.
        // Without one, Coil decodes at the source's own dimensions and relies on the
        // decoder's downsampling - which for a full-width banner from a 1500px sample is
        // exactly how a soft, over-stretched picture happens. The measured width here is
        // the real one, in pixels, on this device.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(COVER_ASPECT)
                .clip(RoundedCornerShape(Radius.card))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onOpenCoverPicker)
                .testTag(TAG_ARTIST_COVER),
            contentAlignment = Alignment.Center,
        ) {
            if (coverUrl.isNotBlank()) {
                val density = LocalDensity.current
                val widthPx = with(density) { maxWidth.roundToPx() }
                val heightPx = with(density) { maxHeight.roundToPx() }
                val request = remember(coverUrl, widthPx, heightPx) {
                    ImageRequest.Builder(context)
                        .data(coverUrl)
                        .crossfade(true)
                        // EXACT: the bitmap is decoded for these pixels and no more, so a
                        // high-quality source is not thrown away and a low-quality one is
                        // not asked to exceed itself.
                        .size(widthPx, heightPx)
                        .precision(Precision.EXACT)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = "代表作品，点击更换",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = "点击选择代表作品",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text(
            text = artistName,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = Spacing.sm),
        )

        // Two different counts, labelled so they cannot be confused: the site-wide total
        // says how much work exists, the loaded count says how far this list has got. The
        // second is only shown while more pages remain, because once the list is complete
        // "loaded 1240 of 1240" is noise.
        val total = artist?.totalWorks ?: 0L
        val countLine = buildString {
            if (total > 0) append("全站 $total 张")
            if (!reachedEnd && workCount > 0) {
                if (isNotEmpty()) append(" · ")
                append("已载入 $workCount 张")
            }
        }
        if (countLine.isNotEmpty()) {
            Text(
                text = countLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            artist?.styleTags?.forEach { tag ->
                StyleTagChip(
                    text = tag,
                    onClick = { onRemoveStyleTag(tag) },
                )
            }
            // The add affordance is a chip in the same row rather than a separate button, so
            // it sits where the user is already looking when deciding to add one more.
            StyleTagChip(text = "+ 画风", muted = true, onClick = onAddStyleTag)
        }
    }
}

/** Style-note input. */
@Composable
private fun StyleTagDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val trimmed = input.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加画风标签") },
        text = {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    label = { Text("标签") },
                    placeholder = { Text("例如 厚涂、赛璐璐") },
                )
                Text(
                    text = "只保存在本机，不会影响 yande.re 上的标签。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.xs),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (trimmed.isNotEmpty()) onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty(),
            ) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * Picks a new cover from the works already loaded.
 *
 * Restricted to loaded works on purpose: they are known to belong to this artist, and the
 * user has seen them. Offering the whole site would let a cover point at a post the artist
 * did not draw.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CoverPickerSheet(
    posts: List<Post>,
    currentCoverId: Long?,
    /** Which rendition the options request; the same one the cover itself will use. */
    gridQuality: ImageQuality,
    onPick: (Post) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = Radius.sheetShape,
    ) {
        Column(modifier = Modifier.padding(bottom = Spacing.xl)) {
            Text(
                text = "选择代表作品",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
            )
            Text(
                text = "从已载入的作品中选择。只看封面，不会加入图片收藏。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )
            if (posts.isEmpty()) {
                Text(
                    text = "还没有载入任何作品",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(Spacing.lg),
                )
            } else {
                LazyRow(
                    contentPadding = PaddingValues(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        top = Spacing.md,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    items(items = posts, key = { it.id }) { post ->
                        val context = LocalContext.current
                        // Same rendition the cover will end up using, so the thumbnail
                        // actually previews what the user is choosing.
                        val url = remember(post.id, gridQuality) {
                            post.imageUrl(gridQuality)
                        }
                        // The tile is a fixed size, so the request can name its pixels
                        // exactly - same reasoning as the cover itself, one size down.
                        val density = LocalDensity.current
                        val request = remember(url, density) {
                            val widthPx = with(density) { OPTION_WIDTH.roundToPx() }
                            val heightPx = with(density) { OPTION_HEIGHT.roundToPx() }
                            ImageRequest.Builder(context)
                                .data(url)
                                .crossfade(true)
                                .size(widthPx, heightPx)
                                .precision(Precision.EXACT)
                                .build()
                        }
                        Box(
                            modifier = Modifier
                                .size(width = OPTION_WIDTH, height = OPTION_HEIGHT)
                                .clip(RoundedCornerShape(Radius.chip))
                                // The current cover is outlined so the sheet answers "which
                                // one is it now" without the user having to remember.
                                .border(
                                    width = 2.dp,
                                    color = if (post.id == currentCoverId) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        androidx.compose.ui.graphics.Color.Transparent
                                    },
                                    shape = RoundedCornerShape(Radius.chip),
                                )
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { onPick(post) }
                                .testTag(TAG_COVER_OPTION),
                        ) {
                            AsyncImage(
                                model = request,
                                contentDescription = "选择 #${post.id} 作为封面",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Test tags. */
const val TAG_ARTIST_COVER = "artist_detail_cover"
const val TAG_ARTIST_MENU = "artist_detail_menu"
const val TAG_ARTIST_WORKS_GRID = "artist_detail_works"
const val TAG_COVER_OPTION = "artist_cover_option"

/** Wide cinematic cover: the header's job is to set a mood, not to show a thumbnail. */
private const val COVER_ASPECT = 16f / 9f

/** Cover-picker tile. Fixed, which is why the request can name its pixels exactly. */
private val OPTION_WIDTH = 96.dp
private val OPTION_HEIGHT = 128.dp

/** How many items before the end to start fetching the next page. */
private const val PREFETCH_DISTANCE = 6

/**
 * Grid items that are not works.
 *
 * The header is one full-span item at index 0, so a page's first work sits at
 * `indexOfPage(page) + 1` rather than at the page's own offset.
 */
private const val HEADER_ITEM_COUNT = 1
