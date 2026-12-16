package app.yandemobile.client.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.model.TagQuery
import app.yandemobile.client.feature.detail.PostDetailRoute
import app.yandemobile.client.feature.artist.ArtistDetailRoute
import app.yandemobile.client.feature.discover.DiscoverScreen
import app.yandemobile.client.feature.downloads.DownloadsRoute
import app.yandemobile.client.feature.favorite.FavoriteRoute
import app.yandemobile.client.feature.favorite.FavoriteViewModel
import app.yandemobile.client.feature.gallery.GalleryRoute
import app.yandemobile.client.feature.history.HistoryRoute
import app.yandemobile.client.feature.history.HistoryViewModel
import app.yandemobile.client.feature.settings.SettingsRoute
import app.yandemobile.client.feature.search.SearchRoute
import app.yandemobile.client.feature.update.UpdateDialog
import app.yandemobile.client.feature.update.UpdateViewModel
import app.yandemobile.client.ui.components.AppBottomBar
import app.yandemobile.client.ui.components.LocalLoadProgress
import app.yandemobile.client.ui.components.LocalProgressiveImages
import app.yandemobile.client.ui.components.LocalRevealGlare
import app.yandemobile.client.ui.components.PagerBar
import app.yandemobile.client.ui.components.TopDestination
import app.yandemobile.client.ui.theme.AppSettingsUiState
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing
import app.yandemobile.client.ui.theme.ThemeViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf

/**
 * The app's single navigation graph.
 *
 * Structure: four bottom-bar roots inside one [NavHost], plus detail screens pushed on top.
 * The bar itself is hidden on pushed screens so an immersive detail view is not squeezed by
 * chrome it does not need.
 *
 * Two stacking rules matter:
 *
 * 1. A tag gallery is **pushed**, never swapped in. Replacing the start destination would
 *    destroy the previous gallery's saved state (scroll position) and make back exit the
 *    app instead of returning to where the user was.
 * 2. The detail screen records which gallery it belongs to, so its pager swipes the right
 *    list even when several galleries are on the stack.
 *
 * ## Bottom chrome
 *
 * The bottom bar and the floating pager are drawn here rather than inside each screen, so
 * they can move as one: the inner padding every screen receives shrinks as the bar slides
 * away, which is what lets the grid reclaim that space instead of staying short. Screens
 * describe what they want through [LocalChromeChannel]; the shell decides where it goes.
 */
