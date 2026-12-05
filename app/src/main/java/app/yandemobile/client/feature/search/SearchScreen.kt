package app.yandemobile.client.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.core.model.Tag
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

/**
 * Full-screen tag search.
 *
 * Flow: type a fragment -> pick from suggestions or press search to commit it as a chip ->
 * build up several chips -> press search again to open the gallery. Committing before
 * searching is what lets the user build a multi-tag expression without guessing the
 * separator.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchRoute(
    onBack: () -> Unit,
    onSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = viewModel(factory = SearchViewModel.factory()),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    fun submit() {
        viewModel.onSearchConfirmed()?.let(onSearch)
    }

    SearchScreen(
        uiState = uiState,
        onBack = onBack,
        onInputChange = viewModel::onInputChange,
        onAddTag = viewModel::addTag,
        onRemoveTag = viewModel::removeTag,
        onCommitToken = viewModel::commitActiveToken,
        onClearAll = viewModel::clearAll,
        onApplyRecent = viewModel::applyRecent,
        onRemoveRecent = viewModel::removeRecent,
        onSubmit = ::submit,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    uiState: SearchUiState,
    onBack: () -> Unit,
    onInputChange: (String) -> Unit,
    onAddTag: (String) -> Unit,
    onRemoveTag: (String) -> Unit,
    onCommitToken: () -> Unit,
    onClearAll: () -> Unit,
    onApplyRecent: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }

    // The field is the only thing on this screen worth focusing, so open the keyboard
    // immediately instead of making the user tap first.
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                title = {
                    TextField(
                        value = uiState.input,
                        onValueChange = onInputChange,
                        placeholder = { Text("输入标签") },
                        singleLine = true,
                        trailingIcon = {
                            Row {
                                if (uiState.isSuggesting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier
                                            .padding(Spacing.md)
                                            .size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                                if (uiState.input.isNotEmpty()) {
                                    IconButton(onClick = { onInputChange("") }) {
                                        Icon(
                                            imageVector = Icons.Filled.Clear,
                                            contentDescription = "清空输入",
                                        )
                                    }
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                // Multi-word input commits one token at a time; with a
                                // single token left, search straight away.
                                val parts = uiState.input.trim().split(' ')
                                    .filter { it.isNotBlank() }
                                if (parts.size > 1) {
                                    parts.forEach(onAddTag)
                                } else {
                                    onSubmit()
                                }
                            }
                        ),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                    )
                },
                actions = {
                    TextButton(
                        onClick = onSubmit,
                        enabled = uiState.canSearch,
                    ) { Text("搜索") }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding)) {
            if (uiState.tags.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    uiState.tags.forEach { tag ->
                        InputChip(
                            selected = true,
                            onClick = { onRemoveTag(tag) },
                            label = { Text(tag) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "移除 $tag",
                                    modifier = Modifier.size(InputChipDefaults.IconSize),
                                )
                            },
                        )
                    }
                    if (uiState.tags.size > 1) {
                        TextButton(onClick = onClearAll) { Text("清空") }
                    }
                }
            }

            when {
                uiState.suggestions.isNotEmpty() -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(items = uiState.suggestions, key = { it.id }) { tag ->
                        SuggestionRow(tag = tag, onClick = { onAddTag(tag.name) })
                    }
                }

                // The suggestion list only covers the case where the user is typing;
                // pressing search with an unfinished token also commits it.
                uiState.activeToken.length >= 2 -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Spacing.lg),
                ) {
                    TextButton(onClick = onCommitToken) {
                        Text("添加「${uiState.activeToken}」")
                    }
                }

                uiState.recentSearches.isNotEmpty() -> RecentSearchList(
                    recent = uiState.recentSearches,
                    onApply = onApplyRecent,
                    onRemove = onRemoveRecent,
                )

                else -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Spacing.xxl),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "输入标签开始搜索\n多个标签可以组合筛选",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(tag: Tag, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(Sizes.iconSmall),
        )
        Text(
            text = tag.name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        // Post count is the main signal for choosing between similarly-named tags.
        tag.count?.let { count ->
            Text(
                text = formatCount(count),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecentSearchList(
    recent: List<String>,
    onApply: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    Column {
        Text(
            text = "最近搜索",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.lg, top = Spacing.md, bottom = Spacing.xs),
        )
        LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
            items(items = recent, key = { it }) { expression ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onApply(expression) }
                        .padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = expression,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onRemove(expression) }) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "删除记录",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(Sizes.iconSmall),
                        )
                    }
                }
            }
        }
    }
}

/** 1234 -> 1.2k, so counts line up without a wide column. */
private fun formatCount(count: Long): String = when {
    count >= 1_000_000 -> "${count / 1_000_000}M"
    count >= 1_000 -> "${count / 1_000}k"
    else -> count.toString()
}
