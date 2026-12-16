package app.yandemobile.client.feature.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.util.ImageDownloader
import app.yandemobile.client.feature.downloads.CollectionPickerSheet
import app.yandemobile.client.feature.favorite.FavoriteFolderPickerSheet
import app.yandemobile.client.feature.gallery.components.PostCard
import app.yandemobile.client.ui.components.EmptyView
import app.yandemobile.client.ui.components.LoadingBox
import app.yandemobile.client.ui.components.MESSAGE_TOP_FRACTION
import app.yandemobile.client.ui.components.MessageHost
import app.yandemobile.client.ui.components.MessageHostAlignment
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

@Composable
fun HistoryRoute(
    onBack: () -> Unit,
    onPostClick: (List<Post>, Int) -> Unit,
    modifier: Modifier = Modifier,
    gridQuality: ImageQuality = ImageQuality.SAMPLE,
    viewModel: HistoryViewModel = viewModel(factory = HistoryViewModel.factory()),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    HistoryScreen(
        uiState = uiState,
        gridQuality = gridQuality,
        onBack = onBack,
        onPostClick = onPostClick,
        onClearAll = viewModel::clearAll,
        onRemove = viewModel::remove,
        onToggleFavorite = viewModel::toggleFavorite,
        onDownload = viewModel::download,
        onFavoriteInto = viewModel::favoriteInto,
        onCreateFolderAndFavorite = viewModel::createFolderAndFavorite,
        onDownloadInto = viewModel::downloadInto,
        onCreateCollectionAndDownload = viewModel::createCollectionAndDownload,
        onMessageShown = viewModel::consumeMessage,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    uiState: HistoryUiState,
    gridQuality: ImageQuality,
    onBack: () -> Unit,
    onPostClick: (List<Post>, Int) -> Unit,
    onClearAll: () -> Unit,
    onRemove: (Long) -> Unit,
    /** Quick actions from a tile. */
    onToggleFavorite: (Post) -> Unit = {},
    onDownload: (Post) -> Unit = {},
    onFavoriteInto: (Post, Long) -> Unit = { _, _ -> },
    onCreateFolderAndFavorite: (Post, String) -> Unit = { _, _ -> },
    onDownloadInto: (Post, Long) -> Unit = { _, _ -> },
    onCreateCollectionAndDownload: (Post, String) -> Unit = { _, _ -> },
    onMessageShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmClear by remember { mutableStateOf(false) }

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

    LaunchedEffect(uiState.message) {
        val message = uiState.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onMessageShown()
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空浏览历史？") },
            text = { Text("只会删除本地的浏览记录，不会影响收藏和已下载的图片。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAll()
                        confirmClear = false
                    }
                ) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("浏览历史（${uiState.posts.size}）") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                actions = {
                    if (uiState.posts.isNotEmpty()) {
                        IconButton(
                            onClick = { confirmClear = true },
                            modifier = Modifier.testTag(TAG_HISTORY_CLEAR),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "清空历史",
                                modifier = Modifier.size(Sizes.icon),
                            )
                        }
                    }
                },
            )
        },
        // The message host is placed by hand at the end of the content instead of through
        // this slot: the default host hugs the bottom edge, where the floating pager bar
        // and the navigation bar both sit, and it ended up drawn underneath the page control.
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                uiState.isLoading -> LoadingBox(Modifier.padding(innerPadding))

                uiState.posts.isEmpty() -> EmptyView(
                    message = "还没有浏览记录。\n打开任意图片后会自动记录在这里。",
                    modifier = Modifier.padding(innerPadding),
                )

                else -> LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .testTag(TAG_HISTORY_GRID),
                    contentPadding = PaddingValues(Spacing.sm),
                    verticalItemSpacing = Spacing.sm,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    // Indexed rather than `items`: the tile needs its own position to hand
                    // to the pager, and `indexOf(post)` was both a linear scan per tap and
                    // wrong for duplicate content - it returns the first equal element, so
                    // a post appearing twice would have opened the earlier one.
                    itemsIndexed(items = uiState.posts, key = { _, post -> post.id }) { index, post ->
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
                            onClick = {
                                onPostClick(uiState.posts, index)
                            },
                            // Long press drops the single entry. Clearing everything lives
                            // in the app bar, so the two scopes stay clearly separate.
                            onLongClick = { onRemove(post.id) },
                        )
                    }
                }
            }

            // Drawn last so it sits above the grid. Anchored a fraction of the way down
            // instead of on the bottom edge: the pager bar and the navigation bar both
            // live down there, and the message ended up underneath them.
            val windowHeightDp = with(LocalDensity.current) {
                LocalWindowInfo.current.containerSize.height.toDp()
            }
            MessageHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(MessageHostAlignment)
                    .padding(
                        top = (windowHeightDp * MESSAGE_TOP_FRACTION)
                            .coerceAtLeast(Spacing.xxl),
                    ),
            )
        }
    }
}

const val TAG_HISTORY_GRID = "history_grid"
const val TAG_HISTORY_CLEAR = "history_clear"
