package app.yandemobile.client.feature.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.yandemobile.client.BuildConfig
import app.yandemobile.client.core.data.ContentFilter
import app.yandemobile.client.core.data.GridStyle
import app.yandemobile.client.core.data.ImageCacheProfile
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.data.ThemeMode
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.LoadProgress
import app.yandemobile.client.core.model.RevealGlare
import app.yandemobile.client.core.model.RevealGlareColor
import app.yandemobile.client.core.util.ImageCacheManager
import app.yandemobile.client.core.util.StorageUsageManager
import app.yandemobile.client.ui.theme.AppSettingsUiState
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing
import app.yandemobile.client.ui.theme.label
import app.yandemobile.client.ui.theme.tint

/**
 * Settings screen, driven by the ViewModel that owns the app-wide UI state.
 *
 * [viewModel] must be the same instance the shell renders from — see
 * [app.yandemobile.client.MainActivity]. Creating a second one here used to mean the screen
 * wrote through one ViewModel while displaying another's state, so clearing the image cache
 * emptied the disk but the reported figure stayed at its old value until a restart.
 */
@Composable
fun SettingsRoute(
    settings: AppSettingsUiState,
    onThemeMode: (ThemeMode) -> Unit,
    onDynamicColor: (Boolean) -> Unit,
    onGridStyle: (GridStyle) -> Unit,
    onGridSpacing: (Int) -> Unit,
    onContentFilter: (ContentFilter) -> Unit,
    onImageQuality: (ImageQuality) -> Unit,
    onGridQuality: (ImageQuality) -> Unit,
    onDownloadQuality: (ImageQuality) -> Unit,
    onDownloadCollection: (Long) -> Unit,
    onFavoriteDownloadExclusive: (Boolean) -> Unit,
    onCheckArtistUpdates: (Boolean) -> Unit,
    onProgressiveDetailLoad: (Boolean) -> Unit,
    onGlareColor: (RevealGlareColor) -> Unit,
    onGlareIntensity: (Float) -> Unit,
    onGlareWidth: (Float) -> Unit,
    onLoadProgressEnabled: (Boolean) -> Unit,
    onLoadProgressColor: (RevealGlareColor?) -> Unit,
    onLoadProgressThickness: (Float) -> Unit,
    onLoadProgressRingSize: (Float) -> Unit,
    onExclusiveNoticeShown: () -> Unit,
    onClearCache: () -> Unit,
    onImageCacheProfile: (ImageCacheProfile) -> Unit,
    onBlockTag: (String) -> Unit,
    onUnblockTag: (String) -> Unit,
    onCheckUpdate: () -> Unit,
    onBackupData: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsScreen(
        settings = settings,
        onThemeMode = onThemeMode,
        onDynamicColor = onDynamicColor,
        onGridStyle = onGridStyle,
        onGridSpacing = onGridSpacing,
        onContentFilter = onContentFilter,
        onImageQuality = onImageQuality,
        onGridQuality = onGridQuality,
        onDownloadQuality = onDownloadQuality,
        onDownloadCollection = onDownloadCollection,
        onFavoriteDownloadExclusive = onFavoriteDownloadExclusive,
        onCheckArtistUpdates = onCheckArtistUpdates,
        onProgressiveDetailLoad = onProgressiveDetailLoad,
        onGlareColor = onGlareColor,
        onGlareIntensity = onGlareIntensity,
        onGlareWidth = onGlareWidth,
        onLoadProgressEnabled = onLoadProgressEnabled,
        onLoadProgressColor = onLoadProgressColor,
        onLoadProgressThickness = onLoadProgressThickness,
        onLoadProgressRingSize = onLoadProgressRingSize,
        onExclusiveNoticeShown = onExclusiveNoticeShown,
        onClearCache = onClearCache,
        onImageCacheProfile = onImageCacheProfile,
        onBlockTag = onBlockTag,
        onUnblockTag = onUnblockTag,
        onCheckUpdate = onCheckUpdate,
        onBackupData = onBackupData,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettingsUiState,
    onThemeMode: (ThemeMode) -> Unit,
    onDynamicColor: (Boolean) -> Unit,
    onGridStyle: (GridStyle) -> Unit,
    onGridSpacing: (Int) -> Unit,
    onContentFilter: (ContentFilter) -> Unit,
    onImageQuality: (ImageQuality) -> Unit,
    onGridQuality: (ImageQuality) -> Unit,
    onDownloadQuality: (ImageQuality) -> Unit,
    onDownloadCollection: (Long) -> Unit,
    onFavoriteDownloadExclusive: (Boolean) -> Unit,
    onCheckArtistUpdates: (Boolean) -> Unit,
    onProgressiveDetailLoad: (Boolean) -> Unit,
    onGlareColor: (RevealGlareColor) -> Unit,
    onGlareIntensity: (Float) -> Unit,
    onGlareWidth: (Float) -> Unit,
    onLoadProgressEnabled: (Boolean) -> Unit,
    onLoadProgressColor: (RevealGlareColor?) -> Unit,
    onLoadProgressThickness: (Float) -> Unit,
    onLoadProgressRingSize: (Float) -> Unit,
    onExclusiveNoticeShown: () -> Unit,
    onClearCache: () -> Unit,
    onImageCacheProfile: (ImageCacheProfile) -> Unit,
    onBlockTag: (String) -> Unit,
    onUnblockTag: (String) -> Unit,
    onCheckUpdate: () -> Unit,
    onBackupData: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Enabling broader content is destructive to the browsing experience and hard to undo
    // by accident, so it is gated behind an explicit confirmation.
    var pendingFilter by remember { mutableStateOf<ContentFilter?>(null) }

    // Which picker is open, if any. One slot rather than a boolean per group: two sheets
    // can never be open at once, and a single value makes that impossible by construction.
    var sheet by remember { mutableStateOf<SettingsSheet?>(null) }

    // Turning the mode on always asks first, whether or not conflicting rows exist.
     // Holds the switch's value we are about to apply; null when no dialog is open.
    var pendingExclusive by remember { mutableStateOf<Boolean?>(null) }

    // Turning the mode on is confirmed before anything is written. It is not only a
     // preference: enabling it deletes favourite records whose post is already downloaded,
     // and that cleanup is not undoable by turning the switch back off. Asking every time
    // keeps the one case with no conflicts from feeling inconsistent with the one that has.
    pendingExclusive?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingExclusive = null },
            title = {
                Text(if (target) "开启收藏与下载互斥模式？" else "关闭收藏与下载互斥模式？")
            },
            text = {
                Text(
                    if (target) {
                        "开启后下载优先：已下载的图片将无法收藏，收藏后下载成功会自动取消收藏。\n\n" +
                            "如果部分图片既已下载又存在于收藏列表，会在这时自动清理这些收藏记录，" +
                            "下载记录和本地文件不会受到影响。"
                    } else {
                        "关闭后收藏和下载可以同时存在。已清理的收藏记录不会自动恢复。"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onFavoriteDownloadExclusive(target)
                        pendingExclusive = null
                    }
                ) { Text(if (target) "开启" else "关闭") }
            },
            dismissButton = {
                TextButton(onClick = { pendingExclusive = null }) { Text("取消") }
            },
        )
    }

    // Shown after the fact, and only when the cleanup actually removed something: the
    // confirmation above covered the intent, this one reports what happened.
    settings.exclusiveCleanupNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = onExclusiveNoticeShown,
            title = { Text("已清理冲突收藏") },
            text = { Text(notice) },
            confirmButton = {
                TextButton(onClick = onExclusiveNoticeShown) { Text("知道了") }
            },
        )
    }

    // The confirmation that used to be here asked the user to arbitrate a byte count they
    // had no way to judge. The profile is now a maximum that ImageCacheProfile.resolveBytes
    // caps automatically on a full device, so there is nothing left to confirm.

    pendingFilter?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingFilter = null },
            title = {
                Text(
                    when (target) {
                        ContentFilter.QUESTIONABLE_AND_EXPLICIT -> "只显示敏感内容？"
                        else -> "显示更多内容？"
                    }
                )
            },
            text = {
                Text(
                    when (target) {
                        ContentFilter.SAFE_AND_QUESTIONABLE ->
                            "将显示 Safe 和 Questionable 内容，可能包含不适合所有场合的图片。"

                        ContentFilter.ALL ->
                            "将显示包括 Explicit 在内的全部内容。"

                        // Not "more content" but "different content", so the wording says
                        // what will actually disappear rather than what will be added.
                        ContentFilter.QUESTIONABLE_AND_EXPLICIT ->
                            "将隐藏全部 Safe 内容，只保留存疑和限制级图片。"

                        ContentFilter.SAFE -> ""
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onContentFilter(target)
                        pendingFilter = null
                    }
                ) { Text("开启") }
            },
            dismissButton = {
                TextButton(onClick = { pendingFilter = null }) { Text("取消") }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { TopAppBar(title = { Text("设置") }) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                // Bottom room for the shell's bottom bar, which floats *over* the content
                // rather than sitting below it. Without this the last few rows could not be
                // scrolled clear of it: the list believed it had reached its end while the
                // navigation bar was still covering whatever was under it.
                //
                // Scroll padding, not window padding - the content keeps drawing behind the
                // bar, which is what lets its translucency show through, and the extra space
                // only guarantees the final row can be brought fully into view.
                .padding(bottom = Sizes.navigationBarHeight + Spacing.lg)
                .verticalScroll(rememberScrollState()),
        ) {
            // Ordered by how often each one is touched: appearance first, because it is
            // the only group a user revisits deliberately; storage and version last,
            // because they are read once in a while at most.

            // Grouped by what the user is trying to do, not by which subsystem the setting
            // happens to live in. The three quality settings are the case that forced this:
            // they were once one row each inside a single "browsing" group, but two of them
            // change what appears on screen while the third decides what gets written to
            // disk - a permanent, irreversible difference that a shared heading hid.

            SettingsGroup(title = "外观") {
                ValueRow(
                    title = "主题",
                    value = settings.themeMode.label(),
                    onClick = { sheet = SettingsSheet.Theme },
                    testTag = TAG_THEME,
                )
                RowDivider()
                SwitchRow(
                    title = "动态取色",
                    subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        "跟随壁纸颜色，会覆盖主题配色"
                    } else {
                        "需要 Android 12 及以上系统"
                    },
                    checked = settings.dynamicColor,
                    enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                    onCheckedChange = onDynamicColor,
                )
                RowDivider()
                ValueRow(
                    title = "到达光效",
                    value = settings.revealGlare.color.label(),
                    onClick = { sheet = SettingsSheet.Glare },
                    testTag = TAG_GLARE,
                )
                RowDivider()
                ValueRow(
                    title = "加载进度",
                    value = if (settings.loadProgress.enabled) {
                        "开启 · ${settings.loadProgress.thicknessDp.toInt()} 像素"
                    } else {
                        "已关闭"
                    },
                    onClick = { sheet = SettingsSheet.LoadProgress },
                    testTag = TAG_LOAD_PROGRESS,
                )
            }

            // Both qualities here are "how it looks while I am looking at it": nothing is
            // saved, and every pixel spent is traffic that disappears when the screen does.
            SettingsGroup(
                title = "浏览",
                hint = "两项画质只影响屏幕上看到的清晰度，不会改变下载到手机的图片。",
            ) {
                ValueRow(
                    title = "网格布局",
                    value = settings.gridStyle.label(),
                    onClick = { sheet = SettingsSheet.Grid },
                    testTag = TAG_GRID_STYLE,
                )
                RowDivider()
                ValueRow(
                    title = "图片间距",
                    value = "${settings.gridSpacing} 像素",
                    onClick = { sheet = SettingsSheet.Spacing },
                    testTag = TAG_GRID_SPACING,
                )
                RowDivider()
                ValueRow(
                    title = "列表画质",
                    value = settings.gridQuality.gridLabel(),
                    onClick = { sheet = SettingsSheet.GridQuality },
                    testTag = TAG_GRID_QUALITY,
                )
                RowDivider()
                ValueRow(
                    title = "详情页画质",
                    value = settings.imageQuality.imageLabel(),
                    onClick = { sheet = SettingsSheet.ImageQuality },
                    testTag = TAG_IMAGE_QUALITY,
                )
            }

            // Everything that ends up as a file on the device, collected in one place:
            // which rendition is saved, where it is filed, and how downloads interact with
            // favourites. The destination used to sit under "storage" even though it has
            // nothing to do with how much space anything takes.
            SettingsGroup(
                title = "下载",
                hint = "下载画质决定存到手机里的是哪个版本，与上面的浏览画质无关。" +
                    "长按下载按钮可以临时选择其他集合，不会改变这里的默认值。",
            ) {
                ValueRow(
                    title = "下载画质",
                    value = settings.downloadQuality.imageLabel(),
                    onClick = { sheet = SettingsSheet.DownloadQuality },
                    testTag = TAG_DOWNLOAD_QUALITY,
                )
                RowDivider()
                ValueRow(
                    title = "默认下载集合",
                    value = settings.downloadCollectionName,
                    onClick = { sheet = SettingsSheet.DownloadCollection },
                    testTag = TAG_DOWNLOAD_COLLECTION,
                )
                RowDivider()
                SwitchRow(
                    title = "收藏与下载互斥模式",
                    subtitle = if (settings.favoriteDownloadExclusive) {
                        "已开启：下载优先，已下载的图片无法收藏"
                    } else {
                        "已关闭：收藏和下载可以同时存在"
                    },
                    checked = settings.favoriteDownloadExclusive,
                    // Opens the confirmation instead of writing the flag: turning this on can
                    // delete favourite records, so a single stray tap should not be enough.
                    onCheckedChange = { pendingExclusive = it },
                    // The name alone says nothing: "mutually exclusive" is a word about
                    // records, while what the user actually experiences is an image that
                    // cannot be both saved and starred. Spelled out in terms of the two
                    // buttons they press.
                    detail = "同一张图片只能保留一种状态，避免重复占着两份空间。\n\n" +
                        "开启后（下载优先）：已经下载的图片不能再收藏；先收藏的图片一旦下载成功，" +
                        "收藏记录会自动取消。\n\n" +
                        "关闭时：收藏和下载互不影响，保存过的图也可以同时出现在收藏里。",
                )
                RowDivider()
                SwitchRow(
                    title = "作者更新提示",
                    subtitle = if (settings.checkArtistUpdates) {
                        "已开启：打开作者收藏时检查新作品"
                    } else {
                        "已关闭：不会主动检查新作品"
                    },
                    checked = settings.checkArtistUpdates,
                    onCheckedChange = onCheckArtistUpdates,
                    // Says what it costs, not just what it does. This is the one switch here
                    // that spends the user's data and the site's capacity, so "what happens
                    // when I turn this on" has to include the request cost.
                    detail = "开启后，打开「作者收藏」时会逐个检查你关注的作者有没有发布新作品，" +
                        "有新作品时会在封面上显示一个红点。\n\n" +
                        "点开该作者的作品列表就算看过，红点自动消失。\n\n" +
                        "注意：每个作者需要一次请求，关注得多时检查会花上几秒，" +
                        "也会消耗流量。只在需要用的时候打开即可。",
                )
                RowDivider()
                SwitchRow(
                    title = "先出预览图",
                    subtitle = if (settings.progressiveDetailLoad) {
                        "已开启：先显示预览图，再换成所选画质"
                    } else {
                        "已关闭：直接加载所选画质"
                    },
                    checked = settings.progressiveDetailLoad,
                    onCheckedChange = onProgressiveDetailLoad,
                    // Same reasoning as the switch above it: this one spends data too, so
                    // the detail says what it costs rather than only what it does.
                    detail = "开启后，列表和详情页的图片都会先加载一张小尺寸的预览图，" +
                        "让你马上看到内容；同时后台下载你在「列表画质」「详情页画质」里选的那张，" +
                        "下好后自动替换上去。\n\n" +
                        "适合网速慢的时候：不用对着一片空白等大图。\n\n" +
                        "注意：一前一后要下两张图，流量会比直接加载多。" +
                        "网速好时没必要开。关闭后就是直接加载所选画质。",
                )
            }

            SettingsGroup(
                title = "内容",
                hint = "默认只请求安全内容，因此列表会比网页少。想看与网页一致的结果，选「全部内容」。",
            ) {
                ValueRow(
                    title = "内容过滤",
                    value = settings.contentFilter.label(),
                    onClick = { sheet = SettingsSheet.Content },
                    testTag = TAG_CONTENT_FILTER,
                )
                RowDivider()
                BlacklistRow(
                    count = settings.blockedTags.size,
                    onClick = { sheet = SettingsSheet.Blacklist },
                )
            }

            // Space and data, kept apart from the download destination: these rows are
            // about what the app is already holding, not about what it does next.
            SettingsGroup(
                title = "存储",
                hint = "下载的图片会保存到相册的 Pictures/<集合名> 目录，集合可以在设置或下载页管理。",
            ) {
                CacheRow(
                    stats = settings.cacheStats,
                    isClearing = settings.isClearingCache,
                    profile = settings.imageCacheProfile,
                    effectiveBytes = settings.imageCacheEffectiveBytes,
                    onClear = onClearCache,
                    onPickSize = { sheet = SettingsSheet.CacheSize },
                )
                RowDivider()
                StorageUsageRow(usage = settings.storageUsage)
                RowDivider()
                DataRow(
                    hasBackup = settings.hasDatabaseBackup,
                    onBackup = onBackupData,
                )
            }

            SettingsGroup(title = "关于") {
                ValueRow(
                    title = "检查更新",
                    value = "当前 ${BuildConfig.VERSION_NAME}",
                    onClick = onCheckUpdate,
                    testTag = TAG_CHECK_UPDATE,
                )
                RowDivider()
                InfoRow("Yande Mobile", "非官方客户端，与 yande.re 无关联")
                RowDivider()
                InfoRow("数据来源", "图片与标签均来自 yande.re 公共 API")
            }
        }
    }

    // Every choice lives in a sheet rather than in the list. The page then stays short
    // enough to scan, and a group of four options costs one tap instead of eight rows of
    // chrome that the user has to scroll past to reach anything else.
    when (sheet) {
        null -> Unit

        SettingsSheet.Theme -> ChoiceSheet(
            title = "主题",
            options = ThemeMode.entries.map { it to it.label() },
            selected = settings.themeMode,
            onSelect = onThemeMode,
            onDismiss = { sheet = null },
        )

        SettingsSheet.Glare -> GlareSheet(
            glare = settings.revealGlare,
            onColor = onGlareColor,
            onIntensity = onGlareIntensity,
            onWidth = onGlareWidth,
            onDismiss = { sheet = null },
        )

        SettingsSheet.LoadProgress -> LoadProgressSheet(
            progress = settings.loadProgress,
            glareColor = settings.revealGlare.color,
            onEnabled = onLoadProgressEnabled,
            onColor = onLoadProgressColor,
            onThickness = onLoadProgressThickness,
            onRingSize = onLoadProgressRingSize,
            onDismiss = { sheet = null },
        )

        SettingsSheet.Grid -> ChoiceSheet(
            title = "网格布局",
            options = GridStyle.entries.map { it to it.label() },
            selected = settings.gridStyle,
            onSelect = onGridStyle,
            onDismiss = { sheet = null },
        )

        SettingsSheet.Spacing -> ChoiceSheet(
            title = "图片间距",
            options = listOf(
                SettingsRepository.MIN_GRID_SPACING to "紧凑",
                8 to "标准",
                SettingsRepository.MAX_GRID_SPACING to "宽松",
            ),
            selected = settings.gridSpacing,
            onSelect = onGridSpacing,
            onDismiss = { sheet = null },
        )

        SettingsSheet.GridQuality -> ChoiceSheet(
            title = "列表画质",
            options = ImageQuality.entries.map { it to it.gridLabel() },
            selected = settings.gridQuality,
            onSelect = onGridQuality,
            onDismiss = { sheet = null },
        )

        SettingsSheet.ImageQuality -> ChoiceSheet(
            title = "详情页画质",
            options = ImageQuality.entries.map { it to it.imageLabel() },
            selected = settings.imageQuality,
            onSelect = onImageQuality,
            onDismiss = { sheet = null },
        )

        SettingsSheet.DownloadQuality -> ChoiceSheet(
            title = "下载画质",
            // Same labels as the detail sheet: "high definition" on screen and "high
            // definition" in a file should mean the same number of pixels, and inventing
            // a third vocabulary would make the two settings impossible to compare.
            options = ImageQuality.entries.map { it to it.imageLabel() },
            selected = settings.downloadQuality,
            onSelect = onDownloadQuality,
            onDismiss = { sheet = null },
        )

        // Collections are managed on the downloads screen; this sheet only picks the
        // default, so it cannot create one and leave a half-configured state behind.
        SettingsSheet.DownloadCollection -> ChoiceSheet(
            title = "默认下载集合",
            // Keyed by id rather than by the display model: the sheet compares values for
            // equality, and DownloadCollection is not value-comparable once counts differ.
            options = settings.downloadCollections.map { it.id to it.name },
            selected = settings.downloadCollectionId,
            onSelect = onDownloadCollection,
            onDismiss = { sheet = null },
        )

        SettingsSheet.CacheSize -> ChoiceSheet(
            title = "图片缓存上限",
            options = ImageCacheProfile.entries.map { it to ImageCacheProfile.label(it) },
            selected = settings.imageCacheProfile,
            onSelect = onImageCacheProfile,
            onDismiss = { sheet = null },
            // Every entry gets a line of explanation: "3 GB" says nothing about whether
            // that is a lot, and size is the only thing that distinguishes these options.
            description = { ImageCacheProfile.detail(it) },
        )

        SettingsSheet.Content -> ChoiceSheet(
            title = "内容过滤",
            options = ContentFilter.entries.map { it to it.label() },
            selected = settings.contentFilter,
            onSelect = { filter ->
                // Widening is gated behind a confirmation. Compared by meaning rather than
                // by ordinal: "排除安全内容" is not a step on the same scale as the
                // others, so its declaration order would produce the wrong answer.
                if (filter.widens(settings.contentFilter)) {
                    pendingFilter = filter
                } else {
                    onContentFilter(filter)
                    sheet = null
                }
            },
            onDismiss = { sheet = null },
        )

        SettingsSheet.Blacklist -> BlacklistSheet(
            blocked = settings.blockedTags,
            onAdd = onBlockTag,
            onRemove = onUnblockTag,
            onDismiss = { sheet = null },
        )
    }
}

