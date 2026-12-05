package app.yandemobile.client.feature.settings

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
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.BuildConfig
import app.yandemobile.client.core.data.ContentFilter
import app.yandemobile.client.core.data.GridStyle
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.data.ThemeMode
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.util.ImageCacheManager
import app.yandemobile.client.ui.theme.AppSettingsUiState
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing
import app.yandemobile.client.ui.theme.ThemeViewModel

@Composable
fun SettingsRoute(
    settings: AppSettingsUiState,
    onCheckUpdate: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ThemeViewModel = viewModel(factory = ThemeViewModel.factory()),
) {
    SettingsScreen(
        settings = settings,
        onThemeMode = viewModel::setThemeMode,
        onDynamicColor = viewModel::setDynamicColor,
        onGridStyle = viewModel::setGridStyle,
        onGridSpacing = viewModel::setGridSpacing,
        onContentFilter = viewModel::setContentFilter,
        onImageQuality = viewModel::setImageQuality,
        onGridQuality = viewModel::setGridQuality,
        onClearCache = viewModel::clearCache,
        onBlockTag = viewModel::blockTag,
        onUnblockTag = viewModel::unblockTag,
        onCheckUpdate = onCheckUpdate,
        onBackupData = viewModel::backupDatabase,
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

    pendingFilter?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingFilter = null },
            title = { Text("显示更多内容？") },
            text = {
                Text(
                    when (target) {
                        ContentFilter.SAFE_AND_QUESTIONABLE ->
                            "将显示 Safe 和 Questionable 内容，可能包含不适合所有场合的图片。"

                        ContentFilter.ALL ->
                            "将显示包括 Explicit 在内的全部内容。"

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
                .verticalScroll(rememberScrollState()),
        ) {
            SectionHeader("外观")
            ThemeMode.entries.forEach { mode ->
                RadioRow(
                    label = mode.label(),
                    selected = settings.themeMode == mode,
                    onSelect = { onThemeMode(mode) },
                )
            }
            SwitchRow(
                title = "动态取色",
                subtitle = "使用壁纸颜色（Android 12+），会覆盖品牌色",
                checked = settings.dynamicColor,
                onCheckedChange = onDynamicColor,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader("布局")
            GridStyle.entries.forEach { style ->
                RadioRow(
                    label = style.label(),
                    selected = settings.gridStyle == style,
                    onSelect = { onGridStyle(style) },
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "图片间距",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${settings.gridSpacing} dp",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                listOf(
                    SettingsRepository.MIN_GRID_SPACING,
                    8,
                    SettingsRepository.MAX_GRID_SPACING,
                ).distinct().forEach { value ->
                    TextButton(onClick = { onGridSpacing(value) }) {
                        Text(
                            text = "$value",
                            color = if (settings.gridSpacing == value) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader("图片")

            // Two quality settings, because the two surfaces have very different costs:
            // the grid loads dozens of images per scroll, the pager loads one.
            Text(
                text = "列表画质",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = Spacing.lg, top = Spacing.xs),
            )
            ImageQuality.entries.forEach { quality ->
                RadioRow(
                    label = quality.gridLabel(),
                    selected = settings.gridQuality == quality,
                    onSelect = { onGridQuality(quality) },
                )
            }

            Text(
                text = "详情页画质",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = Spacing.lg, top = Spacing.md),
            )
            ImageQuality.entries.forEach { quality ->
                RadioRow(
                    label = quality.imageLabel(),
                    selected = settings.imageQuality == quality,
                    onSelect = { onImageQuality(quality) },
                )
            }

            Text(
                text = "列表画质影响浏览时的流量与清晰度；详情页画质只在你点开大图时生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            )

            CacheRow(
                stats = settings.cacheStats,
                isClearing = settings.isClearingCache,
                onClear = onClearCache,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader("内容")
            ContentFilter.entries.forEach { filter ->
                RadioRow(
                    label = filter.label(),
                    selected = settings.contentFilter == filter,
                    onSelect = {
                        // Narrowing is always allowed; widening needs confirmation.
                        if (filter.ordinal > settings.contentFilter.ordinal) {
                            pendingFilter = filter
                        } else {
                            onContentFilter(filter)
                        }
                    },
                )
            }
            Text(
                text = "默认仅显示 Safe 内容。yande.re 为第三方图站，内容由网站提供。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            )

            BlacklistSection(
                blocked = settings.blockedTags,
                onAdd = onBlockTag,
                onRemove = onUnblockTag,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader("数据")
            DataRow(
                hasBackup = settings.hasDatabaseBackup,
                onBackup = onBackupData,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader("关于")
            InfoRow("Yande Mobile", "非官方第三方客户端，与 yande.re 无关联")
            InfoRow("数据来源", "图片与标签均来自 yande.re 公共 API")
            ActionRow(
                title = "检查更新",
                subtitle = "当前版本 ${BuildConfig.VERSION_NAME}",
                onClick = onCheckUpdate,
                testTag = TAG_CHECK_UPDATE,
            )
        }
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
 * Tag blacklist editor.
 *
 * Blocked tags are applied to every request as `-tag` and re-checked on the response, so the
 * effect is immediate on the next load rather than only on fresh searches.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BlacklistSection(
    blocked: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var showAdd by remember { mutableStateOf(false) }

    if (showAdd) {
        TagInputDialog(
            onConfirm = { tag ->
                onAdd(tag)
                showAdd = false
            },
            onDismiss = { showAdd = false },
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "标签黑名单",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { showAdd = true }) { Text("添加") }
    }

    if (blocked.isEmpty()) {
        Text(
            text = "被屏蔽的标签不会出现在任何列表里。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs),
        )
    } else {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.xs),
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
    ThemeMode.AMOLED -> "纯黑（AMOLED）"
}

/** Test tag for the cache-clear action, so instrumentation need not match on screen text. */
const val TAG_CLEAR_CACHE = "settings_clear_cache"
const val TAG_CHECK_UPDATE = "settings_check_update"
const val TAG_BACKUP_DATA = "settings_backup_data"

private fun GridStyle.label(): String = when (this) {
    GridStyle.STAGGERED -> "瀑布流"
    GridStyle.TWO_COLUMNS -> "双列网格"
    GridStyle.THREE_COLUMNS -> "三列网格"
}

private fun ContentFilter.label(): String = when (this) {
    ContentFilter.SAFE -> "仅 Safe"
    ContentFilter.SAFE_AND_QUESTIONABLE -> "Safe + Questionable"
    ContentFilter.ALL -> "全部内容"
}

private fun ImageQuality.imageLabel(): String = when (this) {
    ImageQuality.PREVIEW -> "预览"
    ImageQuality.SAMPLE -> "中等（推荐）"
    ImageQuality.JPEG -> "高清"
    ImageQuality.ORIGINAL -> "原图（流量最大）"
}

/** Grid labels spell out the pixel size, because that is what "blurry" actually means. */
private fun ImageQuality.gridLabel(): String = when (this) {
    ImageQuality.PREVIEW -> "省流量（300px，可能发糊）"
    ImageQuality.SAMPLE -> "标准（1500px，推荐）"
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
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Sizes.touchTarget)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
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

/**
 * A tappable row that opens another screen.
 *
 * Visually matches [InfoRow] but carries a chevron, because a row that navigates and a row
 * that only reports must not look identical.
 */
@Composable
private fun ActionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Sizes.touchTarget)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
