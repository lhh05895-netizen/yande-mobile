package app.yandemobile.client.feature.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.ui.theme.Spacing

/**
 * Horizontal strip of collection chips.
 *
 * Deliberately the same shape as the favourites screen's folder bar: both screens answer
 * "which bucket am I looking at" with the same control in the same place, so the two do not
 * have to be learned separately. The download screen previously used a dropdown in the
 * title, which hid the collection list behind a tap and made the two screens feel like
 * different apps.
 */
@Composable
fun CollectionBar(
    collections: List<DownloadCollection>,
    selectedId: Long,
    /** Collection a plain download tap files into; marked with a filled star. */
    defaultId: Long,
    onSelect: (Long) -> Unit,
    onSetDefault: (Long) -> Unit,
    onRename: (DownloadCollection) -> Unit,
    onDelete: (DownloadCollection) -> Unit,
) {
    // Which chip's menu is open. Hoisted so opening one closes any other and the state
    // survives the row recycling items off screen.
    var menuFor by remember { mutableStateOf<DownloadCollection?>(null) }

    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(TAG_COLLECTION_ROW),
    ) {
        items(items = collections, key = { it.id }) { collection ->
            CollectionChip(
                collection = collection,
                isSelected = collection.id == selectedId,
                isDefault = collection.id == defaultId,
                menuOpen = menuFor?.id == collection.id,
                onSelect = { onSelect(collection.id) },
                onSetDefault = { onSetDefault(collection.id) },
                onOpenMenu = { menuFor = collection },
                onCloseMenu = { menuFor = null },
                onRename = onRename,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
private fun CollectionChip(
    collection: DownloadCollection,
    isSelected: Boolean,
    isDefault: Boolean,
    menuOpen: Boolean,
    onSelect: () -> Unit,
    onSetDefault: () -> Unit,
    onOpenMenu: () -> Unit,
    onCloseMenu: () -> Unit,
    onRename: (DownloadCollection) -> Unit,
    onDelete: (DownloadCollection) -> Unit,
) {
    // One control per chip: the star marks the default and doubles as the way to change it.
    // The manage menu only appears on the selected chip, and never on the built-in one
    // because its folder predates collections and cannot be renamed or removed.
    val showStar = !isSelected || isDefault
    val showMenuHandle = isSelected && !collection.isDefault

    Box {
        FilterChip(
            selected = isSelected,
            onClick = onSelect,
            label = {
                Text(
                    text = if (collection.count > 0) {
                        "${collection.name} ${collection.count}"
                    } else {
                        collection.name
                    },
                )
            },
            trailingIcon = when {
                showMenuHandle -> {
                    {
                        Icon(
                            imageVector = Icons.Filled.ArrowDropDown,
                            contentDescription = "管理「${collection.name}」",
                            modifier = Modifier
                                .size(InputChipDefaults.IconSize)
                                .clickable { onOpenMenu() }
                                .testTag("collection_menu_${collection.id}"),
                        )
                    }
                }

                showStar -> {
                    {
                        // A tight, circular hit area rather than a bare clickable Icon.
                        // Material's minimum touch target inflates an icon inside a chip to
                        // 48dp, which covered most of the chip and made "switch to this
                        // collection" land on "make it the default" instead. 24dp is small
                        // enough to leave the label tappable and still hits reliably when
                        // deliberately aimed at.
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(STAR_TOUCH_SIZE)
                                .clip(CircleShape)
                                .clickable(enabled = !isDefault) { onSetDefault() }
                                .testTag("collection_default_${collection.id}"),
                        ) {
                            Icon(
                                imageVector = if (isDefault) {
                                    Icons.Filled.Star
                                } else {
                                    Icons.Filled.Check
                                },
                                contentDescription = if (isDefault) {
                                    "默认下载集合"
                                } else {
                                    "设为默认下载集合"
                                },
                                tint = if (isDefault) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                },
                                modifier = Modifier.size(InputChipDefaults.IconSize),
                            )
                        }
                    }
                }

                else -> null
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primary,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier.testTag("collection_${collection.id}"),
        )

        if (menuOpen && !collection.isDefault) {
            DropdownMenu(expanded = true, onDismissRequest = onCloseMenu) {
                DropdownMenuItem(
                    text = { Text("重命名") },
                    onClick = {
                        onCloseMenu()
                        onRename(collection)
                    },
                )
                DropdownMenuItem(
                    text = { Text("删除") },
                    onClick = {
                        onCloseMenu()
                        onDelete(collection)
                    },
                )
            }
        }
    }
}

/**
 * Hit area for the default-marker inside a chip.
 *
 * Deliberately smaller than Material's 48dp minimum touch target: that minimum is what
 * made the star swallow the whole chip. 24dp is still a comfortable target when aimed at,
 * and it leaves the collection name tappable for the common action.
 */
private val STAR_TOUCH_SIZE = 24.dp

const val TAG_COLLECTION_ROW = "download_collection_row"