/**
 * Where the usage bar turns red.
 *
 * Not 1.0: by the time the cache is full, LRU has already been evicting for a while and
 * there is nothing left for the user to act on. Turning the bar early is the only point at
 * which clearing it is a decision rather than a reaction.
 */
private const val NEAR_FULL_FRACTION = 0.85f

/**
 * One cache figure: its name, "used / limit", and a bar showing the proportion.
 *
 * The bar carries what the two numbers cannot at a glance. A limit is only meaningful
 * against usage, and a bar turns "164 MB of 200 MB" into "almost full" without arithmetic.
 *
 * The label column is a fixed [METRIC_LABEL_WIDTH] so "内存" and "磁盘" put their figures on
 * the same vertical. It was a parameter while the storage row also used this component; that
 * row now shows a total with a small breakdown line instead, so the width is no longer
 * something callers vary and the parameter went with it.
 */
@Composable
private fun CacheLine(
    label: String,
    used: Long,
    limit: Long,
    fraction: Float,
) {
    Column(modifier = Modifier.padding(top = Spacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(METRIC_LABEL_WIDTH),
            )
            Text(
                text = if (limit > 0L) {
                    "${ImageCacheManager.formatSize(used)} / " +
                        ImageCacheManager.formatSize(limit)
                } else {
                    // No ceiling reported (an older Coil, or a cache that declined to
                    // answer). Showing "X / 0 B" would read as a bug rather than as an
                    // unknown, so the usage is shown alone.
                    ImageCacheManager.formatSize(used)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
                .height(3.dp),
            color = if (fraction >= NEAR_FULL_FRACTION) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            drawStopIndicator = {},
        )
    }
}

/**
 * Image cache usage, its ceiling, and a clear action.
 *
 * Laid out like [ValueRow]: a title, its current value, and a chevron on the right that
 * says the row opens something. The chevron matters - this row is the only one in the group
 * that both navigates and carries a button, and without it the tap target on the title was
 * invisible while the button beside it was not.
 *
 * The clear action is its own row now rather than a trailing button. Sitting it beside the
 * chevron would have put two unrelated targets in the same corner: one opens the size
 * picker, the other deletes files, and mis-tapping between them is a real cost. On its own
 * line it also gets a full-width target instead of being squeezed against the figures.
 *
 * Both halves are shown over their *own* ceiling rather than merged into one total. They
 * are not comparable quantities: the memory figure is a slice of a per-device heap and the
 * disk figure is a user-chosen budget, so a combined "1.2 GB of 5 GB" would describe a
 * cache that does not exist.
 */
@Composable
private fun CacheRow(
    stats: ImageCacheManager.CacheStats,
    isClearing: Boolean,
    profile: ImageCacheProfile,
    effectiveBytes: Long,
    onClear: () -> Unit,
    onPickSize: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // Same floor as [ValueRow]: without it this row was shorter than every
                // other tappable row in the card, so its chevron sat on a different
                // vertical and the column looked broken.
                .heightIn(min = Sizes.touchTarget)
                .clickable(onClick = onPickSize)
                .padding(start = ROW_INSET, end = ROW_INSET, top = Spacing.md)
                .testTag(TAG_CACHE_PROFILE),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(text = "图片缓存", style = MaterialTheme.typography.bodyLarge)
            Text(
                // The nominal profile, plus the effective figure only when the two
                // differ. A nearly-full device caps the cache below what the user
                // picked, and showing the picked number alone would be a quiet lie.
                text = if (effectiveBytes in 1 until profile.fixedBytes) {
                    ImageCacheProfile.label(profile) +
                        "（受存储限制 ${ImageCacheManager.formatSize(effectiveBytes)}）"
                } else {
                    ImageCacheProfile.label(profile)
                },
                style = MaterialTheme.typography.bodyMedium,
                // Body colour, not the theme's primary: only group headings use that,
                // and a current value is not a heading.
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // The only weighted child; two would split the leftover width and leave the
            // chevron's position depending on how long this row's value happens to be.
            // See [ValueRow] for the measurement that proved it.
            Spacer(modifier = Modifier.weight(1f))
            RowChevron()
        }

        // Both halves are shown over their own ceiling rather than as bare figures:
        // "12 MB" answers nothing on its own - whether that is a lot depends on the
        // budget, and comparing the two is how the user decides whether clearing is
        // worth pressing.
        Column(
            modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, top = Spacing.sm),
        ) {
            CacheLine(
                label = "内存",
                used = stats.memoryBytes,
                limit = stats.memoryLimitBytes,
                fraction = stats.memoryFraction,
            )
            CacheLine(
                label = "磁盘",
                used = stats.diskBytes,
                limit = stats.diskLimitBytes,
                fraction = stats.diskFraction,
            )
        }

        // The action gets its own row: a full-width tap target, and no chance of a finger
        // meaning to open the picker and landing on a delete.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Sizes.touchTarget)
                .padding(start = ROW_INSET, end = ROW_INSET),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(modifier = Modifier.weight(1f))
            if (isClearing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                TextButton(
                    onClick = onClear,
                    // `end = 0`: the button's own box already sits flush against the row's
                    // content edge, so any trailing content padding would pull its label
                    // back inside and break the alignment with the chevrons above. The
                    // leading padding is kept so the label is not jammed against the
                    // figures.
                    contentPadding = PaddingValues(start = Spacing.sm, end = 0.dp),
                    modifier = Modifier.testTag(TAG_CLEAR_CACHE),
                ) { Text("清除缓存") }
            }
        }
    }
}

