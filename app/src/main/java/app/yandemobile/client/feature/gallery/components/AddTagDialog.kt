package app.yandemobile.client.feature.gallery.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.yandemobile.client.core.model.TagQuery

/**
 * Single-field dialog for adding a tag to the current filter.
 *
 * Validation lives in the dialog on purpose: a tag is only worth submitting when it is
 * non-blank and not already active. Letting a duplicate through would no-op silently in
 * the ViewModel, which reads to the user as a broken button.
 *
 * The field autofocuses and the IME action submits, so the flow is type -> enter -> done.
 */
@Composable
fun AddTagDialog(
    currentQuery: TagQuery,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var input by rememberSaveable { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }

    val trimmed = input.trim()
    val hasSpace = trimmed.contains(' ')
    val isDuplicate = currentQuery.tags.any { it.equals(trimmed, ignoreCase = true) }
    val canSubmit = trimmed.isNotEmpty() && !hasSpace && !isDuplicate

    fun submit() {
        if (!canSubmit) return
        onConfirm(trimmed)
        onDismiss()
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = { Text("添加标签") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    label = { Text("标签名") },
                    placeholder = { Text("例如 hatsune_miku") },
                    isError = isDuplicate || hasSpace,
                    supportingText = {
                        when {
                            isDuplicate -> Text("该标签已在筛选条件中")
                            // A space is the server's tag separator, so one tag per entry.
                            hasSpace -> Text("一次只能添加一个标签")
                            else -> Text("输入后按回车或点击添加")
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    textStyle = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }, enabled = canSubmit) {
                Text("添加")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}
