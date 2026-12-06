package app.yandemobile.client.feature.favorite

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

/**
 * "Which folder?" sheet, opened by a long press on a heart.
 *
 * Deliberately the twin of [app.yandemobile.client.feature.downloads.CollectionPickerSheet]:
 * the two actions sit beside each other in the detail toolbar and on every grid tile, so a
 * long press on either has to look and behave the same way. Sharing one implementation per
 * concept keeps that true without the callers having to coordinate.
 *
 * The default bucket is included here — unlike the favourites screen's tab strip, which
 * hides it because there it would be redundant. When filing a *new* save, "the default
 * folder" is a real destination the user may want.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoriteFolderPickerSheet(
    folders: List<FavoriteFolder>,
    /** Folder the post currently sits in, ticked so a move's origin is visible. */
    currentFolderId: Long,
    /** Post title shown under the header, so the user knows what is being saved. */
    caption: String? = null,
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit,
    onCreateAndPick: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCreateDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .testTag(TAG_FOLDER_PICKER),
        ) {
            Text(
                text = "保存到收藏夹",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = Spacing.md),
            )
            if (caption != null) {
                Text(
                    text = caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = 2.dp),
                )
            }

            LazyColumn(
                modifier = Modifier.padding(top = Spacing.sm),
                // Bounded so a long folder list cannot grow the sheet past the screen.
                contentPadding = PaddingValues(bottom = Spacing.sm),
            ) {
                items(items = folders, key = { it.id }) { folder ->
                    FolderPickerRow(
                        folder = folder,
                        selected = folder.id == currentFolderId,
                        onClick = { onPick(folder.id) },
                    )
                }

                item {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = Spacing.xs),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showCreateDialog = true }
                            .padding(horizontal = Spacing.md, vertical = Spacing.md)
                            .testTag(TAG_FOLDER_PICKER_CREATE),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            modifier = Modifier.size(Sizes.iconSmall),
                        )
                        Text(
                            text = "新建收藏夹并保存",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        FavoriteFolderNameDialog(
            initial = "",
            confirmLabel = "创建并保存",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                showCreateDialog = false
                onCreateAndPick(name)
            },
        )
    }
}

@Composable
private fun FolderPickerRow(
    folder: FavoriteFolder,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.md, vertical = Spacing.md)
            .testTag("folder_pick_${folder.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folder.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            // "全部收藏" is not a real containment — it is where unfiled favourites live.
            // Saying so avoids the impression that picking it copies the post somewhere.
            Text(
                text = if (folder.isDefault) {
                    "未分类的收藏 · ${folder.count} 张"
                } else {
                    "${folder.count} 张"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(Sizes.iconSmall),
            )
        }
    }
}

/**
 * Name prompt for creating a favourites folder.
 *
 * Shared by the favourites screen and the picker sheet so that creating a folder looks the
 * same wherever it is triggered.
 */
@Composable
internal fun FavoriteFolderNameDialog(
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember(initial) { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.isBlank()) "新建收藏夹" else "重命名收藏夹") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                label = { Text("名称") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TAG_FOLDER_NAME_FIELD),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value) },
                enabled = value.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

const val TAG_FOLDER_PICKER = "favorite_folder_picker"
const val TAG_FOLDER_PICKER_CREATE = "favorite_folder_picker_create"
const val TAG_FOLDER_NAME_FIELD = "favorite_folder_name_field"