/**
 * What the app has actually spent on this device: downloads plus the database.
 *
 * A read-out, not a setting. It is deliberately not clickable and carries no chevron, no
 * progress bar and no button - every interactive row on this page has one of those, so
 * drawing any of them here would invite a tap that does nothing.
 *
 * Two lines rather than three. It previously stacked a labelled line per figure (下载 /
 * 数据库 / 合计), which cost roughly 250dp to say one thing: the total. The total now leads,
 * with the breakdown demoted to a single small line beneath it - still there for anyone who
 * wonders where the number came from, at a fraction of the height.
 */
@Composable
private fun StorageUsageRow(usage: StorageUsageManager.StorageUsage) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ROW_INSET, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(text = "本地存储", style = MaterialTheme.typography.bodyLarge)
            Text(
                text = ImageCacheManager.formatSize(usage.totalBytes),
                style = MaterialTheme.typography.bodyMedium,
                // The same treatment the other rows give their value, so this reads as a
                // row with a figure rather than as a heading with decoration.
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }

        Text(
            text = "下载 ${ImageCacheManager.formatSize(usage.downloadedBytes)}" +
                " · 数据库 ${ImageCacheManager.formatSize(usage.databaseBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Single-field dialog for entering one tag.
 *
 * Rejects operators (`rating:`, a leading `-`) because the blacklist appends `-tag` to every
 * request: an operator here would silently rewrite the whole query instead of hiding one
 * thing.
 */
@Composable
private fun TagInputDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val trimmed = input.trim()
    val isValid = trimmed.isNotEmpty() &&
        !trimmed.contains(' ') &&
        !trimmed.contains(':') &&
        !trimmed.startsWith("-")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("屏蔽标签") },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                label = { Text("标签名") },
                placeholder = { Text("例如 guro") },
                isError = trimmed.isNotEmpty() && !isValid,
                supportingText = {
                    if (trimmed.isNotEmpty() && !isValid) {
                        Text("只需填写标签本身，不需要 - 或 rating: 之类的前缀")
                    }
                },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (isValid) onConfirm(trimmed)
                },
                enabled = isValid,
            ) { Text("屏蔽") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun ThemeMode.label(): String = when (this) {
    ThemeMode.SYSTEM -> "跟随系统"
    ThemeMode.LIGHT -> "浅色"
    ThemeMode.DARK -> "深色"
    ThemeMode.AMOLED -> "纯黑（省电）"
}

/** Test tag for the cache-clear action, so instrumentation need not match on screen text. */
const val TAG_CLEAR_CACHE = "settings_clear_cache"

/** Test tag for the entry point that opens the cache-size picker. */
const val TAG_CACHE_PROFILE = "settings_cache_profile"
const val TAG_CHECK_UPDATE = "settings_check_update"
const val TAG_BACKUP_DATA = "settings_backup_data"
const val TAG_THEME = "settings_theme"
const val TAG_GLARE = "settings_glare"
const val TAG_LOAD_PROGRESS = "settings_load_progress"
const val TAG_GRID_STYLE = "settings_grid_style"
const val TAG_GRID_SPACING = "settings_grid_spacing"
const val TAG_GRID_QUALITY = "settings_grid_quality"
const val TAG_IMAGE_QUALITY = "settings_image_quality"
    const val TAG_DOWNLOAD_QUALITY = "settings_download_quality"
const val TAG_DOWNLOAD_COLLECTION = "settings_download_collection"
const val TAG_CHECK_ARTIST_UPDATES = "settings_check_artist_updates"
const val TAG_CONTENT_FILTER = "settings_content_filter"
const val TAG_BLACKLIST = "settings_blacklist"

private fun GridStyle.label(): String = when (this) {
    GridStyle.STAGGERED -> "瀑布流"
    GridStyle.TWO_COLUMNS -> "双列网格"
    GridStyle.THREE_COLUMNS -> "三列网格"
}

/**
 * Rating tiers in plain Chinese.
 *
 * The site's own words (Safe / Questionable / Explicit) are left out on purpose: they are
 * English labels for a three-step scale, and a settings screen that mixes them with the
 * surrounding Chinese reads as half-translated.
 */
private fun ContentFilter.label(): String = when (this) {
    ContentFilter.SAFE -> "仅安全内容"
    ContentFilter.SAFE_AND_QUESTIONABLE -> "安全 + 存疑"
    ContentFilter.ALL -> "全部内容"
    ContentFilter.QUESTIONABLE_AND_EXPLICIT -> "排除安全内容"
}

private fun ImageQuality.imageLabel(): String = when (this) {
    ImageQuality.PREVIEW -> "省流量（约 300 像素）"
    ImageQuality.SAMPLE -> "标准（约 1500 像素）"
    ImageQuality.JPEG -> "高清（原尺寸）"
    ImageQuality.ORIGINAL -> "原图（流量最大）"
}

/** Grid labels spell out the pixel size, because that is what "blurry" actually means. */
private fun ImageQuality.gridLabel(): String = when (this) {
    ImageQuality.PREVIEW -> "省流量（约 300 像素，可能发糊）"
    ImageQuality.SAMPLE -> "标准（约 1500 像素）"
    ImageQuality.JPEG -> "高清（原尺寸，流量大）"
    ImageQuality.ORIGINAL -> "原图（流量最大）"
}

/**
 * One titled block of settings.
 *
 * A card rather than a run of rows under a coloured heading. The old layout drew every
 * row identically and separated groups with a hairline, which left the heading floating
 * between two rows that looked like they belonged to neither. Wrapping each group in its
 * own surface makes membership a property of the drawing instead of something the reader
 * has to infer from the last divider they scrolled past.
 *
 * Every edge in the group lands on one line. The heading, the card, the text inside the
 * card and the note below it all start at the same x, which is the property that makes a
 * column of cards read as deliberate rather than as three things that happen to be stacked.
 * Getting there means the *card* carries the page's horizontal inset and the heading and
 * note align with the card's inner text, not with its edge - see [GROUP_INSET] and
 * [ROW_INSET] for why two numbers are needed to produce one visual line.
 *
 * @param hint explanatory text shown *below* the card rather than inside it. Inside, it
 *   would push the rows apart and blur where the settings end; below, it attaches to the
 *   group without competing with it. Groups whose rows already explain themselves pass
 *   null, which is why the parameter is optional rather than required.
 */
@Composable
private fun SettingsGroup(
    title: String,
    hint: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = GROUP_INSET)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            // `GROUP_INSET + ROW_INSET` from the screen edge, which is the same x the rows'
            // own text starts at. An earlier version added a bare `Spacing.xs` on top of
            // the group inset, putting the heading 12px right of everything it labelled.
            // Asymmetric on purpose: more air above the heading than below it. That is
            // what binds a heading to the card it belongs to instead of leaving it
            // floating equidistant between two groups - the exact ambiguity the old
            // divider-plus-heading layout produced.
            modifier = Modifier.padding(
                start = ROW_INSET,
                top = Spacing.xl,
                bottom = Spacing.sm,
            ),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Radius.cardShape)
                // Noticeably lighter than the first attempt's 0.4. A tinted block behind
                // every group competes with the bottom bar and the top bar for attention,
                // and made a page of six groups look like a page of six buttons. This is
                // just enough to separate the card from the page, so the rows stay the
                // thing being read.
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)),
            content = content,
        )
        if (hint != null) {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // Same x as the rows above, so the note reads as a continuation of the
                // card rather than as a caption hanging off its corner.
                modifier = Modifier.padding(
                    start = ROW_INSET,
                    end = ROW_INSET,
                    top = Spacing.sm,
                ),
            )
        }
    }
}

