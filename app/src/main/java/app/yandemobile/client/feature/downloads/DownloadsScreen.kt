package app.yandemobile.client.feature.downloads

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.core.data.DownloadCollectionRepository
import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.DownloadStatus
import app.yandemobile.client.feature.favorite.SegmentedBar
import app.yandemobile.client.ui.components.CHROME_MOVE_MILLIS
import app.yandemobile.client.ui.components.CollapsingTopHeader
import app.yandemobile.client.ui.components.EmptyView
import app.yandemobile.client.ui.components.HeaderBarWindowInsets
import app.yandemobile.client.ui.components.headerBarColors
import app.yandemobile.client.ui.components.LoadingBox
import app.yandemobile.client.ui.components.MESSAGE_TOP_FRACTION
import app.yandemobile.client.ui.components.MessageHost
import app.yandemobile.client.ui.components.MessageHostAlignment
import app.yandemobile.client.ui.components.PAGER_PAGE_SIZE
import app.yandemobile.client.ui.components.headerOffset
import app.yandemobile.client.ui.components.headerShownFraction
import app.yandemobile.client.ui.components.headerTranslation
import app.yandemobile.client.ui.components.indexOfPage
import app.yandemobile.client.ui.components.rememberChromeHidden
import app.yandemobile.client.ui.components.rememberHeaderHideFraction
import app.yandemobile.client.ui.components.rememberVisiblePage
import app.yandemobile.client.ui.components.scrollOffsetOf
import app.yandemobile.client.ui.navigation.LocalPagerJumpBus
import app.yandemobile.client.ui.navigation.PublishChrome
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

