package com.ramanacr.parallaxdepth

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/** The app: Library · New · Studio · Settings. */
class MainActivity : ComponentActivity() {

    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark, so the system bars need light icons in light mode too.
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        state = AppState(this)
        setContent { AppTheme { AppRoot(state) } }
    }

    override fun onResume() {
        super.onResume()
        // Auto wallpaper or the wallpaper itself may have switched scenes meanwhile.
        state.reload()
    }

    override fun onPause() {
        state.settings.saveSceneSettings()
        super.onPause()
    }
}

private enum class Screen(val label: String, val icon: ImageVector) {
    LIBRARY("Library", Icons.Filled.Home),
    NEW("New", Icons.Filled.Add),
    STUDIO("Studio", Icons.Filled.Edit),
    SETTINGS("Settings", Icons.Filled.Settings),
}

@Composable
private fun AppRoot(state: AppState) {
    var screen by rememberSaveable { mutableIntStateOf(Screen.STUDIO.ordinal) }
    Scaffold(
        containerColor = Color.Black,
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                for (s in Screen.values()) {
                    NavigationBarItem(
                        selected = screen == s.ordinal,
                        onClick = { screen = s.ordinal },
                        icon = { Icon(s.icon, contentDescription = null) },
                        label = { Text(s.label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = Accent, selectedIconColor = Color(0xFF1A1200)),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (Screen.values()[screen]) {
                Screen.LIBRARY -> LibraryScreen(
                    state,
                    onOpenStudio = { screen = Screen.STUDIO.ordinal },
                    onAddPhoto = { screen = Screen.NEW.ordinal },
                )
                Screen.NEW -> PhotoScreen(state, onSceneReady = { screen = Screen.STUDIO.ordinal })
                Screen.STUDIO -> StudioScreen(state)
                Screen.SETTINGS -> SettingsScreen(state)
            }
        }
    }
}