@Composable
fun YandeNavHost(
    settings: AppSettingsUiState,
    /**
     * The single ViewModel that owns [settings].
     *
     * Passed down instead of re-resolved inside each screen: `viewModel()` scopes to the
     * current NavBackStackEntry, so a screen calling it again got a *second* instance. The
     * settings screen then wrote through one instance while displaying another's state, and
     * clearing the image cache emptied the disk without the reported figure changing.
     */
    themeViewModel: ThemeViewModel,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    // The updater is hosted here rather than inside the settings screen so a check keeps
    // running if the user navigates away mid-download.
    val updateViewModel: UpdateViewModel = viewModel(factory = UpdateViewModel.factory())
    var showUpdateDialog by rememberSaveable { mutableStateOf(false) }

    if (showUpdateDialog) {
        UpdateDialog(
            viewModel = updateViewModel,
            onDismiss = { showUpdateDialog = false },
        )
    }

    // What the currently visible screen wants from the chrome.
    //
    // One channel for the whole shell: screens claim ownership when they publish and only
    // give it up if they still own it, so a departing screen cannot blank the bar that the
    // arriving one has already installed (navigation composes in an order the shell does
    // not control).
    val chromeChannel = remember { ChromeChannel() }
    val chrome by chromeChannel.current

    // A page request bound for the screen that owns the pager. An event bus rather than a
    // parameter: the request travels through intermediate composables that Compose may skip
    // recomposing, and a swallowed second tap left the bar visibly dead. See [PagerJumpBus].
    val pagerJumpBus = rememberPagerJumpBus()

    // The four roots. Anything else on the stack is a pushed screen with no bar.
    val topDestination = when {
        currentDestination?.hasRoute<DiscoverDestination>() == true -> TopDestination.DISCOVER
        currentDestination?.hasRoute<FavoritesDestination>() == true -> TopDestination.FAVORITES
        currentDestination?.hasRoute<DownloadsDestination>() == true -> TopDestination.DOWNLOADS
        currentDestination?.hasRoute<SettingsDestination>() == true -> TopDestination.SETTINGS
        else -> null
    }

    // Only a root can hide the bar; a pushed screen has none to hide, and honouring a stale
    // flag there would animate a bar that is not drawn.
    val bottomBarVisible = topDestination != null && !chrome.bottomBarHidden
    val pager = chrome.pager

    val navigationBarsPadding = WindowInsets.navigationBars.asPaddingValues()
        .calculateBottomPadding()

    // Where the pager sits. With the bar on screen it rests just above it; with the bar gone
    // it drops to the bottom edge, keeping only the system inset for the gesture area.
    //
    // The offset must match the height the bottom bar actually draws
    // ([Sizes.navigationBarHeight], measured below its window inset) plus the same inset the
    // bar itself consumes. Getting this wrong is what previously made the two overlap.
    //
    // The gap above the bar is deliberately tight rather than a full spacing step: both
    // surfaces are chrome over the images, and the strip between them shows nothing, so
    // every dp spent there is taken straight from the content.
    val pagerGap = 4.dp

    val pagerBottomPadding by animateDpAsState(
        targetValue = if (bottomBarVisible) {
            Sizes.navigationBarHeight + navigationBarsPadding + pagerGap
        } else {
            navigationBarsPadding + pagerGap
        },
        animationSpec = tween(durationMillis = CHROME_ANIMATION_MILLIS),
        label = "pagerBottomPadding",
    )

    Box(modifier = modifier.fillMaxSize()) {
        CompositionLocalProvider(
            LocalChromeChannel provides chromeChannel,
            LocalPagerJumpBus provides pagerJumpBus,
            // Grid tiles and the detail pager read this to decide whether to show a cheap
            // rendition first. Provided here rather than threaded through every grid screen
            // so there is one wiring point, and it keeps each screen's signature unchanged.
            LocalProgressiveImages provides settings.progressiveDetailLoad,
            // The reveal glare's look, likewise read by the tiles and the detail page.
            LocalRevealGlare provides settings.revealGlare,
            // The loading bar's look - independent of the glare above.
            LocalLoadProgress provides settings.loadProgress,
        ) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                // Each screen inside the NavHost draws its own TopAppBar, and a TopAppBar
                // already consumes the status bar inset itself. Letting this Scaffold apply
                // the same inset again pushed every screen's content down by a full status
                // bar - about 118px here - which read as a large empty band above the grid.
                // Only the bottom side is this Scaffold's business, because it owns the
                // bottom navigation bar.
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    AnimatedVisibility(
                        visible = bottomBarVisible,
                        enter = slideInVertically(
                            animationSpec = tween(CHROME_ANIMATION_MILLIS),
                            // Starts one bar-height below its resting place, so it appears
                            // to slide up from under the screen edge.
                            initialOffsetY = { height -> height },
                        ),
                        exit = slideOutVertically(
                            animationSpec = tween(CHROME_ANIMATION_MILLIS),
                            targetOffsetY = { height -> height },
                        ),
                    ) {
                        if (topDestination != null) {
                            AppBottomBar(
                                current = topDestination,
                                onSelect = { selected ->
                                    if (selected == topDestination) return@AppBottomBar
                                    navController.navigate(selected.route) {
                                        // Roots replace each other: the bar is a switcher,
                                        // not a stack, so switching tabs never builds up a
                                        // back history.
                                        popUpTo(navController.graph.startDestinationId) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                            )
                        }
                    }
                },
            ) { innerPadding ->
                // The pager floats over the content rather than taking its own row, so the
                // grid can scroll beneath it instead of ending short. The reserved strip has
                // to cover the bar's full footprint *plus* the system gesture inset, because
                // when the bottom bar hides the pager drops to the very bottom of the screen
                // and would otherwise sit on top of the last row of tiles - which made taps
                // The pager floats *over* the content, so the content must not be clipped
                // where the bar starts - it has to keep drawing behind and below it.
                //
                // This used to reserve the bar's height as Scaffold padding, which ended the
                // grid exactly at the bar's top edge. The bar then hung over the window
                // background rather than over images, so its translucent surface had nothing
                // to show through and read as an opaque strip. The grid now runs to the true
                // bottom inset and the bar's footprint is added as scroll padding inside the
                // list instead (see GalleryScreen), which is what makes the translucency
                // visible.
                NavHost(
                    navController = navController,
                    startDestination = DiscoverDestination,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = innerPadding.calculateTopPadding()),
                ) {
                    composable<DiscoverDestination> {
                        DiscoverScreen(
                            gridStyle = settings.gridStyle,
                            gridSpacing = settings.gridSpacing,
                            gridQuality = settings.gridQuality,
                            showPager = true,
                            onOpenSearch = { navController.navigate(SearchDestination) },
                            onOpenHistory = { navController.navigate(HistoryDestination) },
                            onTagSubmitted = { query, filter ->
                                navController.navigate(
                                    TagGalleryDestination(
                                        tags = query.key,
                                        filterKey = filter.key(query),
                                    )
                                )
                            },
                            // The list itself travels through GallerySession; only its key
                            // and the index go into the back stack.
                            onPostClick = { _, index, galleryKey ->
                                navController.navigate(
                                    PostDetailDestination(
                                        startIndex = index,
                                        galleryKey = galleryKey,
                                    )
                                )
                            },
                        )
                    }

                    composable<TagGalleryDestination> { entry ->
                        val destination = entry.toRoute<TagGalleryDestination>()
                        val query = TagQuery.parse(destination.tags)

                        GalleryRoute(
                            initialQuery = query,
                            gridStyle = settings.gridStyle,
                            gridSpacing = settings.gridSpacing,
                            gridQuality = settings.gridQuality,
                            showBack = true,
                            // Required, not optional: without it the pushed gallery drew a
                            // back arrow that called the default empty lambda, so tapping
                            // it did nothing at all. Arriving here from the search screen
                            // made that especially visible - the arrow was the only way
                            // out, and it was dead.
                            onBack = { navController.popBackStack() },
                            showPager = true,
                            onPostClick = { _, index, liveKey ->
                                // `liveKey`, not `destination.filterKey`: the filter sheet can
                                // change the query while this gallery is open, and the session
                                // republishes under the new expression. The route's copy is
                                // frozen at push time, so using it opened the detail pager on
                                // the pre-filter list at an index from the post-filter one.
                                navController.navigate(
                                    PostDetailDestination(
                                        startIndex = index,
                                        galleryKey = liveKey.ifBlank { query.key },
                                    )
                                )
                            },
                        )
                    }

                    composable<PostDetailDestination> { entry ->
                        val destination = entry.toRoute<PostDetailDestination>()
                        PostDetailRoute(
                            galleryKey = destination.galleryKey,
                            startIndex = destination.startIndex,
                            defaultQuality = settings.imageQuality,
                            // Opt-in setting from settings; off by default, see
                            // SettingsRepository.progressiveDetailLoad.
                            progressiveLoad = settings.progressiveDetailLoad,
                            onBack = { navController.popBackStack() },
                            onTagClick = { query ->
                                navController.navigate(
                                    TagGalleryDestination(tags = query.key, filterKey = query.key)
                                )
                            },
                        )
                    }

                    composable<FavoritesDestination> {
                        FavoriteRoute(
                            gridQuality = settings.gridQuality,
                            onPostClick = { _, index ->
                                navController.navigate(
                                    PostDetailDestination(
                                        startIndex = index,
                                        galleryKey = FavoriteViewModel.FAVORITES_KEY,
                                    )
                                )
                            },
                            onArtistClick = { artist ->
                                // Both id and name are passed: the id addresses the local
                                // record, the name is the works query, and the screen can
                                // start fetching before the row has loaded.
                                navController.navigate(
                                    ArtistDetailDestination(
                                        artistId = artist.id,
                                        artistName = artist.name,
                                    )
                                )
                            },
                        )
                    }

                    composable<ArtistDetailDestination> { entry ->
                        val destination = entry.toRoute<ArtistDetailDestination>()
                        ArtistDetailRoute(
                            artistId = destination.artistId,
                            artistName = destination.artistName,
                            gridQuality = settings.gridQuality,
                            onBack = { navController.popBackStack() },
                            onPostClick = { _, index ->
                                // The pager swipes through this artist's works, which the
                                // view model publishes under a key derived from the tag.
                                navController.navigate(
                                    PostDetailDestination(
                                        startIndex = index,
                                        galleryKey = " ${destination.artistName}",
                                    )
                                )
                            },
                        )
                    }

                    composable<DownloadsDestination> {
                        DownloadsRoute()
                    }

                    composable<SettingsDestination> {
                        // Entering the screen re-measures both figures: the walks are
                        // cheap and they keep the numbers honest if something else changed
                        // while this screen was off-screen. The cache and the storage are
                        // measured separately because they answer different questions -
                        // reclaimable space versus space already spent.
                        LaunchedEffect(Unit) {
                            themeViewModel.refreshCacheStats()
                            themeViewModel.refreshStorageUsage()
                        }

                        SettingsRoute(
                            settings = settings,
                            onThemeMode = themeViewModel::setThemeMode,
                            onDynamicColor = themeViewModel::setDynamicColor,
                            onGridStyle = themeViewModel::setGridStyle,
                            onGridSpacing = themeViewModel::setGridSpacing,
                            onContentFilter = themeViewModel::setContentFilter,
                            onImageQuality = themeViewModel::setImageQuality,
                            onGridQuality = themeViewModel::setGridQuality,
                            onDownloadQuality = themeViewModel::setDownloadQuality,
                            onDownloadCollection = themeViewModel::setDownloadCollection,
        onFavoriteDownloadExclusive = themeViewModel::setFavoriteDownloadExclusive,
        onCheckArtistUpdates = themeViewModel::setCheckArtistUpdates,
        onProgressiveDetailLoad = themeViewModel::setProgressiveDetailLoad,
        onGlareColor = themeViewModel::setGlareColor,
        onGlareIntensity = themeViewModel::setGlareIntensity,
        onGlareWidth = themeViewModel::setGlareWidth,
        onLoadProgressEnabled = themeViewModel::setLoadProgressEnabled,
        onLoadProgressColor = themeViewModel::setLoadProgressColor,
        onLoadProgressThickness = themeViewModel::setLoadProgressThickness,
        onLoadProgressRingSize = themeViewModel::setLoadProgressRingSize,
        onExclusiveNoticeShown = themeViewModel::consumeExclusiveNotice,
        onClearCache = themeViewModel::clearCache,
        onImageCacheProfile = themeViewModel::setImageCacheProfile,
                            onBlockTag = themeViewModel::blockTag,
                            onUnblockTag = themeViewModel::unblockTag,
                            onCheckUpdate = {
                                showUpdateDialog = true
                                // A tap always re-checks rather than reopening a stale
                                // result; the ViewModel ignores it while a check or download
                                // is already running.
                                updateViewModel.check()
                            },
                            onBackupData = themeViewModel::backupDatabase,
                        )
                    }

                    composable<SearchDestination> {
                        SearchRoute(
                            onBack = { navController.popBackStack() },
                            onSearch = { expression ->
                                // Replace the search screen with its result so back returns
                                // to the gallery the user came from, not to the keyboard.
                                navController.navigate(
                                    TagGalleryDestination(
                                        tags = expression,
                                        filterKey = expression,
                                    )
                                ) {
                                    popUpTo<SearchDestination> { inclusive = true }
                                }
                            },
                        )
                    }

                    composable<HistoryDestination> {
                        HistoryRoute(
                            gridQuality = settings.gridQuality,
                            onBack = { navController.popBackStack() },
                            onPostClick = { _, index ->
                                // The history view model publishes its list under
                                // [HistoryViewModel.HISTORY_KEY], so the pager can swipe
                                // through the trail itself. Passing an empty key - as this
                                // did - made the pager fetch page 1 of the live feed
                                // instead, so the index the tile supplied pointed at a
                                // different picture entirely.
                                navController.navigate(
                                    PostDetailDestination(
                                        startIndex = index,
                                        galleryKey = HistoryViewModel.HISTORY_KEY,
                                    )
                                )
                            },
                        )
                    }
                }
            }
        }

        // Drawn outside the Scaffold so it can overhang the content instead of pushing it.
        // Hidden only when no screen asked for one; it never follows the bottom bar away,
        // because a page control the user cannot see is a page control they cannot use.
        if (pager != null) {
            PagerBar(
                state = pager,
                onFirst = { pagerJumpBus.request(1) },
                onPrevious = { pagerJumpBus.request(pager.currentPage - 1) },
                onNext = { pagerJumpBus.request(pager.currentPage + 1) },
                onLast = { pagerJumpBus.request(pager.lastLoadedPage) },
                onJump = { page -> pagerJumpBus.request(page) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        bottom = navigationBarsPadding + pagerBottomPadding,
                    ),
            )
        }
    }
}

/** Duration of the bottom-bar slide and the pager's follow-up move. */
private const val CHROME_ANIMATION_MILLIS = 220

/** Route object for each bar item, kept next to the bar enum it belongs to. */
private val TopDestination.route: Any
    get() = when (this) {
        TopDestination.DISCOVER -> DiscoverDestination
        TopDestination.FAVORITES -> FavoritesDestination
        TopDestination.DOWNLOADS -> DownloadsDestination
        TopDestination.SETTINGS -> SettingsDestination
    }
