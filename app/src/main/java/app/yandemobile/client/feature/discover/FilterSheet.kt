package app.yandemobile.client.feature.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.model.SortOrder
import app.yandemobile.client.core.model.TimeWindow
import app.yandemobile.client.ui.theme.Radius
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

/**
 * Filter bottom sheet.
 *
 * A local copy is edited here and handed back only on "完成", so dismissing the sheet leaves
 * the gallery untouched.
 *
 * **Every option shown maps to a query the server genuinely supports.** Two rows were
 * removed rather than repaired:
 *
 * * *图片方向* sent the tags `portrait` / `landscape`. `portrait` does not exist on this
 *   site (it returned nothing at all); `landscape` does exist but is an ordinary subject
 *   tag meaning "风景", so selecting 横图 quietly searched for scenery instead of for wide
 *   images — it looked like it worked while answering a different question. Moebooru
 *   compares dimensions only against numeric literals, so there is no expression for
 *   "taller than it is wide" and the row could not be made correct.
 * * *评分下限* was a second way to say "popular", duplicating the sort list. The sort
 *   section already covers that intent in one control instead of two.
 *
 * What remains is one row that actually narrows results and a sort section that orders
 * them. Both are laid out as chips rather than a single value behind a fold-out: with only
 * four options each, the fold cost a tap per choice and hid the current selection behind
 * the row's trailing label.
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = Radius.sheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = Spacing.xl)
                .verticalScroll(rememberScrollState())
                .heightIn(max = 560.dp),
        ) {
            SheetHeader()

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            SectionLabel("发布时间")
            TimeWindow.entries.forEach { option ->
                OptionRow(
                    label = option.label,
                    selected = draft.timeWindow == option,
                    onSelect = { draft = draft.copy(timeWindow = option) },
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            SectionLabel("排序")
            SortOrder.entries.forEach { option ->
                OptionRow(
                    label = option.label,
                    selected = draft.sortOrder == option,
                    onSelect = { draft = draft.copy(sortOrder = option) },
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Split actions rather than one "reset" buried under the list: with the sheet
            // this short, a reset that silently leaves it open reads as nothing happening.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { draft = PostFilter.Default },
                    // Nothing to reset is a dead control; the label stays but the action is
                    // off, which is clearer than hiding a button that keeps moving.
                    enabled = !draft.isDefault,
                ) {
                    Text("重置筛选")
                }
                TextButton(onClick = { onApply(draft) }) {
                    Text("完成", color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun SheetHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "筛选",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(
            start = Spacing.lg,
            top = Spacing.md,
            bottom = Spacing.xs,
        ),
    )
}

/**
 * One selectable option.
 *
 * Selection is shown by a tinted label plus a check that occupies a fixed slot, so the row
 * keeps its height and the text does not shift as the choice moves between rows. The whole
 * row is the target, which is the difference the fold-out list made: there, the tap had to
 * land on the value, here anywhere on the line works.
 */
@Composable
private fun OptionRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
            .semantics {
                contentDescription = if (selected) "$label，已选中" else label
            },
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

        // A fixed-size slot that is either a check or nothing. Drawing the check always and
        // flipping its alpha would be simpler, but an invisible icon still contributes its
        // semantics, and the row would announce "selected" for every option.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(Sizes.icon),
        ) {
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
}
