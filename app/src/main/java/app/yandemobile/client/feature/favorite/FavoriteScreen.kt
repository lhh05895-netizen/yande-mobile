package app.yandemobile.client.feature.favorite

import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.core.data.FavoriteArtist
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.util.ImageDownloader
import app.yandemobile.client.feature.downloads.CollectionPickerSheet
import app.yandemobile.client.feature.gallery.components.PostCard
import app.yandemobile.client.ui.components.CHROME_MOVE_MILLIS
import app.yandemobile.client.ui.components.CollapsingTopHeader
import app.yandemobile.client.ui.components.EmptyView
import app.yandemobile.client.ui.components.HeaderBarWindowInsets
import app.yandemobile.client.ui.components.headerBarColors
import app.yandemobile.client.ui.components.LoadingBox
import app.yandemobile.client.ui.components.StatusBarScrim
import app.yandemobile.client.ui.components.PAGER_PAGE_SIZE
import app.yandemobile.client.ui.components.PagerUiState
import app.yandemobile.client.ui.components.indexOfPage
import app.yandemobile.client.ui.components.pageCountOf
import app.yandemobile.client.ui.components.rememberChromeHidden
import app.yandemobile.client.ui.components.rememberHeaderHideFraction
import app.yandemobile.client.ui.components.rememberVisiblePage
import app.yandemobile.client.ui.components.scrollOffsetOf
import app.yandemobile.client.ui.components.headerOffset
import app.yandemobile.client.ui.components.headerShownFraction
import app.yandemobile.client.ui.components.headerTranslation
import app.yandemobile.client.ui.components.MESSAGE_TOP_FRACTION
import app.yandemobile.client.ui.components.MessageHost
import app.yandemobile.client.ui.components.MessageHostAlignment
import app.yandemobile.client.ui.navigation.LocalPagerJumpBus
import app.yandemobile.client.ui.navigation.PublishChrome
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

