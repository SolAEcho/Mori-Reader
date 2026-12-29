package com.mori.reader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mori.reader.data.MoriTheme
import com.mori.reader.home.HomeScreen
import com.mori.reader.home.HomeViewModel
import com.mori.reader.library.FolderPickerScreen
import com.mori.reader.reading.ReaderScreen
import com.mori.reader.ui.theme.MoriReaderTheme
import com.mori.reader.ui.theme.colors
import android.graphics.Color as AndroidColor

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { App(application as MoriApp) }
    }

    @Composable
    private fun App(app: MoriApp) {
        val settings = app.settings.collectAsStateWithLifecycle().value ?: return
        val theme = settings.theme(isSystemInDarkTheme())
        LaunchedEffect(theme) {
            window.decorView.setBackgroundColor(theme.colors().bg.toArgb())
            val transparent = AndroidColor.TRANSPARENT
            val style = if (theme == MoriTheme.Dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
            enableEdgeToEdge(style, style)
            window.isNavigationBarContrastEnforced = false
        }
        MoriReaderTheme(theme) {
            val nav = rememberNavController()
            val home: HomeViewModel = viewModel { HomeViewModel(app.libraries) }
            NavHost(nav, startDestination = "home") {
                composable("home") {
                    HomeScreen(
                        model = home,
                        settings = settings,
                        onSettings = app::updateSettings,
                        onAddLibrary = { nav.navigate("picker") { launchSingleTop = true } },
                        onOpen = { nav.navigate("reader/$it") { launchSingleTop = true } },
                    )
                }
                composable("picker") {
                    FolderPickerScreen(
                        onPicked = { folder ->
                            home.addLibrary(folder)
                            nav.popBackStack()
                        },
                        onClose = { nav.popBackStack() },
                    )
                }
                composable(
                    "reader/{id}?hash={hash}",
                    arguments = listOf(
                        navArgument("id") { type = NavType.LongType },
                        navArgument("hash") { nullable = true },
                    ),
                ) { entry ->
                    val args = entry.arguments!!
                    ReaderScreen(
                        app = app,
                        documentId = args.getLong("id"),
                        hash = args.getString("hash"),
                        settings = settings,
                        theme = theme,
                        onOpen = { id, hash -> nav.navigate("reader/$id" + if (hash.isEmpty()) "" else "?hash=" + android.net.Uri.encode(hash)) },
                        onReplace = { id -> nav.navigate("reader/$id") { popUpTo("home") } },
                        onClose = { nav.popBackStack() },
                    )
                }
            }
        }
    }
}
