package app.yandemobile.client.feature.gallery.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.yandemobile.client.core.model.TagQuery

/**
 * Horizontal strip of the active filter tags, each removable, plus an affordance to add
 * another one.
 *
 * A single scrolling row rather than a wrapping FlowRow: the bar keeps a fixed height so
 * adding a tag cannot push the grid down and shift its scroll position.
 */
@Composable
fun TagFilterBar(
    query: TagQuery,
    onRemoveTag: (String) -> Unit,
    onAddTag: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items = query.tags, key = { it }) { tag ->
            // Tapping the chip itself removes it - the fastest way to undo a filter.
            InputChip(
                selected = true,
                onClick = { onRemoveTag(tag) },
                label = { Text(text = tag, style = MaterialTheme.typography.labelMedium) },
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "移除标签 $tag",
                        modifier = Modifier.size(InputChipDefaults.IconSize),
                    )
                },
                colors = InputChipDefaults.inputChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            )
        }

        item(key = ADD_CHIP_KEY) {
            AssistChip(
                onClick = onAddTag,
                label = { Text("添加标签", style = MaterialTheme.typography.labelMedium) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
            )
        }
    }
}

private const val ADD_CHIP_KEY = "__add_tag__"
