package app.yandemobile.client.feature.favorite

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.feature.gallery.components.PostCard
import app.yandemobile.client.ui.components.EmptyView
import app.yandemobile.client.ui.components.LoadingBox
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

@Composable
fun FavoriteRoute(
    onPostClick: (List<Post>, Int) -> Unit,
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
        onMessageShown = viewModel::consumeMessage,
        onPostClick = onPostClick,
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
    /** Quick download from a tile. */
    onDownload: (Post) -> Unit = {},
    onMessageShown: () -> Unit,
    onPostClick: (List<Post>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }

    // Only the pending action lives here; the repository still owns the write.
    var pendingMove by remember { mutableStateOf<Post?>(null) }
    var pendingRemoval by remember { mutableStateOf<Post?>(null) }
    var pendingRename by remember { mutableStateOf<FavoriteFolder?>(null) }
    var pendingDelete by remember { mutableStateOf<FavoriteFolder?>(null) }
    var showCreateFolder by remember { mutableStateOf(false) }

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

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("收藏（${uiState.allPosts.size}）") },
                actions = {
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
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding)) {
            // The folder strip is shown whenever there is something to show in it. Gating
            // it on "has any favourite" made a folder the user had just created invisible
            // until they also saved a post into it, which read as the creation having
            // failed.
            if (!uiState.isLoading) {
                FolderTabs(
                    folders = uiState.folders,
                    selectedId = uiState.selectedFolderId,
                    onSelect = onSelectFolder,
                    onRename = { pendingRename = it },
                    onDelete = { pendingDelete = it },
                )

                if (!uiState.isEmpty) {
                    SearchField(query = uiState.query, onQueryChange = onQueryChange)
                }
            }

            when {
                uiState.isLoading -> LoadingBox()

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
                    // Position by id rather than by scanning the list inside the item block:
                    // `indexOf` is a linear search, so the old version was quadratic in the
                    // number of favourites and re-ran it on every scroll frame. Favourites
                    // have no cap, so that is the one path that got worse as the collection
                    // grew. The map is built once per list instead.
                    val indexById = remember(uiState.posts) {
                        uiState.posts.withIndex().associate { (index, post) -> post.id to index }
                    }

                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(2),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(TAG_FAVORITE_GRID),
                        contentPadding = PaddingValues(Spacing.sm),
                        verticalItemSpacing = Spacing.sm,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        items(items = uiState.posts, key = { it.id }) { post ->
                            val index = indexById[post.id] ?: 0
                            PostCard(
                                post = post,
                                quality = gridQuality,
                                // No heart here: every tile on this screen is already a
                                // favourite, so the control would only ever un-favourite.
                                isFavorite = null,
                                downloadState = uiState.quickActions.downloadState(post.id),
                                onDownload = { onDownload(post) },
                                onClick = { onPostClick(uiState.posts, index) },
                                // Long press moves the post between folders. Removal is not
                                // offered here: the detail screen's heart already does it,
                                // and two ways to delete invites accidents.
                                onLongClick = { pendingMove = post },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Folder strip.
 *
 * Tapping selects. The selected custom folder grows a small chevron inside its own chip,
 * which opens the rename/delete menu. The default folder has no menu because neither
 * action applies to it.
 */
@Composable
private fun FolderTabs(
    folders: List<FavoriteFolder>,
    selectedId: Long,
    onSelect: (Long) -> Unit,
    onRename: (FavoriteFolder) -> Unit,
    onDelete: (FavoriteFolder) -> Unit,
) {
    // Which folder's menu is open. Hoisted out of the item so opening one closes any other
    // and the state survives the row recycling items off screen.
    var menuFor by remember { mutableStateOf<FavoriteFolder?>(null) }

    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier.testTag(TAG_FOLDER_ROW),
    ) {
        items(items = folders, key = { it.id }) { folder ->
            val isSelected = folder.id == selectedId
            // The menu affordance only exists on the chip the user has already selected.
            // That keeps the row at one control per folder - a trailing button on every
            // chip cost about as much width as the folder name - while still giving the
            // menu a visible handle instead of a hidden gesture.
            val showMenuHandle = isSelected && !folder.isDefault

            Box {
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(folder.id) },
                    label = {
                        Text(
                            text = if (folder.count > 0) {
                                "${folder.name} ${folder.count}"
                            } else {
                                folder.name
                            },
                        )
                    },
                    trailingIcon = if (showMenuHandle) {
                        {
                            Icon(
                                imageVector = Icons.Filled.ArrowDropDown,
                                contentDescription = "管理「${folder.name}」",
                                modifier = Modifier
                                    .size(InputChipDefaults.IconSize)
                                    .clickable { menuFor = folder }
                                    .testTag("folder_menu_${folder.id}"),
                            )
                        }
                    } else {
                        null
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.testTag("folder_${folder.id}"),
                )

                if (menuFor?.id == folder.id && !folder.isDefault) {
                    DropdownMenu(
                        expanded = true,
                        onDismissRequest = { menuFor = null },
                    ) {
                        DropdownMenuItem(
                            text = { Text("重命名") },
                            onClick = {
                                menuFor = null
                                onRename(folder)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("删除") },
                            onClick = {
                                menuFor = null
                                onDelete(folder)
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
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
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Filled.Clear,
                        contentDescription = "清空",
                        modifier = Modifier.size(Sizes.iconSmall),
                    )
                }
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
