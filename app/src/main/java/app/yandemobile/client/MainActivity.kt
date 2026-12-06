package app.yandemobile.client

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.yandemobile.client.ui.navigation.YandeNavHost
import app.yandemobile.client.ui.theme.ThemeViewModel
import app.yandemobile.client.ui.theme.YandeTheme

/**
 * Single activity, single Compose tree. All screens live in [YandeNavHost], and the shell
 * state (theme, grid layout) is read here so a preference change recomposes the app once.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeViewModel: ThemeViewModel = viewModel(factory = ThemeViewModel.factory())
            val settings by themeViewModel.uiState.collectAsStateWithLifecycle()

            YandeTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
            ) {
                YandeNavHost(
                    settings = settings,
                    // The same instance that produced `settings`. Handing it down keeps
                    // every screen reading and writing one source of truth; a screen that
                    // called viewModel() again would get a second instance scoped to its
                    // own back stack entry.
                    themeViewModel = themeViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