@Composable
fun DownloadsRoute(
    modifier: Modifier = Modifier,
    viewModel: DownloadsViewModel = viewModel(factory = DownloadsViewModel.factory()),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.message) {
        val message = uiState.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeMessage()
    }

    // Re-reconcile whenever this screen comes back into view, not just on first creation.
    //
    // The ViewModel outlives a trip to another tab, so an `init`-only pass would leave the
    // list stale for the most common flow of all: open the gallery app, delete a picture,
    // come back and reopen this screen. Driven off the lifecycle rather than a plain
    // LaunchedEffect so a screen that stays in the back stack does not re-probe every file
    // each time the activity is resumed for an unrelated reason.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) viewModel.reconcileWithDevice()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DownloadsScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onSelectTab = viewModel::selectTab,
        onSelectCollection = viewModel::selectCollection,
        onSetDefaultCollection = viewModel::setDefaultCollection,
        onCreateCollection = viewModel::createCollection,
        onRefreshGalleryFolders = viewModel::refreshGalleryFolders,
        onRenameCollection = viewModel::renameCollection,
        onDeleteCollection = viewModel::deleteCollection,
        onOpen = { entity -> viewModel.openInGallery(context, entity) },
        onCancel = viewModel::cancel,
        onRetry = viewModel::retry,
        onDeleteDownload = viewModel::deleteDownload,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    uiState: DownloadsUiState,
    snackbarHostState: SnackbarHostState,
    onSelectTab: (DownloadTab) -> Unit,
    onSelectCollection: (Long) -> Unit,
    /** Marks a collection as the destination for plain download taps. */
    onSetDefaultCollection: (Long) -> Unit = {},
    /**
     * Creates a collection.
     *
     * @param folderPath folder under `Pictures/` the user picked from ones already on
     *   disk, or null to derive the directory from the name as before.
     */
    onCreateCollection: (String, String?) -> Unit,
    /** Reads the existing `Pictures/` folders, called when the create dialog's picker opens. */
    onRefreshGalleryFolders: () -> Unit = {},
    onRenameCollection: (Long, String) -> Unit,
    onDeleteCollection: (Long) -> Unit,
    onOpen: (DownloadEntity) -> Unit,
    onCancel: (DownloadEntity) -> Unit,
    onRetry: (DownloadEntity) -> Unit,
    /** Deletes the row **and** the image on the device. */
    onDeleteDownload: (DownloadEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Collection management is modal and lives above the content so it survives tab swaps.
    var showCreateDialog by remember { mutableStateOf(false) }
    // Destination picked for the collection being created; null follows the name.
    var newFolderPath by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<DownloadCollection?>(null) }
    var deleting by remember { mutableStateOf<DownloadCollection?>(null) }
    // One scroll state per tab so switching tabs does not carry a position across
    // differently-sized lists, and so each tab has its own page number.
    val activeState = rememberLazyListState()
    val doneState = rememberLazyStaggeredGridState()
    val failedState = rememberLazyListState()

    // The active tab's scroll geometry, projected into two lambdas. Kept as functions so
    // the pager reads the same state the lazy layout is driving, rather than a copy that
    // could drift from it.
    val currentIndex: () -> Int = {
        when (uiState.selectedTab) {
            DownloadTab.ACTIVE -> activeState.firstVisibleItemIndex
            DownloadTab.DONE -> doneState.firstVisibleItemIndex
            DownloadTab.FAILED -> failedState.firstVisibleItemIndex
        }
    }
    val currentItemCount: () -> Int = {
        when (uiState.selectedTab) {
            DownloadTab.ACTIVE -> activeState.layoutInfo.totalItemsCount
            DownloadTab.DONE -> doneState.layoutInfo.totalItemsCount
            DownloadTab.FAILED -> failedState.layoutInfo.totalItemsCount
        }
    }
    val currentOffset: () -> Int = {
        when (uiState.selectedTab) {
            DownloadTab.ACTIVE -> activeState.firstVisibleItemScrollOffset
            DownloadTab.DONE -> doneState.firstVisibleItemScrollOffset
            DownloadTab.FAILED -> failedState.firstVisibleItemScrollOffset
        }
    }

    val visiblePage by rememberVisiblePage(
        firstVisibleItemIndex = currentIndex,
        itemCount = currentItemCount,
        key = uiState.selectedTab,
    )

    val chromeHidden by rememberChromeHidden(
        scrollOffset = { scrollOffsetOf(currentIndex(), currentOffset()) },
        key = uiState.selectedTab,
        // Stops the end-of-list jitter from reading as an upward flick: once the active
        // list has no room ahead, its offset is bounce, not movement.
        canScrollForward = {
            when (uiState.selectedTab) {
                DownloadTab.ACTIVE -> activeState.canScrollForward
                DownloadTab.DONE -> doneState.canScrollForward
                DownloadTab.FAILED -> failedState.canScrollForward
            }
        },
    )

    val pager = uiState.pagerState(visibleIndex = (visiblePage - 1) * PAGER_PAGE_SIZE)
    // Top and bottom chrome share one signal, the same way the favourites grid does: one
    // downward gesture sends both away, one upward brings both back.
    PublishChrome(pager = pager, hidden = chromeHidden, topBarHidden = chromeHidden)

    // A jump moves the active tab's scroll position. Downloads are local, so the list is
    // already complete and nothing needs fetching.
    //
    // The list size and the active tab are read through `rememberUpdatedState` rather than
    // captured from `uiState`. This effect is keyed on the bus, so it starts once - on the
    // frame before any downloads have loaded - and a captured `visible.size` would stay 0
    // forever, pinning every jump to the first item. Same reasoning as the favourites grid.
    val jumpBus = LocalPagerJumpBus.current
    val visibleCount by rememberUpdatedState(uiState.visible.size)
    val activeTab by rememberUpdatedState(uiState.selectedTab)
    LaunchedEffect(jumpBus) {
        jumpBus.requests.collect { target ->
            val index = indexOfPage(target)
                .coerceIn(0, (visibleCount - 1).coerceAtLeast(0))
            when (activeTab) {
                DownloadTab.ACTIVE -> activeState.scrollToItem(index)
                DownloadTab.DONE -> doneState.scrollToItem(index)
                DownloadTab.FAILED -> failedState.scrollToItem(index)
            }
        }
    }

    // Height of the collapsed header (top bar + collection strip + tab row), measured
    // rather than assumed: the strip and the tabs each appear and disappear on their own
    // schedule, so the number changes at runtime.
    var headerHeightPx by remember { mutableIntStateOf(0) }

    // The header is drawn at y = 0 with no window inset of its own, so it reserves the
    // status bar itself while on screen. Measured, not assumed.
    val density = LocalDensity.current
    val statusBarInsetPx = with(density) {
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding().roundToPx()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        // The top bar is an overlay below, not a Scaffold top bar: a Scaffold reserves its
        // top bar's height for ever, and this one has to leave when the user scrolls down.
        contentWindowInsets = WindowInsets(0),
        // The message host is placed by hand at the end of the content instead of through
        // this slot: the default host hugs the bottom edge, where the floating pager bar
        // and the navigation bar both sit, and it ended up drawn underneath the page control.
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Where the message sits: a fraction of the window height rather than a fixed
            // dp, so it lands in the same band on a tall phone and a short one.
            val windowHeightDp = with(LocalDensity.current) {
                LocalWindowInfo.current.containerSize.height.toDp()
            }
            val messageTopPadding = (windowHeightDp * MESSAGE_TOP_FRACTION)
                .coerceAtLeast(Spacing.xxl)

            // How far the lists drop while the header is on screen: both heights, because
            // the header occupies real space rather than floating over the content.
            val headerShiftDp = with(LocalDensity.current) {
                statusBarInsetPx.toDp() + headerHeightPx.toDp()
            }
            // One animated fraction drives BOTH the bar's travel and the lists' drop - see
            // [rememberHeaderHideFraction]. Animating them separately left a window in which
            // the bar had already left but the content had not yet moved up, which is where
            // tiles showed through where the chrome should have been.
            val hideFraction by rememberHeaderHideFraction(chromeHidden)

            // Content: the full shift while shown, collapsing to nothing as the bar leaves.
            val statusBarShift = headerShiftDp * headerShownFraction(hideFraction)

            // Trailing scroll space granted only while the header is away, so a collection
            // that exactly fills the screen still has an upward gesture available to bring
            // the header back. Without it the only thing a pull could do is refresh.
            val rescueSpaceDp = if (chromeHidden) headerShiftDp else 0.dp

            // Padded *and* clipped to the space below the header: the padding places the
            // first row, the clip keeps the bar off the tiles at every other scroll position.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = statusBarShift)
                    .clipToBounds(),
            ) {
                when {
                uiState.isLoading -> LoadingBox()

                uiState.isCollectionEmpty && !uiState.hasAnyRecords -> EmptyView(
                    message = "还没有下载。\n在图片详情页点击下载按钮即可加入队列。",
                )

                // Nothing *here*, but other collections hold downloads. Saying "you have
                // never downloaded anything" would be wrong and hide the strip above.
                uiState.isCollectionEmpty -> EmptyView(
                    message = "「${uiState.selectedCollectionName}」还没有下载。\n" +
                        "点上方切换到其他集合，或新建一个。",
                )

                else -> {
                    when (uiState.selectedTab) {
                        DownloadTab.DONE -> DoneGrid(
                            items = uiState.visible,
                            state = doneState,
                            favoriteIds = uiState.favoriteIds,
                            rescueSpaceDp = rescueSpaceDp,
                            onOpen = onOpen,
                            onDeleteDownload = onDeleteDownload,
                        )

                        DownloadTab.ACTIVE -> ActiveList(
                            items = uiState.visible,
                            state = activeState,
                            onCancel = onCancel,
                        )

                        DownloadTab.FAILED -> FailedList(
                            items = uiState.visible,
                            state = failedState,
                            onRetry = onRetry,
                            onDeleteDownload = onDeleteDownload,
                        )
                    }
                }
            }
        }

        // Drawn after the content so it sits over the lists.
        CollapsingTopHeader(
            hidden = chromeHidden,
            heightPx = { headerHeightPx = it },
            modifier = Modifier
                .fillMaxWidth()
                .offset {
                    IntOffset(
                        x = 0,
                        // Same fraction as the lists' drop above, so the bar and the content
                        // move as one surface instead of the bar snapping away first.
                        y = headerTranslation(
                            hideFraction = hideFraction,
                            headerHeightPx = headerHeightPx,
                            statusBarInsetPx = statusBarInsetPx,
                        ),
                    )
                },
        ) {
                // Same title shape as the favourites screen: a plain count, with creation
                // as the one action. Which collection is being viewed is shown by the chip
                // strip below, so the title does not have to carry it too.
                TopAppBar(
                    // The caller has already moved this header below the status bar; letting
                    // the bar add its own inset would reserve that height a second time as
                    // empty space inside its surface, leaving the bar floating mid-screen.
                    windowInsets = HeaderBarWindowInsets,
                    // Painted with the header's own colour, not `surface`: see [headerBarColors].
                    colors = headerBarColors(),
                    title = {
                        Text(
                            text = if (uiState.active.isNotEmpty()) {
                                "下载（${uiState.totalCount}）· ${uiState.active.size} 进行中"
                            } else {
                                "下载（${uiState.totalCount}）"
                            },
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = { showCreateDialog = true },
                            modifier = Modifier.testTag(TAG_COLLECTION_ADD),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "新建集合",
                                modifier = Modifier.size(Sizes.icon),
                            )
                        }
                    },
                )

                // Part of the header rather than of the content: the collection strip is
                // navigation chrome for the lists, and it costs about 48dp that the images
                // can use instead while the user is reading.
                //
                // It stays visible even when empty: it is the only way to switch back out
                // of an empty collection, and hiding it was what made an empty collection
                // look like an empty screen. It still slides with the header, so scrolling
                // does not leave it stranded over nothing.
                if (!uiState.isLoading) {
                    CollectionBar(
                        collections = uiState.collections,
                        selectedId = uiState.selectedCollectionId,
                        defaultId = uiState.defaultCollectionId,
                        onSelect = { onSelectCollection(it) },
                        onSetDefault = { onSetDefaultCollection(it) },
                        onRename = { editing = it },
                        onDelete = { deleting = it },
                    )
                }

                // The tab strip belongs to the header for the same reason the collection
                // strip does: it switches which list is shown, so it is navigation rather
                // than content. Leaving it in the scrolling area meant it stayed behind
                // while everything else slid away, and the immersive state was never quite
                // immersive - two stacked strips of chrome survived a scroll that was
                // supposed to clear the screen for the downloads themselves.
                //
                // Only shown once there is something to split up: three segments over an
                // empty screen look broken.
                //
                // Drawn with the same segmented control the favourites screen uses. A
                // Material `PrimaryTabRow` was here before, which put an underline across
                // the width and spread the labels to the edges; the two screens switch
                // between sibling lists in exactly the same way, so they should not draw
                // that switch with two different visual languages.
                if (!uiState.isLoading && !uiState.isCollectionEmpty) {
                    SegmentedBar(
                        options = DownloadTab.entries,
                        selected = uiState.selectedTab,
                        label = { it.label },
                        count = { uiState.countOf(it) },
                        onSelect = onSelectTab,
                        modifier = Modifier.testTag(TAG_DOWNLOAD_TABS),
                        testTag = { "download_tab_${it.name}" },
                    )
                }
            }

            // Drawn last so it sits above the lists and the header. Anchored a fraction of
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

    if (showCreateDialog) {
        CollectionNameDialog(
            title = "新建下载集合",
            initial = "",
            confirmLabel = "创建",
            onDismiss = {
                showCreateDialog = false
                newFolderPath = null
            },
            onConfirm = { name ->
                showCreateDialog = false
                onCreateCollection(name, newFolderPath)
                newFolderPath = null
            },
            folderPath = newFolderPath,
            onFolderPathChange = { newFolderPath = it },
            // Folders already driving a collection are left out: picking one would be
            // refused by the repository anyway, and offering a choice that cannot succeed
            // is worse than not offering it.
            availableFolders = uiState.galleryFolders.filterNot { candidate ->
                uiState.collections.any { it.folderPath == candidate }
            },
            onRequestFolders = onRefreshGalleryFolders,
        )
    }

    // Rename is only offered for real collections; the default one is fixed because its
    // folder is where every pre-collections download already lives.
    editing?.let { collection ->
        CollectionNameDialog(
            title = "重命名集合",
            initial = collection.name,
            confirmLabel = "保存",
            onDismiss = { editing = null },
            onConfirm = { name ->
                editing = null
                onRenameCollection(collection.id, name)
            },
        )
    }

    deleting?.let { collection ->
        DeleteCollectionDialog(
            collection = collection,
            onDismiss = { deleting = null },
            onConfirm = {
                deleting = null
                onDeleteCollection(collection.id)
            },
        )
    }
}

