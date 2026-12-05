package app.yandemobile.client.feature.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.unit.dp
import app.yandemobile.client.core.model.Orientation
import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.model.ScoreFloor
import app.yandemobile.client.core.model.SortOrder
import app.yandemobile.client.core.model.TimeWindow
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

/** The three expandable rows at the top of the sheet. */
private enum class FilterRow(val label: String) {
    ORIENTATION("图片方向"),
    SCORE("评分下限"),
    TIME("发布时间"),
}

/**
 * Filter bottom sheet.
 *
 * Follows the reference layout: expandable rows that reveal a radio list, a separate sort
 * section, and a reset action. A local copy is edited here and handed back only on "完成",
 * so dismissing the sheet leaves the gallery untouched.
 *
 * Every row maps to a query the server actually supports. There is deliberately no language
 * or page-count row, because yande.re has neither field and a row that cannot filter would
 * be a dead control.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterSheet(
    initial: PostFilter,
    onDismiss: () -> Unit,
    onApply: (PostFilter) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var draft by remember { mutableStateOf(initial) }
    var expanded by remember { mutableStateOf<FilterRow?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = Radius.sheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.xl)) {
            SheetHeader(onDone = { onApply(draft) })

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                ExpandableRow(
                    label = FilterRow.ORIENTATION.label,
                    value = draft.orientation.label,
                    isActive = draft.orientation != Orientation.ANY,
                    isExpanded = expanded == FilterRow.ORIENTATION,
                    onToggle = { expanded = expanded.toggle(FilterRow.ORIENTATION) },
                )
                if (expanded == FilterRow.ORIENTATION) {
                    Orientation.entries.forEach { option ->
                        RadioRow(
                            label = option.label,
                            selected = draft.orientation == option,
                            onSelect = { draft = draft.copy(orientation = option) },
                        )
                    }
                }

                ExpandableRow(
                    label = FilterRow.SCORE.label,
                    value = draft.scoreFloor.label,
                    isActive = draft.scoreFloor != ScoreFloor.ANY,
                    isExpanded = expanded == FilterRow.SCORE,
                    onToggle = { expanded = expanded.toggle(FilterRow.SCORE) },
                )
                if (expanded == FilterRow.SCORE) {
                    ScoreFloor.entries.forEach { option ->
                        RadioRow(
                            label = option.label,
                            selected = draft.scoreFloor == option,
                            onSelect = { draft = draft.copy(scoreFloor = option) },
                        )
                    }
                }

                ExpandableRow(
                    label = FilterRow.TIME.label,
                    value = draft.timeWindow.label,
                    isActive = draft.timeWindow != TimeWindow.ALL,
                    isExpanded = expanded == FilterRow.TIME,
                    onToggle = { expanded = expanded.toggle(FilterRow.TIME) },
                )
                if (expanded == FilterRow.TIME) {
                    TimeWindow.entries.forEach { option ->
                        RadioRow(
                            label = option.label,
                            selected = draft.timeWindow == option,
                            onSelect = { draft = draft.copy(timeWindow = option) },
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )

                Text(
                    text = "排序",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(
                        start = Spacing.lg,
                        top = Spacing.sm,
                        bottom = Spacing.xs,
                    ),
                )

                SortOrder.entries.forEach { option ->
                    RadioRow(
                        label = option.label,
                        selected = draft.sortOrder == option,
                        onSelect = { draft = draft.copy(sortOrder = option) },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            TextButton(
                onClick = { draft = PostFilter.Default },
                modifier = Modifier.padding(start = Spacing.sm, top = Spacing.sm),
            ) {
                Text("重置筛选", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** Collapses the given row when it is already open, otherwise opens it. */
private fun FilterRow?.toggle(row: FilterRow): FilterRow? =
    if (this == row) null else row

@Composable
private fun SheetHeader(onDone: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "筛选",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        TextButton(onClick = onDone) {
            Text("完成", color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ExpandableRow(
    label: String,
    value: String,
    isActive: Boolean,
    isExpanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            // An active filter is tinted so the user can see the sheet is narrowing
            // results without expanding every row.
            color = if (isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Icon(
            imageVector = if (isExpanded) {
                Icons.Filled.KeyboardArrowUp
            } else {
                Icons.Filled.KeyboardArrowDown
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(start = Spacing.xs)
                .size(Sizes.iconSmall),
        )
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(start = Spacing.xxl, end = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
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
