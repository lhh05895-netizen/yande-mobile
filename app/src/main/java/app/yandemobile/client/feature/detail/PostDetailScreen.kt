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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import app.yandemobile.client.core.model.TagCategory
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
    /**
     * Whether to show a cheap rendition first and swap in the chosen one.
     *
     * Comes from settings and is off by default; see
     * [app.yandemobile.client.core.data.SettingsRepository.progressiveDetailLoad].
     */
    progressiveLoad: Boolean = false,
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
        progressiveLoad = progressiveLoad,
        onBack = onBack,
        onPageChanged = viewModel::onPageChanged,
        onToggleQuality = viewModel::toggleQuality,
        onTagClick = { tag -> onTagClick(uiState.galleryQuery.plus(tag)) },
        onToggleFavorite = viewModel::toggleFavorite,
        onFollowArtist = viewModel::followArtist,
        onUnfollowArtist = viewModel::unfollowArtist,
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
    /**
     * Whether to show a cheap rendition first and swap in the chosen one.
     *
     * False (the default) keeps the plain single-request load this screen has always done.
     */
    progressiveLoad: Boolean = false,
    onBack: () -> Unit,
    onPageChanged: (Int) -> Unit,
    onToggleQuality: () -> Unit,
    onTagClick: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    /** Follows the artist of the current post; the post becomes the artist's cover. */
    onFollowArtist: (String) -> Unit = {},
    /** Unfollows by artist tag name. */
    onUnfollowArtist: (String) -> Unit = {},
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
                progressiveLoad = progressiveLoad,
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
                artists = uiState.artists,
                followedArtists = uiState.followedArtists,
                onFollowArtist = onFollowArtist,
                onUnfollowArtist = onUnfollowArtist,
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
                tagCategories = uiState.tagCategories,
                artists = uiState.artists,
                followedArtists = uiState.followedArtists,
                onFollowArtist = onFollowArtist,
                onUnfollowArtist = onUnfollowArtist,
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
    /** Whether pages opt into the cheap-first, sharp-later load. */
    progressiveLoad: Boolean,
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
        // Do not compose neighbours ahead of the swipe.
        //
        // The default behaviour keeps the adjacent pages composed so a swipe is instant,
        // but every composed page starts its image load immediately. Measured on the slow
        // VPN route this app targets, opening one post fired seven simultaneous downloads of
        // 1-7MB images - which is why the page could take many seconds to become usable, and
        // why several requests were cancelled mid-flight after two seconds of transfer.
        //
        // 0 means only the settled page is composed. A swipe still loads the next image, but
        // it does so one at a time as the user actually asks for it, which is the correct
        // trade on a bandwidth-limited connection: the image on screen is no slower, and the
        // six that were downloading behind it stop competing for the same pipe.
        beyondViewportPageCount = 0,
    ) { pageIndex ->
        val post = uiState.posts[pageIndex]
        ZoomableImage(
            post = post,
            imageUrl = post.imageUrl(uiState.quality),
            onZoomChange = { zoomed -> currentPageZoomed = zoomed },
            onTap = onTap,
            // Only passed when the setting is on. This single expression is what keeps the
            // feature off by default: null means the composable does the one-request load
            // it has always done, and nothing new runs at all.
            quality = uiState.quality.takeIf { progressiveLoad },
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
    /** Artist tags of the current post; empty hides the follow action entirely. */
    artists: List<String> = emptyList(),
    followedArtists: Set<String> = emptySet(),
    onFollowArtist: (String) -> Unit = {},
    onUnfollowArtist: (String) -> Unit = {},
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
                // Placed before the heart so the three save actions read in the order the
                // user forms the intention: "this person", then "this picture", then
                // "this file". Hidden entirely when no artist tag resolved.
                ArtistFollowAction(
                    artists = artists,
                    followedArtists = followedArtists,
                    onFollow = onFollowArtist,
                    onUnfollow = onUnfollowArtist,
                )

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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PostMetaPanel(
    post: Post?,
    onTagClick: (String) -> Unit,
    relatedTags: List<String>,
    /**
     * Category per tag name, for the tags whose category is either cached or already
     * answered. Partial by design: a tag missing here is drawn exactly as it was before
     * categories existed, so a slow lookup never costs the user a chip.
     */
    tagCategories: Map<String, TagCategory>,
    /**
     * Artist tags resolved for this post; empty when it has none, or none yet.
     *
     * Used by the toolbar's follow action, not drawn here - see the note above the tag
     * groups for why it moved out of the panel.
     */
    @Suppress("UNUSED_PARAMETER") artists: List<String>,
    /** Kept in the signature so callers stay uniform; the toolbar reads them. */
    @Suppress("UNUSED_PARAMETER") followedArtists: Set<String>,
    @Suppress("UNUSED_PARAMETER") onFollowArtist: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onUnfollowArtist: (String) -> Unit,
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

        // Tags are laid out as a single scrollable line rather than a wrapping grid.
        //
        // Wrapping was tried first and it is the wrong shape for this data: yande.re tag
        // names are wildly uneven - `dress` is 5 characters, `chaos_(punishing:_gray_raven)`
        // is 31 - so a long tag took the whole width of its row and stranded a short one
        // beside an ocean of empty space, then the 3-row cap cut off whatever came third.
        // The result was three rows of ragged gaps showing six tags out of twelve.
        //
        // One row that scrolls horizontally gives every tag the same treatment: no row is
        // wasted on a single long name, the panel's height is fixed regardless of what the
        // post is tagged with, and all twelve are reachable by swiping instead of being
        // silently dropped. The panel already caps its height, and a wrapping grid fought
        // that cap for no benefit.
        // Tags are grouped by category, most identifying first, with the general tags
        // collected into one trailing row.
        //
        // Both earlier layouts were wrong for this data. A wrapping FlowRow wasted width:
        // yande.re names run from `dress` to `chaos_(punishing:_gray_raven)`, so one long
        // tag took its whole row, stranded a short one beside empty space, and the 3-row
        // cap silently dropped whatever came third - six tags shown out of twelve. A single
        // scrolling row fit everything but hid it: the row looked complete, and there was
        // no way to tell that `角色`/`作品` sat off-screen to the left.
        //
        // Grouped by the question a reader actually has - who drew this, from what,
        // of whom - in the order they would ask it, and each group is short enough to show
        // without scrolling. Anything that did overflow stays reachable, because each row
        // scrolls on its own.
        //
        // The follow-artist affordance deliberately does NOT live here. This panel has a
        // fixed height budget and the rows below already overflow it on a tag-heavy post;
        // an extra row at the top would push the artist tags themselves out of view. It is
        // in the toolbar instead, beside the other save actions - see [ArtistFollowAction].
        TagGroups(
            post = post,
            tagCategories = tagCategories,
            onTagClick = onTagClick,
            onTagLongPress = onTagLongPress,
        )

        // Related tags come from tag/related.json and are a discovery shortcut: tapping one
        // narrows the gallery in a direction the user probably did not think of.
        if (relatedTags.isNotEmpty()) {
            Text(
                text = "相关标签",
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelSmall,
            )
            // Related tags come from `tag/related.json`, which reports only a name and a
            // score, so they carry no category here. Left unlabelled rather than looked up:
            // labelling them would double the request fan-out for a row that exists to be a
            // quick way out of this post.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                items(items = relatedTags, key = { it }) { tag ->
                    TagChip(
                        text = tag,
                        color = MaterialTheme.colorScheme.primary,
                        category = null,
                        onClick = { onTagClick(tag) },
                        onLongClick = { onTagLongPress(tag) },
                    )
                }
            }
        }
    }
}

