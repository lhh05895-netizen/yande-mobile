package app.yandemobile.client.feature.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.yandemobile.client.BuildConfig
import app.yandemobile.client.core.update.AvailableRelease
import app.yandemobile.client.ui.theme.Spacing

/**
 * Hosts the update sheet and owns its ViewModel.
 *
 * The dialog is rendered only while the phase is not [UpdateUiPhase.Idle], so the caller can
 * keep it permanently in the composition and drive everything through [UpdateViewModel.check].
 */
@Composable
fun UpdateDialog(
    viewModel: UpdateViewModel,
    onDismiss: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state.phase is UpdateUiPhase.Idle) return

    UpdateDialogContent(
        state = state,
        onCheckAgain = viewModel::check,
        onDownload = viewModel::download,
        onInstall = viewModel::install,
        onOpenPermissionSettings = viewModel::openInstallPermissionSettings,
        onDismiss = {
            viewModel.dismiss()
            onDismiss()
        },
    )
}

@Composable
private fun UpdateDialogContent(
    state: UpdateUiState,
    onCheckAgain: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val currentVersion = BuildConfig.VERSION_NAME

    // A download in flight must not be dismissed by tapping outside: the APK has already
    // been written to cacheDir and the state would be lost mid-transfer.
    val dismissible = !state.isBusy

    AlertDialog(
        onDismissRequest = { if (dismissible) onDismiss() },
        title = {
            Text(
                when (val phase = state.phase) {
                    UpdateUiPhase.Checking -> "正在检查更新"
                    UpdateUiPhase.UpToDate -> "已是最新版本"
                    is UpdateUiPhase.Available -> "发现新版本 ${phase.release.version}"
                    is UpdateUiPhase.Downloading ->
                    if (phase.isDeterminate) "正在下载 ${phase.percent}%" else "正在下载"
                    is UpdateUiPhase.Ready -> "准备安装"
                    is UpdateUiPhase.Failed -> "检查更新失败"
                    UpdateUiPhase.Idle -> ""
                }
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                when (val phase = state.phase) {
                    UpdateUiPhase.Idle -> Unit

                    UpdateUiPhase.Checking -> RowOfProgress()

                    UpdateUiPhase.UpToDate -> Text("当前版本 $currentVersion 已经是最新的。")

                    is UpdateUiPhase.Available -> ReleaseNotes(phase.release, currentVersion)

                    is UpdateUiPhase.Downloading ->
                    if (phase.isDeterminate) {
                        LinearProgressIndicator(
                            progress = { phase.percent / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(TAG_UPDATE_PROGRESS),
                        )
                    } else {
                        // No total size known, so an indeterminate bar plus the bytes received
                        // is the honest report. A determinate bar pinned at 0 would claim no
                        // progress had been made, which is the bug being replaced here.
                        Column {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(TAG_UPDATE_PROGRESS),
                            )
                            Text(
                                text = "已下载 ${formatReceived(phase.receivedBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    is UpdateUiPhase.Ready -> {
                        Text("安装包已下载完成。")
                        if (state.requiresInstallPermission) {
                            Text(
                                text = "系统还没有允许本应用安装应用。请先在设置中开启；" +
                                    "开启后返回这里再点一次安装。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else {
                            Text(
                                text = "点击安装后，系统会显示安装确认。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    is UpdateUiPhase.Failed ->
                        Text(phase.message, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            when (state.phase) {
                // Progress is the only thing on screen while work runs; no action to offer.
                UpdateUiPhase.Checking, is UpdateUiPhase.Downloading -> Unit

                is UpdateUiPhase.Available -> TextButton(
                    onClick = onDownload,
                    modifier = Modifier.testTag(TAG_UPDATE_DOWNLOAD),
                ) { Text("下载") }

                is UpdateUiPhase.Ready -> TextButton(
                    onClick = if (state.requiresInstallPermission) {
                        onOpenPermissionSettings
                    } else {
                        onInstall
                    },
                    modifier = Modifier.testTag(TAG_UPDATE_INSTALL),
                ) {
                    Text(if (state.requiresInstallPermission) "去设置" else "安装")
                }

                is UpdateUiPhase.Failed -> TextButton(onClick = onCheckAgain) { Text("重试") }

                UpdateUiPhase.UpToDate -> TextButton(onClick = onDismiss) { Text("好的") }

                UpdateUiPhase.Idle -> Unit
            }
        },
        dismissButton = {
            // Nothing to cancel while work is running; the primary action is the progress.
            if (!state.isBusy) {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        },
    )
}

@Composable
private fun RowOfProgress() {
    CircularProgressIndicator(
        modifier = Modifier.size(20.dp),
        strokeWidth = 2.dp,
    )
}

@Composable
private fun ReleaseNotes(release: AvailableRelease, currentVersion: String) {
    Text("当前版本 $currentVersion → ${release.version}")
    Text(
        text = formatSize(release.sizeBytes),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (release.notes.isNotBlank()) {
        // Capped so a long changelog scrolls inside the dialog instead of pushing the
        // buttons off screen on a small phone.
        Text(
            text = release.notes,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .verticalScroll(rememberScrollState())
                .padding(top = Spacing.xs),
        )
    }
}

/** Human-sized file size; the APK is a few MB, so KB/MB is the whole range that matters. */
private fun formatSize(bytes: Long): String = when {
    bytes <= 0L -> "大小未知"
    bytes < 1024 * 1024 -> "${(bytes / 1024).coerceAtLeast(1)} KB"
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}

/**
 * Bytes received so far, for the indeterminate case.
 *
 * Distinct from [formatSize] on purpose: that one says "大小未知" for zero, which is right when
 * describing a *total* and wrong when describing *how much has arrived* - a download that has
 * just started has genuinely received nothing yet, and should say so rather than "unknown".
 */
private fun formatReceived(bytes: Long): String = when {
    bytes < 1024 * 1024 -> "${(bytes / 1024).coerceAtLeast(1)} KB"
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}

const val TAG_UPDATE_PROGRESS = "update_progress"
const val TAG_UPDATE_DOWNLOAD = "update_download"
const val TAG_UPDATE_INSTALL = "update_install"