/**
 * Shared by the downloads screen and [CollectionPickerSheet], so creating a collection
 * looks and behaves the same wherever it is invoked.
 *
 * The destination row is optional and defaults to "follow the name". Callers that only
 * create a collection by name — the picker sheets reached from a tile's download button —
 * therefore render exactly the dialog they used to and need no change.
 *
 * @param folderPath folder under `Pictures/` the user picked from ones that already exist,
 *   or null to derive the directory from the name.
 * @param availableFolders existing folders offered by the picker; empty disables it.
 */
@Composable
internal fun CollectionNameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    folderPath: String? = null,
    onFolderPathChange: (String?) -> Unit = {},
    availableFolders: List<String> = emptyList(),
    onRequestFolders: () -> Unit = {},
) {
    var value by remember(initial) { mutableStateOf(initial) }
    var showFolderPicker by remember { mutableStateOf(false) }

    // Picking a folder that is already an album named the collection after itself, so the
    // name box fills in instead of asking the user to repeat a name they just pointed at.
    // `Pictures/qq` becoming a collection literally called `qq` is the whole intent: the
    // folder *is* the collection, not a container to be created inside one.
    //
    // Still editable, and only fills while the field is empty or still holds a name this
    // picker put there — retyping a name and then changing the destination must not have
    // the name silently overwritten.
    var autoNamed by remember(initial) { mutableStateOf(initial.isBlank()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = {
                        value = it
                        // Typing is the user taking ownership of the name, so stop
                        // tracking the folder from here on.
                        autoNamed = false
                    },
                    singleLine = true,
                    label = { Text("名称") },
                    // No character filter: illegal path characters are sanitised when the
                    // directory name is derived, so the user can type anything and still
                    // get a usable collection.
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TAG_COLLECTION_NAME_FIELD),
                )

                DestinationRow(
                    folderPath = folderPath,
                    name = value,
                    onClickPick = {
                        // Refresh on open: the folder may have appeared or vanished since
                        // the dialog was created.
                        onRequestFolders()
                        showFolderPicker = true
                    },
                    onClear = {
                        // Back to a name-derived directory, so the name becomes the
                        // user's to type again.
                        onFolderPathChange(null)
                        autoNamed = true
                        value = ""
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value) },
                enabled = value.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )

    if (showFolderPicker) {
        GalleryFolderPickerDialog(
            folders = availableFolders,
            selected = folderPath,
            onPick = { picked ->
                onFolderPathChange(picked)
                // The folder already names the album, so it names the collection too:
                // `Pictures/qq` becomes a collection called `qq` with no typing. Only
                // fills a name nobody chose — an existing custom name is left alone.
                if (autoNamed) {
                    value = picked
                }
                showFolderPicker = false
            },
            onDismiss = { showFolderPicker = false },
        )
    }
}