@Composable
fun FavoriteRoute(
    onPostClick: (List<Post>, Int) -> Unit,
    onArtistClick: (FavoriteArtist) -> Unit = {},
    modifier: Modifier = Modifier,
    /** Which rendition grid tiles request; comes from the user's setting. */
    gridQuality: ImageQuality = ImageQuality.SAMPLE,
    viewModel: FavoriteViewModel = viewModel(factory = FavoriteViewModel.factory()),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    FavoriteScreen(
        uiState = uiState,
        gridQuality = gridQuality,
        onQueryChange = viewModel::onQueryChange,
        onSelectFolder = viewModel::selectFolder,
        onCreateFolder = viewModel::createFolder,
        onRenameFolder = viewModel::renameFolder,
        onDeleteFolder = viewModel::deleteFolder,
        onMoveToFolder = viewModel::moveToFolder,
        onRemove = viewModel::remove,
        onDownload = viewModel::download,
        onDownloadInto = viewModel::downloadInto,
        onCreateCollectionAndDownload = viewModel::createCollectionAndDownload,
        onSetDefaultFolder = viewModel::setDefaultFolder,
        onMessageShown = viewModel::consumeMessage,
        onPostClick = onPostClick,
        onSelectCategory = viewModel::selectCategory,
        onArtistClick = onArtistClick,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoriteScreen(
    uiState: FavoriteUiState,
    gridQuality: ImageQuality,
    onQueryChange: (String) -> Unit,
    onSelectFolder: (Long) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameFolder: (Long, String) -> Unit,
    onDeleteFolder: (Long) -> Unit,
    onMoveToFolder: (Long, Long) -> Unit,
    onRemove: (Post) -> Unit,
    onMessageShown: () -> Unit,
    onPostClick: (List<Post>, Int) -> Unit,
    onSelectCategory: (FavoriteCategory) -> Unit,
    /** Opens an artist's detail screen; only reachable from the artist tab. */
    onArtistClick: (FavoriteArtist) -> Unit = {},
    modifier: Modifier = Modifier,
    /** Quick download from a tile. */
    onDownload: (Post) -> Unit = {},
    /** Long press on a tile's download button; destination chosen in a sheet. */
    onDownloadInto: (Post, Long) -> Unit = { _, _ -> },
    onCreateCollectionAndDownload: (Post, String) -> Unit = { _, _ -> },
    /** Marks a folder as the destination for plain heart taps. */
    onSetDefaultFolder: (Long) -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }

    // The grid's scroll state lives here so the pager can both read the visible page from
    // it and move it when a jump is requested. It is
    // the same state the LazyStaggeredGrid would otherwise create internally, so scroll
    // behaviour (fling, overscroll, saved position) is unchanged.
    //
    // One state per tab, never shared. The two lists hold different content and different
    // lengths, so carrying a position across the switch would land the user mid-list on a
    // collection they had not scrolled, and each tab needs its own page number anyway.
    val gridState = rememberLazyStaggeredGridState()
    val artistGridState = rememberLazyStaggeredGridState()
    val jumpBus = LocalPagerJumpBus.current

    // Only the pending action lives here; the repository still owns the write.
    var pendingMove by remember { mutableStateOf<Post?>(null) }
    var pendingRemoval by remember { mutableStateOf<Post?>(null) }
    var pendingRename by remember { mutableStateOf<FavoriteFolder?>(null) }
    var pendingDelete by remember { mutableStateOf<FavoriteFolder?>(null) }
    var showCreateFolder by remember { mutableStateOf(false) }
    // Long press on a tile's download button; the heart is absent on this screen.
    var pendingDownload by remember { mutableStateOf<Post?>(null) }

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

    LaunchedEffect(uiState.message) {
        val message = uiState.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onMessageShown()
    }

    pendingMove?.let { post ->
        PostActionsDialog(
            post = post,
            folders = uiState.folders,
            currentFolderId = uiState.folderByPost[post.id]
                ?: FavoriteFolderEntity.DEFAULT_FOLDER_ID,
            onPick = { folderId ->
                onMoveToFolder(post.id, folderId)
                pendingMove = null
            },
            onRemove = {
                pendingMove = null
                pendingRemoval = post
            },
            onDismiss = { pendingMove = null },
        )
    }

    pendingRemoval?.let { post ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("取消收藏？") },
            text = { Text("将从收藏中移除 #${post.id}") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRemove(post)
                        pendingRemoval = null
                    }
                ) { Text("移除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) { Text("取消") }
            },
        )
    }

    pendingRename?.let { folder ->
        NameFolderDialog(
            title = "重命名收藏夹",
            initial = folder.name,
            onConfirm = { name ->
                onRenameFolder(folder.id, name)
                pendingRename = null
            },
            onDismiss = { pendingRename = null },
        )
    }

    pendingDelete?.let { folder ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除「${folder.name}」？") },
            text = {
                Text("其中的 ${folder.count} 个收藏会移回「全部收藏」，不会被删除。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteFolder(folder.id)
                        pendingDelete = null
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }

    if (showCreateFolder) {
        NameFolderDialog(
            title = "新建收藏夹",
            initial = "",
            onConfirm = { name ->
                onCreateFolder(name)
                showCreateFolder = false
            },
            onDismiss = { showCreateFolder = false },
        )
    }

    // Which list the pager is describing. The artist tab scrolls its own grid, so reading
    // the picture grid's state there reported page 1 for ever and made every button a no-op.
    val showingArtists = uiState.category == FavoriteCategory.ARTISTS
    val activeGridState = if (showingArtists) artistGridState else gridState
    // Per-tab list size, used by both the visible page and the jump clamp below.
    val activeItemCount = if (showingArtists) uiState.artists.size else uiState.posts.size

    // The page the grid is showing, derived from scroll position. Keyed on what is actually
    // on screen: switching tabs or folders replaces the list, which resets to page 1.
    val visiblePage by rememberVisiblePage(
        firstVisibleItemIndex = { activeGridState.firstVisibleItemIndex },
        itemCount = { activeGridState.layoutInfo.totalItemsCount },
        key = if (showingArtists) uiState.artists else uiState.posts,
    )

    val chromeHidden by rememberChromeHidden(
        scrollOffset = {
            scrollOffsetOf(
                activeGridState.firstVisibleItemIndex,
                activeGridState.firstVisibleItemScrollOffset,
            )
        },
        key = if (showingArtists) uiState.artists else uiState.posts,
        // Stops the end-of-list jitter from reading as an upward flick: once the grid has
        // no room ahead, its offset is bounce, not movement.
        canScrollForward = { activeGridState.canScrollForward },
    )

    // One page source per tab: pictures have their own pager (local, 40 per page) and so do
    // the saved artists. Both are entirely local collections, so neither has anything to
    // fetch and the full list is already in memory.
    val pager = if (showingArtists) {
        val artistPages = pageCountOf(uiState.artists.size)
        PagerUiState(
            currentPage = visiblePage.coerceAtMost(artistPages),
            totalPages = artistPages,
            hasPrevious = visiblePage > 1,
            hasNext = visiblePage < artistPages,
            lastLoadedPage = artistPages,
        )
    } else {
        uiState.pagerState(visibleIndex = (visiblePage - 1) * PAGER_PAGE_SIZE)
    }
    // Top and bottom chrome share one signal: a single downward gesture sends both away,
    // and a single upward one brings both back. They are the same kind of surface - a strip
    // that costs images without showing any - so letting them disagree would only look
    // like one of them was stuck.
    PublishChrome(pager = pager, hidden = chromeHidden, topBarHidden = chromeHidden)

    // A jump only ever moves the scroll position here: both collections are entirely local,
    // so there is nothing to fetch and the full list is already in memory.
    //
    // The count and the target grid are read through `rememberUpdatedState`, not captured
    // from `uiState`. `LaunchedEffect(jumpBus)` is keyed on the bus, which never changes -
    // so the collecting coroutine starts once, on the frame where the list is still empty,
    // and a plain `uiState.posts.size` would be frozen at 0 forever. `coerceIn(0, 0)` then
    // pinned every jump to item 0, which is why "next page" did nothing from page 1 but
    // appeared to work once the user had scrolled forward by hand.
    //
    // The tab matters too: jumping while the artist tab is showing must move the artist
    // grid, not the picture grid that is not in the tree.
    val itemCount by rememberUpdatedState(activeItemCount)
    val targetGridState by rememberUpdatedState(activeGridState)
    LaunchedEffect(jumpBus) {
        jumpBus.requests.collect { target ->
            val index = indexOfPage(target)
                .coerceIn(0, (itemCount - 1).coerceAtLeast(0))
            targetGridState.scrollToItem(index)
        }
    }

    // Height of the collapsed header (top bar + folder strip + search row), measured rather
    // than assumed: the folder strip disappears while loading, and the search field only
    // occupies a row while it is open.
    var headerHeightPx by remember { mutableIntStateOf(0) }

    // The header is drawn at y = 0 with no window inset of its own, so it reserves the
    // status bar itself while on screen. Measured, not assumed.
    val density = LocalDensity.current
    val statusBarInsetPx = with(density) {
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding().roundToPx()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        // The top bar is drawn as an overlay below instead of as a Scaffold top bar, because
        // a Scaffold reserves its top bar's height for ever and this one has to leave the
        // layout when the user scrolls down.
        contentWindowInsets = WindowInsets(0),
        // The message host is placed by hand at the end of the content instead of through
        // this slot: the default host hugs the bottom edge, where the floating pager bar
        // and the navigation bar both sit, and it ended up drawn underneath the page control.
    ) { innerPadding ->
        // `density` is the one already read above for the status-bar inset; the container
        // height is a second `LocalWindowInfo` read, so it is resolved once here rather
        // than at the single conversion site below.
        val windowInfo = LocalWindowInfo.current

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // How far the list drops while the header is on screen: both heights, because
            // the header occupies real space at the top rather than floating over it.
            val headerShiftDp = with(density) {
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
            // container size so a split-screen or foldable pane gets its own height.
            val windowHeightDp = with(density) {
                windowInfo.containerSize.height.toDp()
            }
            val messageTopPadding = (windowHeightDp * MESSAGE_TOP_FRACTION)
                .coerceAtLeast(Spacing.xxl)

            // Trailing scroll space granted only while the header is away.
            //
            // A folder that exactly fills the screen has no scroll room at all, so no
            // upward gesture exists that could bring the header back - and the downward pull
            // that should do it is taken by pull-to-refresh. This guarantees the escape
            // gesture is always available, and disappears the moment the header returns.
            val rescueSpaceDp = if (chromeHidden) headerShiftDp else 0.dp

            // Padded *and* clipped to the space below the header.
            //
            // The padding is what puts the first row below the bar at rest; the clip is what
            // keeps the bar off the tiles at every other scroll position. Padding alone only
            // shifts where row one comes to rest - once the user is halfway down and the bar
            // returns on an upward flick, there is no padding left to reserve against and the
            // bar simply lands on whatever tile is under it.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = statusBarShift)
                    .clipToBounds(),
            ) {
                when {
                    uiState.isLoading -> LoadingBox()

                    // The artist side is checked first: its empties are different from the
                    // picture side's, and a screen with no favourites but three followed
                    // artists must not claim to be empty.
                    uiState.category == FavoriteCategory.ARTISTS -> {
                        if (uiState.isArtistEmpty) {
                            EmptyView(message = EMPTY_ARTISTS_MESSAGE)
                        } else {
                            ArtistGrid(
                                artists = uiState.artists,
                                gridQuality = gridQuality,
                                gridState = artistGridState,
                                onArtistClick = onArtistClick,
                            )
                        }
                    }

                    uiState.isEmpty -> EmptyView(
                        message = "还没有收藏。\n在图片详情页点击爱心即可收藏。",
                    )

                    uiState.isNoMatch -> EmptyView(
                        message = "没有匹配「${uiState.query}」的收藏",
                    )

                    uiState.isFolderEmpty -> EmptyView(
                        message = "这个收藏夹还是空的。\n长按图片可以把它移动到这里。",
                    )

                    else -> {
                        // Position by id rather than by scanning the list inside the item
                        // block: `indexOf` is a linear search, so the old version was
                        // quadratic in the number of favourites and re-ran it on every
                        // scroll frame. Favourites have no cap, so that is the one path that
                        // got worse as the collection grew. The map is built once per list.
                        val indexById = remember(uiState.posts) {
                            uiState.posts.withIndex()
                                .associate { (index, post) -> post.id to index }
                        }

                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Fixed(2),
                            state = gridState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag(TAG_FAVORITE_GRID),
                            // Tightened from Spacing.sm: the grid is the content, and every
                            // dp of gutter costs a sliver of a visible image. No top inset -
                            // the viewport already starts below the header.
                            contentPadding = PaddingValues(
                                start = FAVORITE_GRID_GAP,
                                end = FAVORITE_GRID_GAP,
                                top = 0.dp,
                                bottom = FAVORITE_GRID_GAP +
                                    Sizes.pagerScrollInset +
                                    rescueSpaceDp,
                            ),
                            verticalItemSpacing = FAVORITE_GRID_GAP,
                            horizontalArrangement = Arrangement.spacedBy(FAVORITE_GRID_GAP),
                        ) {
                            items(items = uiState.posts, key = { it.id }) { post ->
                                val index = indexById[post.id] ?: 0
                                PostCard(
                                    post = post,
                                    quality = gridQuality,
                                    // Prefetch in list order, top to bottom.
                                    order = index,
                                    // Both badges are shown here. The heart is always filled
                                    // on this screen — that is the point of the screen —
                                    // but drawing it is what tells the user the state at a
                                    // glance instead of leaving them to infer it from the
                                    // page they are on, and it keeps the tile identical to
                                    // the one in the gallery and downloads grids.
                                    isFavorite = true,
                                    downloadState = uiState.quickActions.downloadState(post.id),
                                    // Tapping the filled heart un-favourites, which is what
                                    // a filled heart means everywhere else in the app. The
                                    // dialog is skipped here: the tile itself is the
                                    // confirmation, and it disappears immediately.
                                    onToggleFavorite = { onRemove(post) },
                                    onDownload = { onDownload(post) },
                                    onDownloadLongPress = { pendingDownload = post },
                                    onClick = { onPostClick(uiState.posts, index) },
                                    // Long press moves the post between folders. Removal is
                                    // not offered here: the detail screen's heart already
                                    // does it, and two ways to delete invites accidents.
                                    onLongClick = { pendingMove = post },
                                )
                            }
                        }
                    }
                }
            }

            // Drawn after the content so it sits over the grid.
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
                    // The title follows the visible tab. It used to be the picture count
                    // unconditionally, so standing on the artist tab it read "收藏（0）"
                    // while a row of artist cards filled the screen below - a number that
                    // described the list the user was not looking at.
                    title = {
                        Text(
                            when (uiState.category) {
                                FavoriteCategory.PICTURES ->
                                    "收藏（${uiState.allPosts.size}）"

                                FavoriteCategory.ARTISTS ->
                                    "作者收藏（${uiState.artistCount}）"
                            }
                        )
                    },
                    actions = {
                        // Folders belong to the picture collection; the artist side has no
                        // equivalent, so the action is hidden rather than shown disabled.
                        // Leaving it visible created a folder the user could not then find
                        // - the folder strip is not drawn on the artist tab either.
                        if (uiState.category == FavoriteCategory.PICTURES) {
                            IconButton(
                                onClick = { showCreateFolder = true },
                                modifier = Modifier.testTag(TAG_NEW_FOLDER),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = "新建收藏夹",
                                    modifier = Modifier.size(Sizes.icon),
                                )
                            }
                        }
                    },
                )

                // Category switch: pictures versus artists. Sits inside the header rather
                // than in the content so it collapses with the bar above it - it is
                // navigation chrome, not something to keep on screen while examining an
                // image - and it is always present, even on an empty collection, because
                // the artist side may have entries while the picture side does not.
                CategoryBar(
                    selected = uiState.category,
                    pictureCount = uiState.allPosts.size,
                    artistCount = uiState.artistCount,
                    onSelect = onSelectCategory,
                )

                // Part of the header, not of the content: the folder strip is navigation
                // chrome for the grid - it answers "which bucket am I looking at" - and it
                // costs about 48dp at two columns. Hiding it with the top bar is what makes
                // the reclaimed space add up.
                //
                // It is shown whenever there is something to show in it. Gating it on "has
                // any favourite" made a folder the user had just created invisible until
                // they also saved a post into it, which read as the creation having failed.
                //
                // Only on the picture side: folders and searching are concepts of the
                // favourites grid. An artist collection has neither, so showing them there
                // would offer controls that act on a list the user is not looking at.
                if (!uiState.isLoading && uiState.category == FavoriteCategory.PICTURES) {
                    // One row: the folder chips, plus a search affordance at the end.
                    //
                    // The search box used to be a permanent row of its own, costing a full
                    // 56dp even while empty - which is most of the time. Collapsing it to
                    // an icon that grows into a field on tap gives those pixels back to the
                    // grid, and the field still opens automatically whenever a query is
                    // already active (for example after a rotation).
                    FolderBar(
                        folders = uiState.folders,
                        selectedId = uiState.selectedFolderId,
                        defaultFolderId = uiState.defaultFolderId,
                        query = uiState.query,
                        // No favourites means nothing to search, so the affordance is
                        // hidden rather than opening a field over an empty screen.
                        showSearch = !uiState.isEmpty,
                        onSelect = onSelectFolder,
                        onSetDefaultFolder = onSetDefaultFolder,
                        onRename = { pendingRename = it },
                        onDelete = { pendingDelete = it },
                        onQueryChange = onQueryChange,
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
 * Folder strip, plus a search affordance that expands into a field.
 *
 * Tapping a chip selects it. The selected custom folder grows a small chevron inside its own
 * chip, which opens the rename/delete menu; the default folder has no menu because neither
 * action applies to it.
 *
 * The search field occupies its own row only while it is in use. The rest of the time it is
 * a single icon at the end of the chip row, which keeps the grid one row taller on screen - 
 * this screen exists to show images, and a permanently empty text box is the most expensive
 * piece of chrome it can carry.
 */
@Composable
private fun FolderBar(
    folders: List<FavoriteFolder>,
    selectedId: Long,
    /** Folder a plain heart tap files into; marked with a filled star. */
    defaultFolderId: Long,
    query: String,
    showSearch: Boolean,
    onSelect: (Long) -> Unit,
    onSetDefaultFolder: (Long) -> Unit,
    onRename: (FavoriteFolder) -> Unit,
    onDelete: (FavoriteFolder) -> Unit,
    onQueryChange: (String) -> Unit,
) {
    // Which folder's menu is open. Hoisted out of the item so opening one closes any other
    // and the state survives the row recycling items off screen.
    var menuFor by remember { mutableStateOf<FavoriteFolder?>(null) }
    // Open from the start when a query is already active, so the field that produced the
    // current results is visible rather than hidden behind an icon.
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val expanded = searchExpanded || query.isNotEmpty()

    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = Spacing.md, vertical = FOLDER_ROW_VERTICAL_PADDING),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                modifier = Modifier
                    .weight(1f)
                    .testTag(TAG_FOLDER_ROW),
            ) {
                items(items = folders, key = { it.id }) { folder ->
                    FolderChip(
                        folder = folder,
                        isSelected = folder.id == selectedId,
                        menuOpen = menuFor?.id == folder.id,
                        isDefault = folder.id == defaultFolderId,
                        onSelect = { onSelect(folder.id) },
                        onSetDefault = { onSetDefaultFolder(folder.id) },
                        onOpenMenu = { menuFor = folder },
                        onCloseMenu = { menuFor = null },
                        onRename = onRename,
                        onDelete = onDelete,
                    )
                }
            }

            if (showSearch && !expanded) {
                IconButton(
                    onClick = { searchExpanded = true },
                    modifier = Modifier
                        .padding(end = Spacing.xs)
                        .testTag(TAG_SEARCH_TOGGLE),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "搜索收藏的标签",
                        modifier = Modifier.size(Sizes.iconSmall),
                    )
                }
            }
        }

        if (expanded) {
            SearchField(
                query = query,
                onQueryChange = onQueryChange,
                onCollapse = {
                    onQueryChange("")
                    searchExpanded = false
                },
            )
        }
    }
}

