package app.yandemobile.client.feature.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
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
import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

/**
 * "Which collection?" sheet, opened by a long press on a download button.
 *
 * A bottom sheet rather than a dropdown: it is reached from several screens (detail pager,
 * grid tiles, favourites) and has to fit an arbitrary number of collections plus a create
 * action, which a menu anchored to a toolbar icon cannot do without scrolling somewhere
 * awkward.
 *
 * Creating a collection from here also downloads into it. Making the user create it, wait
 * for the sheet to close and then find the button again would be two extra taps for the one
 * case where the intent is unambiguous.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionPickerSheet(
    collections: List<DownloadCollection>,
    /** Currently selected collection, ticked so the default destination is obvious. */
    selectedId: Long,
    /** File name shown under the title so the user knows what is about to be saved. */
    fileName: String? = null,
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
                .testTag(TAG_COLLECTION_PICKER),
        ) {
            Text(
                text = "保存到哪个集合",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = Spacing.md),
            )
            if (fileName != null) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = 2.dp),
                )
            }

            LazyColumn(
                modifier = Modifier.padding(top = Spacing.sm),
                // Bounded so a long collection list cannot grow the sheet past the screen.
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    bottom = Spacing.sm,
                ),
            ) {
                items(items = collections, key = { it.id }) { collection ->
                    CollectionPickerRow(
                        collection = collection,
                        selected = collection.id == selectedId,
                        onClick = { onPick(collection.id) },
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
                            .testTag(TAG_COLLECTION_PICKER_CREATE),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            modifier = Modifier.size(Sizes.iconSmall),
                        )
                        Text(
                            text = "新建集合并保存",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CollectionNameDialog(
            title = "新建集合并保存",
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
private fun CollectionPickerRow(
    collection: DownloadCollection,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.md, vertical = Spacing.md)
            .testTag("collection_pick_${collection.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = collection.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            // The folder name is shown because that is what the user will see in their
            // gallery app; without it "壁纸/夏天" silently becoming "壁纸 夏天" is a
            // surprise the first time they go looking for it.
            //
            // Uses the *destination* rather than `storageName`: a collection pointed at an
            // existing folder writes to `folderPath`, so showing the name-derived one would
            // name a directory that holds none of these files.
            Text(
                text = "Pictures/${collection.directoryUnderPictures} · ${collection.count} 张",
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

const val TAG_COLLECTION_PICKER = "collection_picker"
const val TAG_COLLECTION_PICKER_CREATE = "collection_picker_create"