/**
 * "Where does this collection save to?", answered beside the name.
 *
 * The default is stated explicitly (`Pictures/<name>`) rather than left blank, because
 * "which folder will this end up in" is the question the dialog exists to answer and the
 * answer follows what the user is typing.
 */
@Composable
private fun DestinationRow(
    folderPath: String?,
    name: String,
    onClickPick: () -> Unit,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "保存到",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                // Mirrors what the repository will actually write: the derived name is
                // sanitised there too, so the preview is the truthful one rather than the
                // raw text box contents.
                text = previewPath(folderPath, name),
                style = MaterialTheme.typography.bodyMedium,
                color = if (folderPath != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        if (folderPath != null) {
            TextButton(
                onClick = onClear,
                modifier = Modifier.testTag(TAG_COLLECTION_FOLDER_CLEAR),
            ) {
                // "恢复默认目录", not "默认": the button clears a custom folder and falls
                // back to the derived one, and a bare "默认" read as "apply the default"
                // with no hint that it was a reset.
                Text("恢复默认目录")
            }
        }
        TextButton(
            onClick = onClickPick,
            modifier = Modifier.testTag(TAG_COLLECTION_FOLDER_PICK),
        ) {
            Text("选择")
        }
    }
}

/**
 * The destination to show under the name field.
 *
 * Runs the name through the same sanitiser the repository uses, so "壁纸/夏天" previews as
 * `Pictures/壁纸 夏天` — the folder that will really be created — instead of a path that
 * cannot exist. Falls back to a placeholder while the field is still empty, so the row does
 * not blink between "Pictures/Collection" and "Pictures/<名称>".
 */