/**
 * The post's tags, split into one labelled row per known category.
 *
 * Rows appear in the order a reader would ask the question - who drew it, from what, of
 * whom - and only when that category actually has tags. A row is omitted entirely rather
 * than shown empty: the great majority of posts have no `style` tag, and an empty labelled
 * row would cost height to say nothing.
 *
 * Uncategorised tags - the general ones, plus anything still waiting on a lookup - share a
 * final unlabelled row. That is where most tags live, so it stays last and scrolls
 * horizontally rather than wrapping: it is a long list, and wrapping it would push the
 * categories that matter off the top of the panel.
 */
@Composable
private fun TagGroups(
    post: Post,
    tagCategories: Map<String, TagCategory>,
    onTagClick: (String) -> Unit,
    onTagLongPress: (String) -> Unit,
) {
    // Grouped in category order rather than in post order, and each group keeps the order
    // the server sent, so the rows are stable across page turns.
    val groups: List<Pair<TagCategory?, List<String>>> =
        remember(post.tags, tagCategories) {
            val visible = post.tags.take(MAX_VISIBLE_TAGS)
            val known = visible.groupBy { tag: String -> tagCategories[tag] }

            val labelled = TAG_GROUP_ORDER.mapNotNull { category: TagCategory ->
                val tags = known[category].orEmpty()
                if (tags.isEmpty()) null else category to tags
            }

            // Everything the server did not classify, including tags whose lookup is still
            // in flight. Grouping them by absence rather than by `GENERAL` is deliberate:
            // an unlabelled tag must not wait for the network to appear.
            val rest = visible.filter { tag: String ->
                tagCategories[tag].let { it == null || it == TagCategory.GENERAL }
            }

            if (rest.isEmpty()) {
                labelled
            } else {
                labelled + Pair<TagCategory?, List<String>>(null, rest)
            }
        }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        groups.forEach { (category, tags) ->
            if (category == null) {
                // The general row: a scrolling strip, because this is the one group that
                // routinely holds more tags than fit on one line.
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    items(items = tags, key = { it }) { tag ->
                        TagChip(
                            text = tag,
                            color = Color.White,
                            category = null,
                            onClick = { onTagClick(tag) },
                            onLongClick = { onTagLongPress(tag) },
                        )
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    // A fixed-width gutter rather than a prefix inside every chip: the
                    // label belongs to the group, not to each tag, and repeating it would
                    // spend a third of the row width saying the same word three times.
                    Text(
                        text = category.label(),
                        color = Color.White.copy(alpha = 0.55f),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.width(TAG_GROUP_LABEL_WIDTH),
                        maxLines = 1,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        items(items = tags, key = { it }) { tag ->
                            TagChip(
                                text = tag,
                                color = Color.White,
                                category = category,
                                onClick = { onTagClick(tag) },
                                onLongClick = { onTagLongPress(tag) },
                            )
                        }
                    }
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

/**
 * Toolbar action for following the post's artist.
 *
 * Renders nothing at all when [artists] is empty. That is the load-bearing rule of this
 * feature: a post with no artist tag - or one whose tags have not resolved yet - gets no
 * affordance, because the only alternative identity available (`post.author`) is the
 * uploader and following them would be wrong in a way the user could not easily notice.
 *
 * Three states rather than two, because a post can carry several artists:
 *
 *  * **none followed** - outline icon; tapping follows the only artist, or opens a menu
 *  * **all followed** - filled icon; tapping unfollows the only one, or opens a menu
 *  * **some followed** - filled icon, since the user has acted on this post
 *
 * In the toolbar rather than the meta panel: the panel has a fixed height budget that a
 * tag-heavy post already exhausts, and an extra row there would push the artist tags
 * themselves out of view.
 */
@Composable
private fun ArtistFollowAction(
    artists: List<String>,
    followedArtists: Set<String>,
    onFollow: (String) -> Unit,
    onUnfollow: (String) -> Unit,
) {
    if (artists.isEmpty()) return

    var menuOpen by remember { mutableStateOf(false) }
    val anyFollowed = artists.any { it in followedArtists }

    Box {
        IconButton(
            onClick = {
                if (artists.size == 1) {
                    val only = artists.first()
                    if (only in followedArtists) onUnfollow(only) else onFollow(only)
                } else {
                    // More than one artist is a collaboration; picking for the user would
                    // be wrong half the time, so the menu shows both.
                    menuOpen = true
                }
            },
            modifier = Modifier.testTag(TAG_FOLLOW_ARTIST),
        ) {
            Icon(
                // A person, not a heart. The heart beside it saves the *picture*, and the
                // two sat next to each other with the same glyph - one save action reading
                // as the other. `Person` is in `material-icons-core`; `PersonAdd` is not,
                // so following and followed are distinguished by the fill and the tint
                // rather than by swapping the glyph.
                imageVector = Icons.Filled.Person,
                contentDescription = if (anyFollowed) {
                    "已收藏作者，点击取消"
                } else {
                    "收藏作者 ${artists.joinToString("、")}"
                },
                modifier = Modifier.size(Sizes.icon),
                // Filled-in look while followed: solid accent when the artist is saved,
                // muted outline colour when not. The same icon in two states, which is what
                // makes "have I followed this person?" readable at a glance.
                tint = if (anyFollowed) {
                    MaterialTheme.colorScheme.primary
                } else {
                    LocalContentColor.current.copy(alpha = 0.7f)
                },
            )
        }

        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            artists.forEach { artist ->
                val isFollowed = artist in followedArtists
                DropdownMenuItem(
                    text = { Text(artist) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isFollowed) Icons.Filled.Check else Icons.Filled.Add,
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        menuOpen = false
                        if (isFollowed) onUnfollow(artist) else onFollow(artist)
                    },
                )
            }
        }
    }
}

/** Test tag for the follow action, so instrumentation need not match on screen text. */
const val TAG_FOLLOW_ARTIST = "detail_follow_artist"

/**
 * One tag, drawn as a chip.
 *
 * [category] is unused by the drawing code: the label moved to the group row beside it,
 * where it is written once instead of once per tag. It stays in the signature because the
 * chip is also the place a future per-tag marker would live, and because callers pass it
 * while debugging which group a tag landed in.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TagChip(
    text: String,
    color: Color,
    @Suppress("UNUSED_PARAMETER") category: TagCategory?,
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
            maxLines = 1,
            // Ellipsised rather than allowed to run: yande.re has tags long enough to fill
            // the whole row (`chaos_(punishing:_gray_raven)` is 31 characters), and one
            // oversized chip would push every other tag off screen. Short tags - which are
            // most of them - are unaffected because the ceiling is generous.
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .widthIn(max = CHIP_MAX_WIDTH)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

/** The word shown in the gutter beside a category's row. */
private fun TagCategory.label(): String = when (this) {
    TagCategory.ARTIST -> "画师"
    TagCategory.COPYRIGHT -> "作品"
    TagCategory.CHARACTER -> "角色"
    TagCategory.STYLE -> "画风"
    TagCategory.GENERAL -> "普通"
    TagCategory.UNKNOWN -> "其他"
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
 * The order labelled rows appear in, most identifying first.
 *
 * `style` is last because it is rare and, when present, is the least of what a reader wants
 * to know. `general` and `unknown` are absent by design: they share the single unlabelled
 * trailing row instead of getting a labelled one each.
 */
private val TAG_GROUP_ORDER = listOf(
    TagCategory.ARTIST,
    TagCategory.COPYRIGHT,
    TagCategory.CHARACTER,
    TagCategory.STYLE,
)

/**
 * Width reserved for the gutter label beside each category row.
 *
 * Fixed rather than intrinsic so every row's chips start at the same x. Without it the
 * two-character and three-character labels (`画师` / `作品`) would offset their rows by a
 * few pixels from each other, which reads as misalignment down the column.
 */
private val TAG_GROUP_LABEL_WIDTH = 32.dp

/**
 * Ceiling on how wide a single tag pill may grow.
 *
 * yande.re's longest names - `chaos_(punishing:_gray_raven)`, `sin_(kakegurui)/kakure_ryou`
 * - are long enough that one pill could span the whole strip, leaving no hint that the row
 * scrolls and no sight of any neighbouring tag. About 70% of the screen width keeps such a
 * name identifiable while still showing the next chip, which is what tells the user the row
 * is scrollable at all.
 */
private val CHIP_MAX_WIDTH = 260.dp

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