/** One folder chip. Split out so [FolderBar] stays readable. */
@Composable
private fun FolderChip(
    folder: FavoriteFolder,
    isSelected: Boolean,
    menuOpen: Boolean,
    isDefault: Boolean,
    onSelect: () -> Unit,
    onSetDefault: () -> Unit,
    onOpenMenu: () -> Unit,
    onCloseMenu: () -> Unit,
    onRename: (FavoriteFolder) -> Unit,
    onDelete: (FavoriteFolder) -> Unit,
) {
    // The menu affordance only exists on the chip the user has already selected. That keeps
    // the row at one control per folder - a trailing button on every chip cost about as much
    // width as the folder name - while still giving the menu a visible handle instead of a
    // hidden gesture.
    val showMenuHandle = isSelected && !folder.isDefault

    Box {
        FilterChip(
            selected = isSelected,
            onClick = onSelect,
            label = {
                Text(
                    text = if (folder.count > 0) "${folder.name} ${folder.count}" else folder.name,
                )
            },
            trailingIcon = when {
                showMenuHandle -> {
                    {
                        Icon(
                            imageVector = Icons.Filled.ArrowDropDown,
                            contentDescription = "管理「${folder.name}」",
                            modifier = Modifier
                                .size(InputChipDefaults.IconSize)
                                .clickable { onOpenMenu() }
                                .testTag("folder_menu_${folder.id}"),
                        )
                    }
                }

                // A filled star marks the default; a faint check invites tapping to make
                // this folder the default. Both live in the same slot so the chip never
                // changes width as the default moves between folders.
                //
                // Wrapped in a tight circular target rather than left as a bare clickable
                // Icon: Material inflates an icon inside a chip to a 48dp touch target,
                // which covered most of the chip and sent taps intended for "show this
                // folder" to "make it the default".
                else -> {
                    {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(STAR_TOUCH_SIZE)
                                .clip(CircleShape)
                                .clickable(enabled = !isDefault) { onSetDefault() }
                                .testTag("folder_default_${folder.id}"),
                        ) {
                            Icon(
                                imageVector = if (isDefault) {
                                    Icons.Filled.Star
                                } else {
                                    Icons.Filled.Check
                                },
                                contentDescription = if (isDefault) {
                                    "默认收藏夹"
                                } else {
                                    "设为默认收藏夹"
                                },
                                tint = if (isDefault) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                },
                                modifier = Modifier.size(InputChipDefaults.IconSize),
                            )
                        }
                    }
                }
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primary,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier.testTag("folder_${folder.id}"),
        )

        if (menuOpen && !folder.isDefault) {
            DropdownMenu(expanded = true, onDismissRequest = onCloseMenu) {
                DropdownMenuItem(
                    text = { Text("重命名") },
                    onClick = {
                        onCloseMenu()
                        onRename(folder)
                    },
                )
                DropdownMenuItem(
                    text = { Text("删除") },
                    onClick = {
                        onCloseMenu()
                        onDelete(folder)
                    },
                )
            }
        }
    }
}