/**
 * Distance from the screen edge to the card's outer edge.
 *
 * Small enough that the card fills the width and reads as a band rather than a floating
 * chip, large enough that its rounded corner does not crowd the screen edge.
 */
private val GROUP_INSET = Spacing.md

/**
 * Distance from the card's outer edge to the text inside it.
 *
 * The single source of truth for the page's left text baseline: [ValueRow], [SwitchRow],
 * [CacheRow], [RowDivider] and [SettingsGroup]'s heading and note all use it, so the
 * heading, every row label, every divider start and every note line up on one vertical.
 * Before this existed the three used `Spacing.xs`, `Spacing.lg` and a bare `Spacing.xs`
 * relative to different origins, which is what made the column look ragged.
 */
private val ROW_INSET = Spacing.lg

/**
 * Width of the label column in every metric line.
 *
 * One value shared by the cache rows and the storage row. Two separate widths was the first
 * attempt and it put the two groups' figures on different verticals - "内存" sat at 136px
 * and "下载" at 168px - which is worse than a slightly wide column for the two-character
 * labels. Sized for the longest label, "数据库".
 */
private val METRIC_LABEL_WIDTH = 56.dp

/**
 * Separator between two rows of the same group.
 *
 * Lighter than [HorizontalDivider]'s default and inset to [ROW_INSET], so it starts on the
 * same vertical as the labels above and below it - a seam inside a card, not a rule across
 * it. Stopping at the label rather than running edge to edge is what keeps the card's left
 * corner looking continuous.
 */
