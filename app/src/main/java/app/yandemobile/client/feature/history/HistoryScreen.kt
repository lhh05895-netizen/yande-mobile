package app.yandemobile.client.feature.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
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
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.feature.gallery.components.PostCard
import app.yandemobile.client.ui.components.EmptyView
import app.yandemobile.client.ui.components.LoadingBox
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
    onMessageShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmClear by remember { mutableStateOf(false) }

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
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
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
                items(items = uiState.posts, key = { it.id }) { post ->
                    PostCard(
                        post = post,
                        quality = gridQuality,
                        isFavorite = uiState.quickActions.isFavorite(post.id),
                        downloadState = uiState.quickActions.downloadState(post.id),
                        onToggleFavorite = { onToggleFavorite(post) },
                        onDownload = { onDownload(post) },
                        onClick = {
                            onPostClick(uiState.posts, uiState.posts.indexOf(post))
                        },
                        // Long press drops the single entry. Clearing everything lives in
                        // the app bar, so the two scopes stay clearly separate.
                        onLongClick = { onRemove(post.id) },
                    )
                }
            }
        }
    }
}

const val TAG_HISTORY_GRID = "history_grid"
const val TAG_HISTORY_CLEAR = "history_clear"
