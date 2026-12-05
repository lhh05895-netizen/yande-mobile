package app.yandemobile.client.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import app.yandemobile.client.feature.discover.DiscoverScreen
import app.yandemobile.client.feature.downloads.DownloadsRoute
import app.yandemobile.client.feature.favorite.FavoriteRoute
import app.yandemobile.client.feature.favorite.FavoriteViewModel
import app.yandemobile.client.feature.gallery.GalleryRoute
import app.yandemobile.client.feature.history.HistoryRoute
import app.yandemobile.client.feature.settings.SettingsRoute
import app.yandemobile.client.feature.search.SearchRoute
import app.yandemobile.client.feature.update.UpdateDialog
import app.yandemobile.client.feature.update.UpdateViewModel
import app.yandemobile.client.ui.components.AppBottomBar
import app.yandemobile.client.ui.components.TopDestination
import app.yandemobile.client.ui.theme.AppSettingsUiState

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
 */
@Composable
fun YandeNavHost(
    settings: AppSettingsUiState,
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

    // The four roots. Anything else on the stack is a pushed screen with no bar.
    val topDestination = when {
        currentDestination?.hasRoute<DiscoverDestination>() == true -> TopDestination.DISCOVER
        currentDestination?.hasRoute<FavoritesDestination>() == true -> TopDestination.FAVORITES
        currentDestination?.hasRoute<DownloadsDestination>() == true -> TopDestination.DOWNLOADS
        currentDestination?.hasRoute<SettingsDestination>() == true -> TopDestination.SETTINGS
        else -> null
    }

    Scaffold(
        modifier = modifier,
        bottomBar = {
            if (topDestination != null) {
                AppBottomBar(
                    current = topDestination,
                    onSelect = { selected ->
                        if (selected == topDestination) return@AppBottomBar
                        navController.navigate(selected.route) {
                            // Roots replace each other: the bar is a switcher, not a stack,
                            // so switching tabs never builds up a back history.
                            popUpTo(navController.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = DiscoverDestination,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            composable<DiscoverDestination> {
                DiscoverScreen(
                    gridStyle = settings.gridStyle,
                    gridSpacing = settings.gridSpacing,
                    gridQuality = settings.gridQuality,
                    onOpenSearch = { navController.navigate(SearchDestination) },
                    onOpenHistory = { navController.navigate(HistoryDestination) },
                    onTagSubmitted = { query, filter ->
                        navController.navigate(
                            TagGalleryDestination(tags = query.key, filterKey = filter.key(query))
                        )
                    },
                    // The list itself travels through GallerySession; only its key and the
                    // index go into the back stack.
                    onPostClick = { _, index, galleryKey ->
                        navController.navigate(
                            PostDetailDestination(startIndex = index, galleryKey = galleryKey)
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
                    onBack = { navController.popBackStack() },
                    onPostClick = { _, index ->
                        navController.navigate(
                            PostDetailDestination(
                                startIndex = index,
                                galleryKey = destination.filterKey.ifBlank { query.key },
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
                )
            }

            composable<DownloadsDestination> {
                DownloadsRoute()
            }

            composable<SettingsDestination> {
                SettingsRoute(
                    settings = settings,
                    onCheckUpdate = {
                        showUpdateDialog = true
                        // A tap always re-checks rather than reopening a stale result; the
                        // ViewModel ignores it while a check or download is already running.
                        updateViewModel.check()
                    },
                )
            }

            composable<SearchDestination> {
                SearchRoute(
                    onBack = { navController.popBackStack() },
                    onSearch = { expression ->
                        // Replace the search screen with its result so back returns to the
                        // gallery the user came from, not to the keyboard.
                        navController.navigate(
                            TagGalleryDestination(tags = expression, filterKey = expression)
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
                        // History has no gallery session of its own, so the pager falls
                        // back to fetching page 1 rather than reusing a list that is not
                        // in memory.
                        navController.navigate(
                            PostDetailDestination(startIndex = index, galleryKey = "")
                        )
                    },
                )
            }
        }
    }
}

/** Route object for each bar item, kept next to the bar enum it belongs to. */
private val TopDestination.route: Any
    get() = when (this) {
        TopDestination.DISCOVER -> DiscoverDestination
        TopDestination.FAVORITES -> FavoritesDestination
        TopDestination.DOWNLOADS -> DownloadsDestination
        TopDestination.SETTINGS -> SettingsDestination
    }

/** Convenience for the discover screen's default filter. */
private val defaultFilter = PostFilter.Default