@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = ROW_INSET),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )
}

@Composable
private fun RadioRow(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    description: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // An explicit minimum height is required: inside a verticalScroll Column the
            // row has no intrinsic height of its own, and without it the clickable area
            // collapses and the row becomes untappable.
            .heightIn(min = Sizes.touchTarget)
            .clickable(onClick = onSelect)
            .padding(start = ROW_INSET, end = ROW_INSET, top = Spacing.sm, bottom = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        RadioButton(
            selected = selected,
            onClick = onSelect,
            colors = RadioButtonDefaults.colors(
                selectedColor = MaterialTheme.colorScheme.primary,
                unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
    }
}

/**
 * A row with a switch, and optionally a longer explanation of what the switch does.
 *
 * @param subtitle one line describing the current state. This is the *status* - it says
 *   what is true right now and changes as the switch moves.
 * @param detail an explanation of what the option even is, for the ones whose name alone
 *   does not communicate it. Rendered between the summary row and the divider, inside the
 *   card, because it is part of this setting: pushed out to the group's footnote (where it
 *   used to live) it appeared to describe the whole group rather than one switch, and a
 *   user scanning for "what on earth is 互斥模式" had to first work out which of four rows it
 *   belonged to.
 *
 *   Kept distinct from [subtitle] rather than merged: status is short, changes with the
 *   switch, and belongs on the same line; explanation is long, never changes, and would
 *   drown the status out if they shared a block.
 *
 *   The row's own click target stops above the detail, so tapping the explanation text
 *   (for example to select it) does not silently flip the setting.
 */
@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    detail: String? = null,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Sizes.touchTarget)
                // A disabled row must not react to taps either, otherwise the switch would
                // call back on a device where the preference cannot do anything.
                .clickable(enabled = enabled) { onCheckedChange(!checked) }
                .padding(horizontal = ROW_INSET, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    // Tinted with the theme's primary when the switch is on, so the
                    // current state is legible at a glance without reading the sentence.
                    color = if (enabled && checked) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
        }

        if (detail != null) {
            // Indented to align with the title, not the card edge, so the note reads as
            // being *under* the switch it explains. The hairline above it separates
            // explanation from control without introducing another divider to the card.
            HorizontalDivider(
                modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(
                    start = ROW_INSET,
                    end = ROW_INSET,
                    top = Spacing.sm,
                    bottom = Spacing.md,
                ),
            )
        }
    }
}

