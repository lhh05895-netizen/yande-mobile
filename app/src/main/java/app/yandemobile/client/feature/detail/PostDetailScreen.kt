package app.yandemobile.client.feature.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.R
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.TagQuery
import app.yandemobile.client.core.util.ImageDownloader
import app.yandemobile.client.feature.downloads.CollectionPickerSheet
import app.yandemobile.client.feature.favorite.FavoriteFolderPickerSheet
import app.yandemobile.client.core.util.PostSharing
import app.yandemobile.client.core.util.copyTagToClipboard
import app.yandemobile.client.feature.detail.components.ZoomableImage
import app.yandemobile.client.ui.components.ErrorRetry
import app.yandemobile.client.ui.components.LoadingBox
import app.yandemobile.client.ui.components.MESSAGE_TOP_FRACTION
import app.yandemobile.client.ui.components.MessageHost
import app.yandemobile.client.ui.components.MessageHostAlignment
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing
import java.util.Calendar

@Composable
fun PostDetailRoute(
    galleryKey: String,
    startIndex: Int,
    onBack: () -> Unit,
    /** Receives the full filter to open: the gallery's existing tags plus the tapped one. */
    onTagClick: (TagQuery) -> Unit,
    modifier: Modifier = Modifier,
    /** Starting quality, taken from settings so the user's preference is honoured. */
    defaultQuality: ImageQuality = ImageQuality.SAMPLE,
    viewModel: PostDetailViewModel = viewModel(
        factory = PostDetailViewModel.factory(
            galleryKey = galleryKey,
            startIndex = startIndex,
            defaultQuality = defaultQuality,
        ),
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    PostDetailScreen(
        uiState = uiState,
        onBack = onBack,
        onPageChanged = viewModel::onPageChanged,
        onToggleQuality = viewModel::toggleQuality,
        onTagClick = { tag -> onTagClick(uiState.galleryQuery.plus(tag)) },
        onToggleFavorite = viewModel::toggleFavorite,
        onFavoriteInto = viewModel::favoriteInto,
        onCreateFolderAndFavorite = viewModel::createFolderAndFavorite,
        onDownload = viewModel::downloadCurrent,
        onDownloadInto = viewModel::downloadCurrentInto,
        onCreateCollectionAndDownload = viewModel::createCollectionAndDownload,
        onMessageShown = viewModel::consumeMessage,
        onShare = { post -> PostSharing.share(context, post) },
        onOpenSource = { url -> PostSharing.openSource(context, url) },
        onTagLongPress = { tag ->
            copyTagToClipboard(context, tag)
            viewModel.showMessage("已复制「$tag」")
        },
        modifier = modifier,
    )
}

@Composable
fun PostDetailScreen(
    uiState: PostDetailUiState,
    onBack: () -> Unit,
    onPageChanged: (Int) -> Unit,
    onToggleQuality: () -> Unit,
    onTagClick: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onFavoriteInto: (Long) -> Unit = {},
    /** Creates a favourites folder and files the current post into it. */
    onCreateFolderAndFavorite: (String) -> Unit = {},
    /** Plain tap: saves into the collection chosen in settings. */
    onDownload: () -> Unit,
    /** Long press: saves into the collection picked from the sheet. */
    onDownloadInto: (Long) -> Unit = {},
    onCreateCollectionAndDownload: (String) -> Unit = {},
    onMessageShown: () -> Unit,
    onShare: (Post) -> Unit = {},
    onOpenSource: (String) -> Unit = {},
    /** Invoked on a long press of a tag; the caller owns the clipboard write. */
    onTagLongPress: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }

    // Folder picker, opened by long-pressing the heart. Null when closed.
    var folderPickerOpen by remember { mutableStateOf(false) }

    // Collection picker, opened by long-pressing the download button.
    var collectionPickerOpen by remember { mutableStateOf(false) }

    // Opens on the bare image: the picture is the reason the screen exists, and the panel
    // covers its lower edge. A tap reveals the panel.
    var chromeVisible by remember(uiState.startIndex) { mutableStateOf(false) }

    // One-shot messages are consumed after showing so a recomposition cannot replay them.
    LaunchedEffect(uiState.message) {
        val message = uiState.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onMessageShown()
    }

    if (folderPickerOpen) {
        FavoriteFolderPickerSheet(
            folders = uiState.folders,
            currentFolderId = uiState.favoriteFolderId,
            caption = uiState.currentPost?.let { "#${it.id}" },
            onDismiss = { folderPickerOpen = false },
            onPick = { folderId ->
                onFavoriteInto(folderId)
                folderPickerOpen = false
            },
            onCreateAndPick = { name ->
                onCreateFolderAndFavorite(name)
                folderPickerOpen = false
            },
        )
    }

    // Shares the same two-gesture contract as the heart beside it: tap saves immediately,
    // hold chooses where. One control, no extra taps for the common case.
    if (collectionPickerOpen) {
        CollectionPickerSheet(
            collections = uiState.downloadCollections,
            selectedId = uiState.downloadCollectionId,
            fileName = uiState.currentPost?.let { post ->
                ImageDownloader.fileNameFor(post.id, post.fileExtension)
            },
            onDismiss = { collectionPickerOpen = false },
            onPick = { collectionId ->
                onDownloadInto(collectionId)
                collectionPickerOpen = false
            },
            onCreateAndPick = { name ->
                onCreateCollectionAndDownload(name)
                collectionPickerOpen = false
            },
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when {
            uiState.errorMessage != null && uiState.posts.isEmpty() ->
                ErrorRetry(message = uiState.errorMessage, onRetry = onBack)

            uiState.isLoading || uiState.posts.isEmpty() -> LoadingBox()

            else -> DetailPager(
                uiState = uiState,
                onPageChanged = onPageChanged,
                onTap = { chromeVisible = !chromeVisible },
            )
        }

        // The app bar follows the panel: on a bare image there should be nothing but the
        // image, not a strip of black chrome at the top.
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            DetailTopBar(
                post = uiState.currentPost,
                index = uiState.startIndex,
                total = uiState.posts.size,
                quality = uiState.quality,
                isFavorite = uiState.isFavorite,
                isDownloading = uiState.isDownloading,
        isDownloaded = uiState.isDownloaded,
                onBack = onBack,
                onToggleQuality = onToggleQuality,
                onToggleFavorite = onToggleFavorite,
                // Long press opens the folder picker. A plain tap keeps the old one-step
                // behaviour, so saving without caring about folders stays a single tap.
                onFavoriteLongPress = { if (uiState.folders.isNotEmpty()) folderPickerOpen = true },
                onDownload = onDownload,
                onDownloadLongPress = {
                    if (uiState.downloadCollections.isNotEmpty()) collectionPickerOpen = true
                },
                onShare = { uiState.currentPost?.let(onShare) },
            )
        }

        // `align` has to be on the AnimatedVisibility itself. Applied to the panel inside
        // the content lambda it is out of BoxScope, so the panel falls back to TopStart and
        // lands on top of the app bar.
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            PostMetaPanel(
                post = uiState.currentPost,
                relatedTags = uiState.relatedTags,
                onTagClick = onTagClick,
                onOpenSource = onOpenSource,
                onTagLongPress = onTagLongPress,
            )
        }

        // The message is drawn at the foot of the screen by default, but this screen fills
        // the bottom with the meta panel and the pager chrome, so it is anchored a fraction
        // of the way down instead - the same band the tab screens use.
        val windowHeightDp = with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.height.toDp()
        }
        MessageHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(MessageHostAlignment)
                .padding(
                    top = (windowHeightDp * MESSAGE_TOP_FRACTION).coerceAtLeast(Spacing.xxl),
                ),
        )
    }
}

