package app.yandemobile.client.feature.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.DownloadStatus
import app.yandemobile.client.ui.components.EmptyView
import app.yandemobile.client.ui.components.LoadingBox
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

    DownloadsScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onSelectTab = viewModel::selectTab,
        onOpen = { entity -> viewModel.openInGallery(context, entity) },
        onCancel = viewModel::cancel,
        onRetry = viewModel::retry,
        onRemoveRecord = viewModel::removeRecord,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    uiState: DownloadsUiState,
    snackbarHostState: SnackbarHostState,
    onSelectTab: (DownloadTab) -> Unit,
    onOpen: (DownloadEntity) -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onRemoveRecord: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (uiState.active.isNotEmpty()) {
                            "下载（${uiState.active.size} 进行中）"
                        } else {
                            "下载"
                        },
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding)) {
            when {
                uiState.isLoading -> LoadingBox()

                uiState.isEverythingEmpty -> EmptyView(
                    message = "还没有下载。\n在图片详情页点击下载按钮即可加入队列。",
                )

                else -> {
                    // Tabs only appear once there is something to split up; an empty screen
                    // with three tabs looks broken.
                    PrimaryTabRow(
                        selectedTabIndex = DownloadTab.entries.indexOf(uiState.selectedTab),
                        modifier = Modifier.testTag(TAG_DOWNLOAD_TABS),
                    ) {
                        DownloadTab.entries.forEach { tab ->
                            val count = uiState.countOf(tab)
                            Tab(
                                selected = uiState.selectedTab == tab,
                                onClick = { onSelectTab(tab) },
                                text = {
                                    Text(
                                        text = if (count > 0) "${tab.label} $count" else tab.label,
                                    )
                                },
                                modifier = Modifier.testTag("download_tab_${tab.name}"),
                            )
                        }
                    }

                    when (uiState.selectedTab) {
                        DownloadTab.DONE -> DoneGrid(
                            items = uiState.visible,
                            onOpen = onOpen,
                            onRemoveRecord = onRemoveRecord,
                        )

                        DownloadTab.ACTIVE -> ActiveList(
                            items = uiState.visible,
                            onCancel = onCancel,
                        )

                        DownloadTab.FAILED -> FailedList(
                            items = uiState.visible,
                            onRetry = onRetry,
                            onRemoveRecord = onRemoveRecord,
                        )
                    }
                }
            }
        }
    }
}

/** Queued and running items, with a progress bar for the one actually transferring. */
@Composable
private fun ActiveList(
    items: List<DownloadEntity>,
    onCancel: (Long) -> Unit,
) {
    if (items.isEmpty()) {
        EmptyView("没有正在进行的下载")
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag(TAG_DOWNLOAD_ACTIVE_LIST),
        contentPadding = PaddingValues(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        items(items = items, key = { it.postId }) { entity ->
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
                        onClick = { onCancel(entity.postId) },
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

/** Finished items, shown as a grid because that is how people look for an image again. */
@Composable
private fun DoneGrid(
    items: List<DownloadEntity>,
    onOpen: (DownloadEntity) -> Unit,
    onRemoveRecord: (Long) -> Unit,
) {
    if (items.isEmpty()) {
        EmptyView("还没有下载完成的图片")
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier
            .fillMaxSize()
            .testTag(TAG_DOWNLOAD_GRID),
        contentPadding = PaddingValues(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        items(items = items, key = { it.postId }) { entity ->
            Box {
                Surface(
                    onClick = { onOpen(entity) },
                    shape = Radius.cardShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(entity.previewUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = entity.fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                    )
                }

                IconButton(
                    onClick = { onRemoveRecord(entity.postId) },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(Sizes.touchTarget / 2),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "从列表移除",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(Sizes.iconSmall),
                    )
                }
            }
        }
    }
}

/** Failed and cancelled items, each with the reason and a retry action. */
@Composable
private fun FailedList(
    items: List<DownloadEntity>,
    onRetry: (Long) -> Unit,
    onRemoveRecord: (Long) -> Unit,
) {
    if (items.isEmpty()) {
        EmptyView("没有失败的下载")
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag(TAG_DOWNLOAD_FAILED_LIST),
        contentPadding = PaddingValues(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        items(items = items, key = { it.postId }) { entity ->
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
                        onClick = { onRetry(entity.postId) },
                        modifier = Modifier.testTag("download_retry_${entity.postId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "重试",
                            modifier = Modifier.size(Sizes.iconSmall),
                        )
                    }

                    IconButton(onClick = { onRemoveRecord(entity.postId) }) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "移除",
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
    Surface(
        shape = Radius.cardShape,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(entity.previewUrl)
                .crossfade(true)
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

const val TAG_DOWNLOAD_TABS = "download_tabs"
const val TAG_DOWNLOAD_ACTIVE_LIST = "download_active_list"
const val TAG_DOWNLOAD_GRID = "download_grid"
const val TAG_DOWNLOAD_FAILED_LIST = "download_failed_list"