/** Every picker the settings screen can open. */
private enum class SettingsSheet {
    Theme,
    Glare,
    LoadProgress,
    Grid,
    Spacing,
    GridQuality,
    ImageQuality,
    DownloadQuality,
    DownloadCollection,
    CacheSize,
    Content,
    Blacklist,
}

/**
 * Width reserved for the trailing control slot, in dp.
 *
 * Every row that has something on its right - a chevron, an action button - puts it in a
 * slot of exactly this width, flush against the row's end padding. That is the whole
 * alignment rule: one slot width, one right edge, no per-row adjustments.
 */
private val TRAILING_SLOT = 24.dp

/**
 * The trailing slot: a fixed-size box that pins its content to the row's right edge.
 *
 * **Why a slot and not just an icon.** The rows on this page end in different things - a
 * chevron, a text button - and each of those brings its own intrinsic width and internal
 * padding. Laying them out inline meant the right edge depended on what the widget happened
 * to measure at, so a chevron and a button could not agree: measured 8dp apart, and on rows
 * with a long value the chevron drifted a further 30px because a second `weight` was
 * competing with the spacer.
 *
 * A fixed-width slot removes both variables. The slot is the last child of a row with no
 * `spacedBy` gap after it, so its right edge *is* the row's content edge - the same one on
 * every row in the group - and whatever sits inside it is centred in that edge.
 */