/**
 * Single-line search field for the favourites list.
 *
 * Collapses back to an icon when cleared, so the row it occupies is only paid for while the
 * user is actually searching.
 */
@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onCollapse: () -> Unit,
) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text("搜索收藏的标签") },
        singleLine = true,
        leadingIcon = {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                modifier = Modifier.size(Sizes.iconSmall),
            )
        },
        trailingIcon = {
            // Clearing always collapses: an empty field would otherwise be a full row of
            // nothing, which is the cost this layout exists to avoid.
            IconButton(onClick = onCollapse) {
                Icon(
                    imageVector = Icons.Filled.Clear,
                    contentDescription = "收起搜索",
                    modifier = Modifier.size(Sizes.iconSmall),
                )
            }
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.md),
    )
}

/**
 * Actions for one favourited post: file it elsewhere, or drop it.
 *
 * Removal is kept here rather than on the tile itself so the grid has a single long-press
 * target; the confirmation step lives in the caller.
 */
@Composable
private fun PostActionsDialog(
    post: Post,
    folders: List<FavoriteFolder>,
    currentFolderId: Long,
    onPick: (Long) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("#${post.id}") },
        text = {
            Column {
                Text(
                    text = "移动到收藏夹",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                folders.forEach { folder ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(folder.id) }
                            .padding(vertical = Spacing.sm),
                    ) {
                        Text(
                            text = if (folder.id == currentFolderId) {
                                "✓ ${folder.name}"
                            } else {
                                folder.name
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (folder.id == currentFolderId) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onRemove) {
                Text("取消收藏", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NameFolderDialog(
    title: String,
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    val canSubmit = name.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            TextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text("收藏夹名称") },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (canSubmit) onConfirm(name) },
                enabled = canSubmit,
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

const val TAG_FAVORITE_GRID = "favorite_grid"
const val TAG_FOLDER_ROW = "favorite_folder_row"
const val TAG_NEW_FOLDER = "favorite_new_folder"
const val TAG_SEARCH_TOGGLE = "favorite_search_toggle"

/**
 * Gutter between favourite tiles.
 *
 * Deliberately smaller than [Spacing.sm]: this screen's whole job is showing saved images,
 * and an 8dp gutter on both sides of every cell eats about a centimetre of usable width at
 * two columns. [Spacing.xs] still separates tiles without the grid reading as one block —
 * and the downloads screen uses the same token for the same reason, which is what keeps the
 * two grids looking like one app.
 */
private val FAVORITE_GRID_GAP = Spacing.xs

/**
 * Vertical breathing room around the folder chip strip.
 *
 * Halved from [Spacing.xs]. The chips already carry their own internal padding, so the
 * extra outer gap only pushed the grid further down the screen without improving
 * separation.
 */
private val FOLDER_ROW_VERTICAL_PADDING = 2.dp

/**
 * Hit area for the default-marker inside a folder chip.
 *
 * Deliberately smaller than Material's 48dp minimum touch target: that minimum is what made
 * the star swallow most of the chip and turn "show this folder" taps into "make it the
 * default". 24dp is still comfortable when aimed at, and leaves the label tappable.
 * Mirrors the download screen's chip so the two behave identically.
 */
private val STAR_TOUCH_SIZE = 24.dp
