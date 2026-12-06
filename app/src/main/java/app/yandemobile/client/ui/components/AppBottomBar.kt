package app.yandemobile.client.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.yandemobile.client.ui.theme.Sizes
import app.yandemobile.client.ui.theme.Spacing

/** The four top-level destinations. */
enum class TopDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    DISCOVER("发现", Icons.Filled.Home, Icons.Filled.Home),
    FAVORITES("收藏", Icons.Filled.Favorite, Icons.Filled.FavoriteBorder),
    DOWNLOADS("下载", Icons.Filled.Star, Icons.AutoMirrored.Filled.List),
    SETTINGS("设置", Icons.Filled.Settings, Icons.Filled.Settings),
}

/**
 * Bottom navigation.
 *
 * Hand-built from a [Row] rather than `NavigationBar`, for one reason: that component's
 * height is a hard-coded 80dp, and setting `Modifier.height` on it clips the content instead
 * of compressing the layout. Four short Chinese labels fit comfortably in
 * [Sizes.navigationBarHeight], and the 16dp saved goes straight to the grid.
 *
 * The look is unchanged from Material: icon over label, a pill behind the selected icon, the
 * brand accent on the selected item. The label stays visible in both states because four
 * short labels fit and hiding them would make the bar a guessing game.
 */
@Composable
fun AppBottomBar(
    current: TopDestination,
    onSelect: (TopDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            // The bar paints its own background, so it has to extend behind the system
            // gesture area itself - the Scaffold no longer pads for it.
            .windowInsetsPadding(WindowInsets.navigationBars)
            .height(Sizes.navigationBarHeight)
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TopDestination.entries.forEach { destination ->
            BottomBarItem(
                destination = destination,
                selected = destination == current,
                onClick = { onSelect(destination) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * One destination.
 *
 * The whole cell is the touch target - the row's height times a quarter of the width, which
 * is well past the 48dp minimum even at the compressed height. `selectable` rather than
 * `clickable` so screen readers announce it as a tab and the selected state is exposed.
 */
@Composable
private fun BottomBarItem(
    destination: TopDestination,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .height(Sizes.navigationBarHeight)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Pill behind the icon, matching Material's selected indicator.
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(
                    if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        androidx.compose.ui.graphics.Color.Transparent
                    }
                )
                .padding(horizontal = Spacing.md, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (selected) {
                    destination.selectedIcon
                } else {
                    destination.unselectedIcon
                },
                contentDescription = destination.label,
                tint = if (selected) accent else muted,
                modifier = Modifier.size(Sizes.iconSmall),
            )
        }

        Text(
            text = destination.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) accent else muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp),
        )
    }
}