@Composable
private fun TrailingSlot(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.width(TRAILING_SLOT),
        contentAlignment = Alignment.CenterEnd,
        content = content,
    )
}

/** The chevron, inside a [TrailingSlot]. */
@Composable
private fun RowChevron() {
    TrailingSlot {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            // Nothing here is announced: the row itself is the control, and a screen
            // reader that read "chevron" beside every setting would be describing the
            // decoration.
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
        )
    }
}

/**
 * A setting that shows its current value and opens a picker when tapped.
 *
 * This is what keeps the page short: a group of four options costs one row here and one
 * tap to change, instead of eight rows the user has to scroll past to reach anything else.
 */
@Composable
private fun ValueRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // A hard floor rather than `heightIn`: the value column below is capped to one
            // line, so every row in a card is the same height and the card reads as a
            // table. Before this, a long value (`省流量（约 300 像素，可能发糊）`) wrapped to a
            // second line and pushed its row 57px taller than its neighbours.
            .heightIn(min = Sizes.touchTarget)
            .clickable(onClick = onClick)
            .padding(horizontal = ROW_INSET, vertical = Spacing.md)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        // The value sits beside the title and travels with it, instead of being pushed to
        // the far right by a `weight(1f)` on the title. That weight is what made the column
        // look broken: a short title like `主题` was stretched to half the card and left a
        // stretch of empty space in the middle, so the row read as two unrelated columns
        // rather than one statement. The spacer below is what still reserves the gap when
        // the value *is* short, so the trailing chevron stays pinned to the right edge and
        // the rows line up with each other.
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // The single weighted child. The value used to be weighted too, and two weighted
        // children split the leftover width between them - so the value's share depended on
        // its own text width and the trailing slot landed at a different x on every row
        // (measured 30px apart between "跟随系统" and "原图（流量最大）"). Exactly one
        // weight is what makes the slot's position independent of the text.
        Spacer(modifier = Modifier.weight(1f))
        RowChevron()
    }
}

