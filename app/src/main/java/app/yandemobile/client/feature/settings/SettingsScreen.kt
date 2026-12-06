package app.yandemobile.client.feature.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.yandemobile.client.BuildConfig
import app.yandemobile.client.core.data.ContentFilter
import app.yandemobile.client.core.data.GridStyle
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.data.ThemeMode
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.util.ImageCacheManager
import app.yandemobile.client.ui.theme.AppSettingsUiState
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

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
    onDownloadCollection: (Long) -> Unit,
    onFavoriteDownloadExclusive: (Boolean) -> Unit,
    onExclusiveNoticeShown: () -> Unit,
    onClearCache: () -> Unit,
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
        onDownloadCollection = onDownloadCollection,
        onFavoriteDownloadExclusive = onFavoriteDownloadExclusive,
        onExclusiveNoticeShown = onExclusiveNoticeShown,
        onClearCache = onClearCache,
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
    onDownloadCollection: (Long) -> Unit,
    onFavoriteDownloadExclusive: (Boolean) -> Unit,
    onExclusiveNoticeShown: () -> Unit,
    onClearCache: () -> Unit,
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

            SectionHeader("外观")
            ValueRow(
                title = "主题",
                value = settings.themeMode.label(),
                onClick = { sheet = SettingsSheet.Theme },
                testTag = TAG_THEME,
            )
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

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader("浏览")
            ValueRow(
                title = "网格布局",
                value = settings.gridStyle.label(),
                onClick = { sheet = SettingsSheet.Grid },
                testTag = TAG_GRID_STYLE,
            )
            ValueRow(
                title = "图片间距",
                value = "${settings.gridSpacing} 像素",
                onClick = { sheet = SettingsSheet.Spacing },
                testTag = TAG_GRID_SPACING,
            )
            ValueRow(
                title = "列表画质",
                value = settings.gridQuality.gridLabel(),
                onClick = { sheet = SettingsSheet.GridQuality },
                testTag = TAG_GRID_QUALITY,
            )
            ValueRow(
                title = "详情页画质",
                value = settings.imageQuality.imageLabel(),
                onClick = { sheet = SettingsSheet.ImageQuality },
                testTag = TAG_IMAGE_QUALITY,
            )
            Hint("列表画质影响浏览时的流量；详情页画质只在你点开大图时生效。")

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader("内容")
            ValueRow(
                title = "内容过滤",
                value = settings.contentFilter.label(),
                onClick = { sheet = SettingsSheet.Content },
                testTag = TAG_CONTENT_FILTER,
            )
            Hint("默认只请求安全内容，因此列表会比网页少。想看与网页一致的结果，选「全部内容」。")
            BlacklistRow(
                count = settings.blockedTags.size,
                onClick = { sheet = SettingsSheet.Blacklist },
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader("存储")
            ValueRow(
                title = "默认下载集合",
                value = settings.downloadCollectionName,
                onClick = { sheet = SettingsSheet.DownloadCollection },
                testTag = TAG_DOWNLOAD_COLLECTION,
            )
            Hint("下载的图片会保存到相册的 Pictures/<集合名> 目录；在下载页长按下载按钮可以临时选择其他集合。")

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader("收藏与下载")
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
            )
            Hint(
                "开启后下载优先：已下载的图片不能收藏，收藏后下载成功会自动取消收藏。" +
                    "开启时会自动清理既已下载又在收藏中的记录，下载文件与下载列表不受影响。"
            )
            CacheRow(
                stats = settings.cacheStats,
                isClearing = settings.isClearingCache,
                onClear = onClearCache,
            )
            DataRow(
                hasBackup = settings.hasDatabaseBackup,
                onBackup = onBackupData,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader("关于")
            ValueRow(
                title = "检查更新",
                value = "当前 ${BuildConfig.VERSION_NAME}",
                onClick = onCheckUpdate,
                testTag = TAG_CHECK_UPDATE,
            )
            InfoRow("Yande Mobile", "非官方客户端，与 yande.re 无关联")
            InfoRow("数据来源", "图片与标签均来自 yande.re 公共 API")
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
 * Image cache usage and a clear action.
 *
 * The two components are listed separately because they behave differently: clearing disk
 * alone would appear to do nothing while decoded bitmaps stay resident, so the action clears
 * both and the row reports both.
 */
@Composable
private fun CacheRow(
    stats: ImageCacheManager.CacheStats,
    isClearing: Boolean,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = "图片缓存", style = MaterialTheme.typography.bodyLarge)
            Text(
                text = "内存 ${ImageCacheManager.formatSize(stats.memoryBytes)} · " +
                    "磁盘 ${ImageCacheManager.formatSize(stats.diskBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isClearing) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
            )
        } else {
            TextButton(
                onClick = onClear,
                modifier = Modifier.testTag(TAG_CLEAR_CACHE),
            ) { Text("清除") }
        }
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
const val TAG_CHECK_UPDATE = "settings_check_update"
const val TAG_BACKUP_DATA = "settings_backup_data"
const val TAG_THEME = "settings_theme"
const val TAG_GRID_STYLE = "settings_grid_style"
const val TAG_GRID_SPACING = "settings_grid_spacing"
const val TAG_GRID_QUALITY = "settings_grid_quality"
const val TAG_IMAGE_QUALITY = "settings_image_quality"
const val TAG_DOWNLOAD_COLLECTION = "settings_download_collection"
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

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = Spacing.lg, top = Spacing.lg, bottom = Spacing.sm),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // An explicit minimum height is required: inside a verticalScroll Column the
            // row has no intrinsic height of its own, and without it the clickable area
            // collapses and the row becomes untappable.
            .heightIn(min = Sizes.touchTarget)
            .clickable(onClick = onSelect)
            .padding(start = Spacing.lg, end = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f),
        )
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

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Sizes.touchTarget)
            // A disabled row must not react to taps either, otherwise the switch would
            // call back on a device where the preference cannot do anything.
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

/** One-line explanatory text, used under the group it describes. */
@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
    )
}

/** Every picker the settings screen can open. */
private enum class SettingsSheet {
    Theme,
    Grid,
    Spacing,
    GridQuality,
    ImageQuality,
    DownloadCollection,
    Content,
    Blacklist,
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
            .heightIn(min = Sizes.touchTarget)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
        )
    }
}

/**
 * Bottom sheet listing the options of one setting.
 *
 * A modal rather than inline radios because a sheet is dismissed by the same tap that
 * chooses a value, which is one gesture fewer than scrolling back to where the group was.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceSheet(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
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
                    onSelect = {
                        onSelect(option)
                        onDismiss()
                    },
                )
            }
        }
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
            .padding(horizontal = Spacing.lg, vertical = Spacing.md)
            .testTag(TAG_BLACKLIST),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = "标签黑名单",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = if (count == 0) "未设置" else "$count 个",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
        )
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
    Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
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
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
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
            modifier = Modifier.testTag(TAG_BACKUP_DATA),
        ) { Text(if (hasBackup) "重新备份" else "立即备份") }
    }
}