private fun previewPath(folderPath: String?, name: String): String {
    if (folderPath != null) return "Pictures/$folderPath"
    if (name.isBlank()) return "Pictures/<名称>"
    return "Pictures/" + DownloadCollectionRepository.sanitizeStorageName(name)
}

/**
 * Picks one of the folders that already exist under `Pictures/`.
 *
 * Only existing folders are listed — the point of the dialog is to reuse an album the user
 * already has, so there is nothing to type here. A folder claimed by another collection is
 * shown disabled: it is real, and hiding it would make the user think the scan missed it.
 */
@Composable
private fun GalleryFolderPickerDialog(
    folders: List<String>,
    selected: String?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择已有文件夹") },
        text = {
            if (folders.isEmpty()) {
                Text(
                    text = "Pictures 下还没有可选的文件夹。\n" +
                        "直接新建集合即可，图片会保存到 Pictures/<名称>。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                LazyColumn(modifier = Modifier.testTag(TAG_COLLECTION_FOLDER_DIALOG)) {
                    items(items = folders, key = { it }) { folder ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(folder) }
                                .padding(vertical = Spacing.sm)
                                .testTag("collection_folder_$folder"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Pictures/$folder",
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (folder == selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (folder == selected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(Sizes.iconSmall),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun DeleteCollectionDialog(
    collection: DownloadCollection,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除「${collection.name}」？") },
        text = {
            // Explicit about the files surviving: the single most likely worry here is
            // "will this delete my pictures".
            Text(
                "其中的 ${collection.count} 条下载记录会移回全部下载。\n\n" +
                    "已经下载的图片文件不会被删除，仍保留在相册的 Pictures/${collection.storageName} 目录中。",
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** Queued and running items, with a progress bar for the one actually transferring. */
@Composable
private fun ActiveList(
    items: List<DownloadEntity>,
    state: LazyListState,
    onCancel: (DownloadEntity) -> Unit,
) {
    if (items.isEmpty()) {
        EmptyView("没有正在进行的下载")
        return
    }

    LazyColumn(
        state = state,
        modifier = Modifier
            .fillMaxSize()
            .testTag(TAG_DOWNLOAD_ACTIVE_LIST),
        contentPadding = PaddingValues(
            start = GRID_GAP,
            end = GRID_GAP,
            top = Spacing.xs,
            // Room for the floating pager; the list still draws behind it.
            bottom = GRID_GAP + Sizes.pagerScrollInset,
        ),
        verticalArrangement = Arrangement.spacedBy(GRID_GAP),
    ) {
        // Keyed by the (postId, collectionId) pair: the same post may be downloading into
        // another collection at the same time, and a postId-only key would make two
        // distinct rows collide.
        items(items = items, key = { it.listKey() }) { entity ->
            Surface(
                shape = Radius.cardShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Thumbnail(entity = entity, modifier = Modifier.size(56.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entity.fileName,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                        )
                        Text(
                            text = when (entity.downloadStatus) {
                                DownloadStatus.PENDING -> "等待中"
                                DownloadStatus.RUNNING -> "${entity.progress}%"
                                else -> ""
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (entity.downloadStatus == DownloadStatus.RUNNING) {
                            LinearProgressIndicator(
                                progress = { entity.progress / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = Spacing.xs),
                            )
                        }
                    }

                    IconButton(
                        onClick = { onCancel(entity) },
                        modifier = Modifier.testTag("download_cancel_${entity.postId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "取消下载",
                            modifier = Modifier.size(Sizes.iconSmall),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Finished items, laid out exactly like the favourites grid.
 *
 * Two columns of natural-aspect tiles at a 4dp gutter, matching
 * [app.yandemobile.client.feature.favorite.FavoriteScreen]. The two screens show the same
 * kind of thing — images the user chose to keep — so a 3-column square grid here made
 * switching between them feel like switching apps.
 */
@Composable
private fun DoneGrid(
    items: List<DownloadEntity>,
    state: LazyStaggeredGridState,
    /** Posts that are also favourited; drawn as a filled heart on the tile. */
    favoriteIds: Set<Long>,
    /** Extra trailing scroll space while the header is hidden, so it can be summoned back. */
    rescueSpaceDp: Dp = 0.dp,
    onOpen: (DownloadEntity) -> Unit,
    onDeleteDownload: (DownloadEntity) -> Unit,
) {
    if (items.isEmpty()) {
        EmptyView("还没有下载完成的图片")
        return
    }

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        state = state,
        modifier = Modifier
            .fillMaxSize()
            .testTag(TAG_DOWNLOAD_GRID),
        contentPadding = PaddingValues(
            start = GRID_GAP,
            end = GRID_GAP,
            // No top inset: the viewport already starts below the header.
            top = GRID_GAP,
            // Room for the floating pager, plus the rescue space while the header is away.
            bottom = GRID_GAP + Sizes.pagerScrollInset + rescueSpaceDp,
        ),
        verticalItemSpacing = GRID_GAP,
        horizontalArrangement = Arrangement.spacedBy(GRID_GAP),
    ) {
        items(items = items, key = { it.listKey() }) { entity ->
            Box {
                Surface(
                    onClick = { onOpen(entity) },
                    shape = Radius.cardShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    // Remembered on the url, not rebuilt per composition. A fresh request
                    // object is a fresh cache key to Coil, so scrolling would restart the
                    // decode and the crossfade on every frame that recomposed the tile.
                    val context = LocalContext.current
                    val request = remember(entity.previewUrl) {
                        ImageRequest.Builder(context)
                            .data(entity.previewUrl)
                            .crossfade(true)
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = entity.fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            // The tile keeps the image's own proportions, the same way a
                            // favourite tile does. Falls back to square when the row predates
                            // the dimensions being recorded.
                            .aspectRatio(entity.tileRatio),
                    )
                }

                // Two badges in the top-left corner: the download tick, and — when the
                // post is also favourited — a filled heart beside it. Both states are
                // facts about the same image, so they belong together rather than on
                // opposite corners.
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TileBadge(contentDescription = "已下载") {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(BADGE_ICON_SIZE),
                        )
                    }

                    if (entity.postId in favoriteIds) {
                        TileBadge(contentDescription = "已收藏") {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(BADGE_ICON_SIZE),
                            )
                        }
                    }
                }

                // Removal moved to the top-right so it does not sit on top of the badge.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(BADGE_SIZE)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { onDeleteDownload(entity) }
                        .testTag("download_remove_${entity.postId}"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        // "From device", not "from list": the button now removes the
                        // image itself, and a label that understated it would be worse
                        // than the accidental deletion it invites.
                        contentDescription = "从手机删除",
                        tint = Color.White,
                        modifier = Modifier.size(BADGE_ICON_SIZE),
                    )
                }
            }
        }
    }
}

/**
 * One round badge on a finished tile.
 *
 * The scrim is what keeps it legible over both light and dark images; the content is left
 * to the caller so a tick and a heart share the same shape and position.
 */
@Composable
private fun TileBadge(
    contentDescription: String,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(BADGE_SIZE)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * Aspect ratio to draw a download tile at.
 *
 * Clamped the same way the gallery clamps its tiles: an extreme panorama or a very tall
 * image would otherwise take over a column and push everything else off screen.
 */
private val DownloadEntity.tileRatio: Float
    get() = if (width > 0 && height > 0) {
        (width.toFloat() / height.toFloat()).coerceIn(0.6f, 1.8f)
    } else {
        1f
    }

/** Failed and cancelled items, each with the reason and a retry action. */
@Composable
private fun FailedList(
    items: List<DownloadEntity>,
    state: LazyListState,
    onRetry: (DownloadEntity) -> Unit,
    onDeleteDownload: (DownloadEntity) -> Unit,
) {
    if (items.isEmpty()) {
        EmptyView("没有失败的下载")
        return
    }

    LazyColumn(
        state = state,
        modifier = Modifier
            .fillMaxSize()
            .testTag(TAG_DOWNLOAD_FAILED_LIST),
        contentPadding = PaddingValues(
            start = GRID_GAP,
            end = GRID_GAP,
            top = Spacing.xs,
            // Room for the floating pager; the list still draws behind it.
            bottom = GRID_GAP + Sizes.pagerScrollInset,
        ),
        verticalArrangement = Arrangement.spacedBy(GRID_GAP),
    ) {
        items(items = items, key = { it.listKey() }) { entity ->
            Surface(
                shape = Radius.cardShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Thumbnail(entity = entity, modifier = Modifier.size(48.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entity.fileName,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                        )
                        Text(
                            // The reason is shown rather than a generic "failed": knowing
                            // whether it timed out or was throttled changes what to do next.
                            text = entity.errorMessage ?: "下载失败",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    IconButton(
                        onClick = { onRetry(entity) },
                        modifier = Modifier.testTag("download_retry_${entity.postId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "重试",
                            modifier = Modifier.size(Sizes.iconSmall),
                        )
                    }

                    IconButton(onClick = { onDeleteDownload(entity) }) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "删除记录",
                            modifier = Modifier.size(Sizes.iconSmall),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Thumbnail(entity: DownloadEntity, modifier: Modifier = Modifier) {
    // Same reason as the grid tile: a request rebuilt per composition is a new cache key,
    // which makes the progress list re-decode its thumbnails on every progress tick.
    val context = LocalContext.current
    val request = remember(entity.previewUrl) {
        ImageRequest.Builder(context)
            .data(entity.previewUrl)
            .crossfade(true)
            .build()
    }

    Surface(
        shape = Radius.cardShape,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier,
    ) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * Gutter between tiles and rows on this screen.
 *
 * [Spacing.xs], not a new 4dp literal: the favourites screen uses the same value for its
grid, and a shared token is what keeps the two screens from drifting apart again.
 */
private val GRID_GAP = Spacing.xs

/**
 * Size of the corner badges on a finished tile.
 *
 * Matches [app.yandemobile.client.feature.gallery.components.PostCard]'s quick-action size,
 * so a downloaded tile's marks look like the gallery's rather than like a second design.
 */
private val BADGE_SIZE = 32.dp
private val BADGE_ICON_SIZE = 18.dp

const val TAG_COLLECTION_ADD = "download_collection_add"
const val TAG_COLLECTION_NAME_FIELD = "download_collection_name_field"

/** Opens the picker of folders that already exist under `Pictures/`. */
const val TAG_COLLECTION_FOLDER_PICK = "download_collection_folder_pick"

/** Drops a picked folder and goes back to deriving the directory from the name. */
const val TAG_COLLECTION_FOLDER_CLEAR = "download_collection_folder_clear"

/** The existing-folders dialog itself; rows are tagged `collection_folder_<name>`. */
const val TAG_COLLECTION_FOLDER_DIALOG = "download_collection_folder_dialog"
const val TAG_DOWNLOAD_TABS = "download_tabs"
const val TAG_DOWNLOAD_ACTIVE_LIST = "download_active_list"
const val TAG_DOWNLOAD_GRID = "download_grid"
const val TAG_DOWNLOAD_FAILED_LIST = "download_failed_list"
