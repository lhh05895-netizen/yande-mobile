package app.yandemobile.client.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType

/**
 * Page-number entry for the pager bar.
 *
 * The validation rules live in [validatePageInput] rather than in the dialog so they can be
 * reasoned about (and later unit-tested) on their own; the dialog is only presentation.
 *
 * @param totalPages the known page count, or **null when the server does not report one**.
 *   Null does not disable the jump: typing a page number is meaningful without knowing the
 *   end, and asking the server for a page that does not exist simply returns nothing, which
 *   the gallery already handles. It only changes which upper bound can be enforced.
 */
@Composable
fun PagerJumpDialog(
    currentPage: Int,
    totalPages: Int?,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var input by remember { mutableStateOf(currentPage.toString()) }
    val focusRequester = remember { FocusRequester() }

    val error = validatePageInput(input, totalPages)
    val page = input.toIntOrNull()

    // Selecting the prefilled value means typing replaces it, which is what "jump to a
    // different page" always means in practice.
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("跳转到页码") },
        text = {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = { raw ->
                        // Filtered here as well as validated below: letting letters into the
                        // box only to reject them afterwards reads as the app being broken.
                        input = raw.filter { it.isDigit() }.take(MAX_PAGE_DIGITS)
                    },
                    singleLine = true,
                    isError = error != null,
                    supportingText = {
                        Text(
                            text = error ?: totalPages?.let { "共 $it 页" }
                                ?: "输入任意页码，超出范围的页会显示为空",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (error != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .focusRequester(focusRequester)
                        .fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                // Disabled while invalid, so an illegal page cannot be submitted at all.
                onClick = { page?.let(onConfirm) },
                enabled = error == null && page != null,
            ) { Text("跳转") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** Keeps the field from accepting a page number far longer than any real gallery has. */
private const val MAX_PAGE_DIGITS = 6

/**
 * Sanity ceiling used when the server does not report a total.
 *
 * Not a guess at the real page count - it exists only to reject obviously nonsense input
 * like `999999` before it reaches the network. yande.re happily serves pages far beyond this,
 * so it is deliberately generous rather than tight.
 */
private const val OPEN_ENDED_MAX_PAGE = 100_000

/**
 * Validates raw page input.
 *
 * @return null when [input] is a usable page number, otherwise the message to show.
 *
 * Rules, in the order a user is likely to trip them:
 * * blank -> ask for a number (this is what appears the moment the field is cleared)
 * * not a number -> ask for a valid page
 * * `< 1` -> the first page is the floor
 * * `> totalPages` (only when the total is known) -> the last page is the ceiling,
 *   **inclusive**: a partial final page is still a real, reachable page, so jumping to it
 *   must be allowed.
 */
internal fun validatePageInput(input: String, totalPages: Int?): String? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return "请输入页码"

    val value = trimmed.toIntOrNull() ?: return "请输入有效的整数页码"
    if (value < 1) return "页码不能小于 1"

    if (totalPages != null) {
        if (value > totalPages) return "页码不能超过 $totalPages"
    } else if (value > OPEN_ENDED_MAX_PAGE) {
        return "页码过大"
    }

    return null
}
