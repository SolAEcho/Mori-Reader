package com.mori.reader

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewStartUpConfig
import com.mori.reader.data.MoriTheme
import com.mori.reader.data.ReadingOrientation
import com.mori.reader.home.HomeScreen
import com.mori.reader.home.HomeViewModel
import com.mori.reader.library.FolderPickerScreen
import com.mori.reader.reading.FindText
import com.mori.reader.search.SearchViewModel
import com.mori.reader.settings.LicensesScreen
import com.mori.reader.reading.LooseException
import com.mori.reader.reading.ReaderScreen
import com.mori.reader.sync.WebDavScreen
import com.mori.reader.ui.theme.MoriReaderTheme
import com.mori.reader.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import java.io.IOException
import android.graphics.Color as AndroidColor

private val SLIDE = tween<IntOffset>(280)
private val FOLLOW = tween<IntOffset>(280, easing = LinearEasing)

/** 翻到上一篇：新页面从左边进来。 */
private val NavBackStackEntry.goesBack get() = arguments?.getBoolean("back") == true

class MainActivity : ComponentActivity() {
    /** 其他应用交来、还没打开的文件。 */
    private val incoming = MutableStateFlow<Uri?>(null)

    /** 阅读页在允许音量键翻页时设置，参数 1 为向下，-1 为向上。 */
    var turnPage: ((Int) -> Unit)? = null

    // 这是 Activity 的公开方法，lint 因为父类的标注误报。
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            KeyEvent.KEYCODE_VOLUME_UP -> -1
            else -> return super.dispatchKeyEvent(event)
        }
        val turn = turnPage ?: return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) turn(direction)
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receive(intent)
        setContent { App(application as MoriApp) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent) {
        // 从最近任务恢复时会重复收到旧的请求。
        if (intent.action != Intent.ACTION_VIEW || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        incoming.value = intent.data?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
    }

    @OptIn(WebViewCompat.ExperimentalAsyncStartUp::class)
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
            val home: HomeViewModel = viewModel { HomeViewModel(app.libraries, app.loose, app.sync, app.settings.filterNotNull()) }
            val search: SearchViewModel = viewModel { SearchViewModel(app.libraries, app.settings.filterNotNull()) }
            // 书库画出来以后再预热网页内核，第一次打开文稿时就不会卡在滑动的半途。
            LaunchedEffect(Unit) {
                repeat(2) { withFrameNanos {} }
                WebViewCompat.startUpWebView(app, WebViewStartUpConfig.Builder(Dispatchers.IO.asExecutor()).build(), WebViewCompat.WebViewStartUpCallback {})
            }
            LaunchedEffect(Unit) {
                incoming.filterNotNull().collect { uri ->
                    incoming.value = null
                    try {
                        nav.navigate("reader/${app.loose.import(uri)}?external=true")
                    } catch (e: LooseException) {
                        Toast.makeText(app, e.message, Toast.LENGTH_LONG).show()
                    } catch (e: IOException) {
                        Toast.makeText(app, "无法打开这个文件", Toast.LENGTH_LONG).show()
                    }
                }
            }
            val entry by nav.currentBackStackEntryAsState()
            LaunchedEffect(entry?.destination?.route, settings.orientation) {
                val reading = entry?.destination?.route?.startsWith("reader") == true
                requestedOrientation = when (settings.orientation.takeIf { reading }) {
                    ReadingOrientation.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    ReadingOrientation.Portrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
            NavHost(
                nav,
                startDestination = "home",
                enterTransition = { slideInHorizontally(SLIDE) { if (targetState.goesBack) -it else it } },
                exitTransition = { slideOutHorizontally(SLIDE) { if (targetState.goesBack) it / 4 else -it / 4 } },
                popEnterTransition = { slideInHorizontally(SLIDE) { -it / 4 } },
                popExitTransition = { slideOutHorizontally(SLIDE) { it } },
                // 侧滑返回时进度由手指决定，匀速才能跟手。
                predictivePopEnterTransition = { slideInHorizontally(FOLLOW) { -it / 4 } },
                predictivePopExitTransition = { slideOutHorizontally(FOLLOW) { it } },
            ) {
                composable("home") {
                    HomeScreen(
                        model = home,
                        search = search,
                        settings = settings,
                        onSettings = app::updateSettings,
                        onAddLibrary = { nav.navigate("picker") { launchSingleTop = true } },
                        onWebDav = { nav.navigate("webdav" + if (it == null) "" else "?library=$it") { launchSingleTop = true } },
                        onOpen = { id, find ->
                            val query = if (find == null) "" else "?find=${Uri.encode(find.text)}&line=${Uri.encode(find.line)}"
                            nav.navigate("reader/$id$query") { launchSingleTop = true }
                        },
                        onLicenses = { nav.navigate("licenses") { launchSingleTop = true } },
                    )
                }
                composable("licenses") { LicensesScreen { nav.popBackStack() } }
                composable("picker") {
                    FolderPickerScreen(
                        onPicked = { folder ->
                            home.addLibrary(folder)
                            nav.popBackStack()
                        },
                        onClose = { nav.popBackStack() },
                    )
                }
                composable("webdav?library={library}", arguments = listOf(navArgument("library") { nullable = true })) { entry ->
                    WebDavScreen(
                        sync = app.sync,
                        libraryId = entry.arguments!!.getString("library")?.toLong(),
                        onDone = { nav.popBackStack("home", inclusive = false) },
                        onClose = { nav.popBackStack() },
                    )
                }
                composable(
                    "reader/{id}?hash={hash}&find={find}&line={line}&external={external}&back={back}",
                    arguments = listOf(
                        navArgument("id") { type = NavType.LongType },
                        navArgument("hash") { nullable = true },
                        navArgument("find") { nullable = true },
                        navArgument("line") { nullable = true },
                        navArgument("external") { type = NavType.BoolType; defaultValue = false },
                        navArgument("back") { type = NavType.BoolType; defaultValue = false },
                    ),
                ) { entry ->
                    val args = entry.arguments!!
                    // 从其他应用打开的，返回时回到那个应用。
                    BackHandler(args.getBoolean("external")) {
                        nav.popBackStack()
                        moveTaskToBack(true)
                    }
                    // 创建网页会占住主线程，等页面滑到位再做。返回到这一页时不等，免得底下露出空白。
                    var settled by rememberSaveable { mutableStateOf(false) }
                    if (transition.currentState == EnterExitState.Visible) SideEffect { settled = true }
                    ReaderScreen(
                        app = app,
                        settled = settled,
                        documentId = args.getLong("id"),
                        hash = args.getString("hash"),
                        find = args.getString("find")?.let { FindText(it, args.getString("line").orEmpty()) },
                        settings = settings,
                        theme = theme,
                        onOpen = { id, hash -> nav.navigate("reader/$id" + if (hash.isEmpty()) "" else "?hash=" + Uri.encode(hash)) },
                        onReplace = { id, back -> nav.navigate("reader/$id?back=$back") { popUpTo("home") } },
                        onClose = { nav.popBackStack() },
                    )
                }
            }
        }
    }
}