/**
 * Bottom sheet listing the options of one setting.
 *
 * A modal rather than inline radios because a sheet is dismissed by the same tap that
 * chooses a value, which is one gesture fewer than scrolling back to where the group was.
 *
 * @param description optional second line under each option, for settings whose labels do
 *   not carry enough to choose between them. The cache sizes are the case that forced it:
 *   "1 GB" and "5 GB" are both plausible answers to a question the row never asks, and a
 *   user picking blind will pick the middle one or the biggest one. Omitted everywhere else,
 *   so the sheets that read fine as bare labels stay compact.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceSheet(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    description: ((T) -> String?)? = null,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = Radius.sheetShape,
    ) {
        Column(modifier = Modifier.padding(bottom = Spacing.xl)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
            )
            options.forEach { (option, label) ->
                RadioRow(
                    label = label,
                    selected = option == selected,
                    // A row and its explanation are one target: tapping the description
                    // selects the option it describes, rather than doing nothing.
                    description = description?.invoke(option),
                    onSelect = {
                        onSelect(option)
                        onDismiss()
                    },
                )
            }
        }
    }
}

/**
 * Picks how the "bytes are still arriving" bar looks.
 *
 * A switch, a colour and a thickness - the same shape as [GlareSheet], so the two rows in
 * the appearance group open panels that read the same way.
 *
 * The colour list starts with a "follow the glare" option: the bar and the reveal are two
 * halves of one event, and one colour driving both is the coherent default. Picking an
 * explicit colour decouples them, and that choice is kept independent.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LoadProgressSheet(
    progress: LoadProgress,
    /** The glare's colour, shown on the "follow" swatch so it can be previewed. */
    glareColor: RevealGlareColor,
    onEnabled: (Boolean) -> Unit,
    onColor: (RevealGlareColor?) -> Unit,
    onThickness: (Float) -> Unit,
    onRingSize: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = Radius.sheetShape,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = Spacing.xl),
        ) {
            Text(
                text = "加载进度",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            )
            Text(
                text = "所选画质还在下载时，用一条进度条显示它还要多久。" +
                    "列表和详情页都会显示，不会遮挡画面。加载完成后进度条消失，接上到达光效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )

            // The switch first: with it off nothing else on this panel does anything, so
            // putting the controls below it matches the order they take effect in.
            SwitchRow(
                title = "显示加载进度",
                subtitle = if (progress.enabled) {
                    "已开启"
                } else {
                    "已关闭：不显示进度条，到达光效不受影响"
                },
                checked = progress.enabled,
                onCheckedChange = onEnabled,
            )

            if (progress.enabled) {
                GlareSlider(
                    label = "粗细",
                    value = (progress.thicknessDp - LoadProgress.MIN_THICKNESS_DP) /
                        (LoadProgress.MAX_THICKNESS_DP - LoadProgress.MIN_THICKNESS_DP),
                    valueLabel = "${progress.thicknessDp.toInt()} 像素",
                    onValueChange = { fraction ->
                        onThickness(
                            LoadProgress.MIN_THICKNESS_DP +
                                fraction * (LoadProgress.MAX_THICKNESS_DP - LoadProgress.MIN_THICKNESS_DP),
                        )
                    },
                )

                GlareSlider(
                    label = "大小",
                    value = (progress.ringSizeDp - LoadProgress.MIN_RING_SIZE_DP) /
                        (LoadProgress.MAX_RING_SIZE_DP - LoadProgress.MIN_RING_SIZE_DP),
                    valueLabel = "${progress.ringSizeDp.toInt()} 像素",
                    onValueChange = { fraction ->
                        onRingSize(
                            LoadProgress.MIN_RING_SIZE_DP +
                                fraction * (LoadProgress.MAX_RING_SIZE_DP - LoadProgress.MIN_RING_SIZE_DP),
                        )
                    },
                )

                Text(
                    text = "颜色",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        top = Spacing.md,
                    ),
                )
                Text(
                    text = "第一格是跟随「到达光效」的颜色，后面的可以单独指定。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.lg),
                )
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    // "Follow" first, then the fixed colours. `null` is the follow choice;
                    // the swatch shows the glare's own colour so it previews what will be
                    // drawn without having to go and look.
                    GlareSwatch(
                        color = glareColor,
                        selected = progress.color == null,
                        onClick = { onColor(null) },
                    )
                    RevealGlareColor.entries.forEach { color ->
                        GlareSwatch(
                            color = color,
                            selected = color == progress.color,
                            onClick = { onColor(color) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Picks how the "picture just arrived" glare looks.
 *
 * Three controls: a colour family, a strength and a width. No free colour picker on purpose -
 * see [RevealGlareColor] for why a handful of presets answers the question the user actually
 * has, without letting them land on a colour that is invisible over a white artwork.
 *
 * The swatches are the important part: they show each colour natively rather than naming it,
 * so the choice is made against the colour itself and not a word for it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun GlareSheet(
    glare: RevealGlare,
    onColor: (RevealGlareColor) -> Unit,
    onIntensity: (Float) -> Unit,
    onWidth: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = Radius.sheetShape,
        // Opens fully rather than at the half-height stop: the content - seven swatches and
        // two sliders - needs more than half the screen, and at the partial stop the width
        // slider was left with its thumb half below the bottom edge, which is a control
        // that cannot be grabbed. The scroll stays as a fallback for short screens.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // The sheet is taller than the space it opens into on a short screen, so it
                // has to scroll: without this the last control (the width slider) sat
                // clipped at the bottom edge, and a control that is half off screen is one
                // the user cannot reliably grab.
                .verticalScroll(rememberScrollState())
                .padding(bottom = Spacing.xl),
        ) {
            Text(
                text = "到达光效",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            )
            Text(
                text = "图片加载完成时，一道斜光从画面上掠过。每张图在每个位置只会播一次。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )

            GlareSlider(
                label = "强度",
                value = glare.intensity,
                valueLabel = "${(glare.intensity * 100).toInt()}%",
                onValueChange = onIntensity,
            )
            GlareSlider(
                label = "宽度",
                value = glare.width,
                valueLabel = "${(glare.width * 100).toInt()}%",
                onValueChange = onWidth,
            )

            // The swatches last: they are the answer to "what does it look like", and the
            // sliders above are refinement. Putting the swatches first (as this did) left
            // the width slider half off the bottom edge of a half-height sheet - the control
            // that was least likely to be found was the one that could not be grabbed.
            Text(
                text = "颜色",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(
                    start = Spacing.lg,
                    end = Spacing.lg,
                    top = Spacing.md,
                ),
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                RevealGlareColor.entries.forEach { color ->
                    GlareSwatch(
                        color = color,
                        selected = color == glare.color,
                        onClick = { onColor(color) },
                    )
                }
            }
        }
    }
}

/** One colour choice: the colour itself, with the selected one ringed. */
@Composable
private fun GlareSwatch(
    color: RevealGlareColor,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            // The click target is the whole swatch, set on the outermost box - before the
            // ring, the inner padding and the tinted fill. Putting `clickable` innermost (as
            // this first was) left only the inset circle tappable, which is why tapping a
            // swatch appeared to do nothing.
            .clip(CircleShape)
            .clickable(onClick = onClick)
            // The ring reads on both the pale swatches and the sheet's light background.
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = CircleShape,
            )
            .padding(4.dp)
            .clip(CircleShape)
            .background(color.tint()),
    )
}

/** One of the two sliders, with its name and current value on one heading line. */
@Composable
private fun GlareSlider(
    label: String,
    value: Float,
    valueLabel: String,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.lg)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 32dp rather than the stock 48dp: two of these plus their heading rows were taller
        // than the space the sheet opens into, which pushed the second slider's thumb half
        // off the bottom edge - a control you cannot grab. 32dp still leaves a comfortable
        // drag target for a full-width track.
        Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().height(32.dp),
        )
        // A spacer so the sheet content is always one row taller than the visible area -
        // which is what tells [verticalScroll] there is something to scroll to, and lets
        // the last slider be brought fully on screen on a short device.
        Spacer(modifier = Modifier.height(Spacing.sm))
    }
}

/** Summary row for the blacklist; the tags themselves are edited in a sheet. */
@Composable
private fun BlacklistRow(count: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Sizes.touchTarget)
            .clickable(onClick = onClick)
            .padding(horizontal = ROW_INSET, vertical = Spacing.md)
            .testTag(TAG_BLACKLIST),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        // Same title-beside-value rhythm as [ValueRow]; the two are visually identical
        // rows, so diverging here would show up as a misaligned pair inside one card.
        Text(
            text = "标签黑名单",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = if (count == 0) "未设置" else "$count 个",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.weight(1f))
        RowChevron()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BlacklistSheet(
    blocked: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var showAdd by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = Radius.sheetShape,
    ) {
        Column(modifier = Modifier.padding(bottom = Spacing.xl)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "标签黑名单",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showAdd = true }) { Text("添加") }
            }

            Text(
                text = "被屏蔽的标签不会出现在任何列表里。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )

            if (blocked.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    blocked.forEach { tag ->
                        InputChip(
                            selected = true,
                            onClick = { onRemove(tag) },
                            label = { Text(tag) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "取消屏蔽 $tag",
                                    modifier = Modifier.size(InputChipDefaults.IconSize),
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    if (showAdd) {
        TagInputDialog(
            onConfirm = { tag ->
                onAdd(tag)
                showAdd = false
            },
            onDismiss = { showAdd = false },
        )
    }
}

@Composable
private fun InfoRow(title: String, subtitle: String) {
    Column(Modifier.padding(horizontal = ROW_INSET, vertical = Spacing.sm)) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Database backup status and a manual snapshot action.
 *
 * The subtitle states what the snapshot is *for* rather than just that one exists: a user
 * who does not know the file is a rollback point has no reason to care whether it is there.
 */
@Composable
private fun DataRow(
    hasBackup: Boolean,
    onBackup: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ROW_INSET, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = "本地数据备份", style = MaterialTheme.typography.bodyLarge)
            Text(
                text = if (hasBackup) {
                    "已有备份。安装更新前会自动刷新，可用于回滚。"
                } else {
                    "还没有备份。收藏、下载和浏览记录尚未建立回滚点。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (hasBackup) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
        TextButton(
            onClick = onBackup,
            // `end = 0` for the same reason as the clear button: the label has to stop on
            // the row's content edge, which is the vertical every chevron uses.
            contentPadding = PaddingValues(start = Spacing.sm, end = 0.dp),
            modifier = Modifier.testTag(TAG_BACKUP_DATA),
        ) { Text(if (hasBackup) "重新备份" else "立即备份") }
    }
}