@Composable
private fun DetailPager(
    uiState: PostDetailUiState,
    onPageChanged: (Int) -> Unit,
    onTap: () -> Unit,
) {
    val pagerState = rememberPagerState(
        initialPage = uiState.startIndex.coerceIn(0, uiState.posts.lastIndex.coerceAtLeast(0)),
        pageCount = { uiState.posts.size },
    )

    // While a page is zoomed in, the pager must stop stealing horizontal drags so the
    // user can pan to the edge of a wide image.
    var currentPageZoomed by remember { mutableStateOf(false) }

    val page by remember { derivedStateOf { pagerState.currentPage } }
    LaunchedEffect(page) { onPageChanged(page) }

    HorizontalPager(
        state = pagerState,
        userScrollEnabled = !currentPageZoomed,
        modifier = Modifier.fillMaxSize(),
        key = { index -> uiState.posts[index].id },
    ) { pageIndex ->
        val post = uiState.posts[pageIndex]
        ZoomableImage(
            post = post,
            imageUrl = post.imageUrl(uiState.quality),
            onZoomChange = { zoomed -> currentPageZoomed = zoomed },
            onTap = onTap,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTopBar(
    post: Post?,
    index: Int,
    total: Int,
    quality: ImageQuality,
    isFavorite: Boolean,
    isDownloading: Boolean,
    /** The file is already on disk; the button shows a tick instead of offering a re-download. */
    isDownloaded: Boolean,
    onBack: () -> Unit,
    onToggleQuality: () -> Unit,
    onToggleFavorite: () -> Unit,
    /** Long press on the heart; opens the folder picker. */
    onFavoriteLongPress: () -> Unit,
    onDownload: () -> Unit,
    /** Long press on the download button; opens the collection picker. */
    onDownloadLongPress: () -> Unit,
    onShare: () -> Unit,
) {
    // Visibility is animated by the caller, which also gates the meta panel so the two move
    // together.
    TopAppBar(
        title = {
            Column {
                Text(
                    text = post?.let { "#${it.id}" } ?: "",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$index/$total · ${quality.label()}",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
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
                // Tap saves to the default bucket, hold chooses a folder. Two gestures on
                // one control keeps the common case (just save it) free of extra taps
                // while still making folders reachable from the place the user saves.
                Box(
                    modifier = Modifier.combinedClickable(
                        enabled = post != null,
                        onClick = onToggleFavorite,
                        onLongClick = onFavoriteLongPress,
                    ),
                ) {
                    Icon(
                        imageVector = if (isFavorite) {
                            Icons.Filled.Favorite
                        } else {
                            Icons.Filled.FavoriteBorder
                        },
                        contentDescription = if (isFavorite) {
                            "取消收藏，长按选择收藏夹"
                        } else {
                            "收藏，长按选择收藏夹"
                        },
                        modifier = Modifier
                            .padding(Spacing.md)
                            .size(Sizes.icon),
                        tint = if (post != null) {
                            LocalContentColor.current
                        } else {
                            LocalContentColor.current.copy(alpha = 0.38f)
                        },
                    )
                }

                // Same two gestures as the heart: tap saves to the current collection,
                // hold chooses which one. Kept symmetrical so the two actions beside each
                // other do not behave differently for no reason.
                Box(
                    modifier = Modifier.combinedClickable(
                        enabled = post != null && !isDownloading,
                        onClick = onDownload,
                        onLongClick = onDownloadLongPress,
                    ),
                ) {
                    when {
                        isDownloading -> {
                            // Same slot, so the bar does not reflow while the file streams.
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(Spacing.md)
                                    .size(20.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                        }

                        // Already on disk. A tick rather than another download glyph: the
                        // file is there, and re-tapping is handled by the system (the album
                        // refuses the duplicate), so the button should not invite it.
                        // Deleting the record on the downloads screen puts this back to the
                        // download arrow on its own, because the state is observed.
                        isDownloaded -> {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "已下载",
                                modifier = Modifier
                                    .padding(Spacing.md)
                                    .size(Sizes.icon),
                                tint = LocalContentColor.current,
                            )
                        }

                        else -> {
                            Icon(
                                painter = painterResource(R.drawable.ic_download),
                                contentDescription = "下载原图，长按选择下载集合",
                                modifier = Modifier
                                    .padding(Spacing.md)
                                    .size(Sizes.icon),
                                tint = if (post != null) {
                                    LocalContentColor.current
                                } else {
                                    LocalContentColor.current.copy(alpha = 0.38f)
                                },
                            )
                        }
                    }
                }

                IconButton(onClick = onShare, enabled = post != null) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "分享",
                    )
                }

                // Text instead of an icon: material-icons-core has no image-quality glyph,
                // and the label is clearer than a mismatched icon would be.
                TextButton(onClick = onToggleQuality) {
                    Text(
                        text = quality.label(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Black.copy(alpha = 0.6f),
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
                actionIconContentColor = Color.White,
            ),
            // Under edge-to-edge the status bar sits on top of the app. Without this
            // inset the app bar would render behind it and its buttons would be
            // unreachable because the system bar swallows the touches.
            windowInsets = WindowInsets.statusBars,
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun PostMetaPanel(
    post: Post?,
    onTagClick: (String) -> Unit,
    relatedTags: List<String>,
    onOpenSource: (String) -> Unit,
    onTagLongPress: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (post == null) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            // Cap the panel so a post with dozens of tags cannot cover the image. The
            // tag rows below scroll inside this budget rather than growing upwards.
            .heightIn(max = PANEL_MAX_HEIGHT)
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(
                start = Spacing.lg,
                end = Spacing.lg,
                top = Spacing.md,
                bottom = WindowInsets.navigationBars.asPaddingValues()
                    .calculateBottomPadding() + Spacing.md,
            ),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        // Primary metadata: the numbers a browsing user actually compares between posts.
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            MetaText("评分 ${post.score}")
            MetaText("${post.width}×${post.height}")
            MetaText(post.rating.name)
        }

        // Secondary metadata. The uploader is long-pressable to copy the name but not
        // tappable: yande.re's `author` field is who uploaded the post, not who drew it,
        // and the API has no way to search by it (tag.json returns nothing for a username).
        // Making it look like a filter and then showing an empty gallery would be a dead
        // control.
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            post.author.takeIf { it.isNotBlank() }?.let { uploader ->
                Text(
                    text = "上传者 $uploader",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .clip(Radius.chipShape)
                        .combinedClickable(
                            onClick = { },
                            onLongClick = { onTagLongPress(uploader) },
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .testTag(TAG_DETAIL_UPLOADER),
                )
            }
            if (post.createdAt > 0) {
                MetaText(formatUploadDate(post.createdAt))
            }
            post.source?.let { source ->
                Text(
                    text = "查看来源",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.clickable { onOpenSource(source) },
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            // Tags can run long; cap the rows so the panel never covers the image.
            maxLines = 3,
        ) {
            post.tags.take(MAX_VISIBLE_TAGS).forEach { tag ->
                TagChip(
                    text = tag,
                    color = Color.White,
                    onClick = { onTagClick(tag) },
                    onLongClick = { onTagLongPress(tag) },
                )
            }
        }

        // Related tags come from tag/related.json and are a discovery shortcut: tapping one
        // narrows the gallery in a direction the user probably did not think of.
        if (relatedTags.isNotEmpty()) {
            Text(
                text = "相关标签",
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelSmall,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                maxLines = 2,
            ) {
                relatedTags.forEach { tag ->
                    TagChip(
                        text = tag,
                        color = MaterialTheme.colorScheme.primary,
                        onClick = { onTagClick(tag) },
                        onLongClick = { onTagLongPress(tag) },
                    )
                }
            }
        }
    }
}

/**
 * A tag pill.
 *
 * Tap opens a filtered gallery; long press copies the tag name. Copy is bound to long press
 * rather than added as a separate button because the panel already covers the image and
 * adding a control per chip would make it taller still.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TagChip(
    text: String,
    color: Color,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Surface(
        shape = Radius.chipShape,
        color = Color.White.copy(alpha = 0.14f),
        modifier = Modifier
            .clip(Radius.chipShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun MetaText(text: String) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.labelMedium,
    )
}

/** `created_at` is epoch seconds; the reader usually wants a date, not a timestamp. */
private fun formatUploadDate(epochSeconds: Long): String {
    val calendar = Calendar.getInstance().apply { timeInMillis = epochSeconds * 1000 }
    val month = (calendar.get(Calendar.MONTH) + 1).toString().padStart(2, '0')
    val day = calendar.get(Calendar.DAY_OF_MONTH).toString().padStart(2, '0')
    return "${calendar.get(Calendar.YEAR)}-$month-$day"
}

private const val MAX_VISIBLE_TAGS = 12

/**
 * Ceiling for the meta panel.
 *
 * Roughly 40% of a 1080x2400 screen: enough for the metadata rows plus three tag rows, and
 * small enough that the image stays the dominant element.
 */
private val PANEL_MAX_HEIGHT = 380.dp

/** Test tag for the uploader pill, so instrumentation can find it without matching text. */
const val TAG_DETAIL_UPLOADER = "detail_uploader"

private fun ImageQuality.label(): String = when (this) {
    ImageQuality.PREVIEW -> "预览"
    ImageQuality.SAMPLE -> "中等"
    ImageQuality.JPEG -> "高清"
    ImageQuality.ORIGINAL -> "原图"
}
