package com.mori.reader.reading

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mori.reader.BuildConfig
import com.mori.reader.MainActivity
import com.mori.reader.MoriApp
import com.mori.reader.data.AppSettings
import com.mori.reader.data.DocumentEntity
import com.mori.reader.data.MoriTheme
import com.mori.reader.data.SyncEntryEntity
import com.mori.reader.library.Formats
import com.mori.reader.library.neighbours
import com.mori.reader.settings.Change
import com.mori.reader.settings.OrientationSettings
import com.mori.reader.settings.TextSettings
import com.mori.reader.settings.ThemeSettings
import com.mori.reader.sync.SyncException
import com.mori.reader.ui.MoriIcons
import com.mori.reader.ui.theme.Mori
import com.mori.reader.ui.theme.colors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val KEEP_AWAKE_MS = 10L * 60 * 1000

/** 与网页里的 BAR 相同：正文在标题栏下方留出同样的空白。 */
private val TITLE_HEIGHT = 52.dp

private class Loaded(val opened: OpenedDocument, val previous: DocumentEntity?, val next: DocumentEntity?, val large: SyncEntryEntity?)

private enum class Sheet { Contents, Settings }

private enum class SettingsPage(val label: String) { Theme("主题"), Text("字体"), Orientation("屏幕方向") }

@Composable
fun ReaderScreen(
    app: MoriApp,
    /** 页面已经滑到位。在此之前只显示上下栏，正文随后才载入。 */
    settled: Boolean,
    documentId: Long,
    hash: String?,
    find: FindText?,
    settings: AppSettings,
    theme: MoriTheme,
    onOpen: (Long, String) -> Unit,
    /** 换成同一文件夹里的另一篇，第二个参数表示往前翻。 */
    onReplace: (Long, Boolean) -> Unit,
    onClose: () -> Unit,
) {
    // 网页进程崩溃后加一，重新读取位置并重建 WebView。
    var attempt by remember { mutableIntStateOf(0) }
    val loaded by produceState<Loaded?>(null, documentId, attempt) {
        value = null
        val opened = app.reading.open(documentId)
        if (opened == null) {
            onClose()
            return@produceState
        }
        val siblings = app.libraries.documents(opened.library.id).first().filter { it.document.id == documentId || settings.shows(it.document.path) }
        val (previous, next) = neighbours(siblings, documentId)
        val large = if (opened.file.isFile) null else app.sync.largeFile(opened.library.id, opened.document.path)
        value = Loaded(opened, previous?.document, next?.document, large)
        if (large == null) app.scope.launch { app.reading.remember(opened) }
    }
    Box(Modifier.fillMaxSize().background(Mori.colors.bg)) {
        loaded?.let {
            key(it) {
                if (it.large != null) LargeFile(app, it.large) { attempt++ }
                if (it.large != null || !settled) ReaderChrome(it, true, emptyList(), settings, app::updateSettings, onReplace)
                // 重新载入时回到刚才读的地方，不再跳到最初的标题或搜索结果。
                else Reader(app, it, hash.takeIf { attempt == 0 }, find.takeIf { attempt == 0 }, settings, theme, onOpen, onReplace) { attempt++ }
            }
        }
    }
}

@Composable
private fun Reader(
    app: MoriApp,
    loaded: Loaded,
    hash: String?,
    find: FindText?,
    settings: AppSettings,
    theme: MoriTheme,
    onOpen: (Long, String) -> Unit,
    onReplace: (Long, Boolean) -> Unit,
    onReload: () -> Unit,
) {
    val context = LocalContext.current
    val opened = loaded.opened
    val id = opened.document.id
    var bars by remember { mutableStateOf(true) }
    var toc by remember { mutableStateOf(emptyList<TocItem>()) }
    var percent by remember { mutableFloatStateOf(opened.state.percent) }
    var viewing by remember { mutableStateOf(false) }
    var zoomable by remember { mutableStateOf(Formats.isPicture(opened.document.path)) }
    var activity by remember { mutableIntStateOf(0) }
    val currentSettings by rememberUpdatedState(settings)

    val web = remember {
        val events = object : ReaderEvents {
            override fun onOpened(items: List<TocItem>, at: Float, view: Boolean) { toc = items; percent = at; zoomable = view }
            override fun onPosition(position: String, at: Float) {
                percent = at
                activity++
                app.scope.launch { app.reading.savePosition(id, position, at) }
            }
            override fun onFinished() { app.scope.launch { app.reading.markFinished(id) } }
            override fun onDocumentLink(path: String, hash: String) {
                val prefix = "/lib/${opened.library.id}/"
                app.scope.launch {
                    val wanted = if (path.startsWith(prefix)) path.removePrefix(prefix) else path
                    val target = app.reading.find(opened.library.id, wanted)
                        // 链接可能省略了扩展名，或者只写了文件名。
                        ?: app.libraries.links(opened.library.id)
                            .run { find(opened.document.path, wanted) ?: find(opened.document.path, wanted.substringAfterLast('/')) }
                            ?.let { app.reading.find(opened.library.id, it) }
                    if (target != null) onOpen(target.id, hash)
                    else Toast.makeText(context, "书库里没有这篇文稿", Toast.LENGTH_SHORT).show()
                }
            }
            override fun onExternalLink(url: String) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    .onFailure { Toast.makeText(context, "没有能打开这个链接的应用", Toast.LENGTH_SHORT).show() }
            }
            override fun onNext() { loaded.next?.let { onReplace(it.id, false) } }
            // 滚动时收起上下栏，把屏幕留给正文。
            override fun onScrolled() { bars = false }
            override fun onTap() { bars = !bars; activity++ }
            override fun onCopy(text: String) {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Mori Reader", text))
                // 安卓 13 起系统自己会提示。
                if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
            }
            override fun onViewer(open: Boolean) { viewing = open; activity++ }
            override fun onCrashed() = onReload()
        }
        val server = ContentServer(context, app.reading, app.libraries, app.remoteImages, BuildConfig.DEBUG && settings.devServer) { currentSettings.remoteImages }
        ReaderWebView(context, server, events).apply {
            setBackgroundColor(theme.colors().bg.toArgb())
            open(OpenRequest(ReaderWebView.documentUrl(opened.library.id, opened.document.path), opened.state.position, hash, find, loaded.next?.title))
        }
    }
    DisposableEffect(web) { onDispose { web.close() } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { web.flush() }

    LaunchedEffect(settings, theme) {
        web.setBackgroundColor(theme.colors().bg.toArgb())
        web.apply(WebSettings(theme.key, settings.font.key, settings.fontSize, settings.lineHeight, settings.margin, settings.remoteImages))
    }

    val window = (context as Activity).window
    LaunchedEffect(activity) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        delay(KEEP_AWAKE_MS)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    DisposableEffect(Unit) { onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }

    val changed by remember { app.reading.changed(opened) }.collectAsStateWithLifecycle(false)
    BackHandler(viewing) { web.closeViewer() }

    val turning = settings.volumeKeys && !viewing && !Formats.isPicture(opened.document.path)
    DisposableEffect(turning) {
        val activity = context as MainActivity
        val turn: ((Int) -> Unit)? = if (turning) web::turn else null
        if (turn != null) activity.turnPage = turn
        // 翻到下一篇时，新页面先出现，旧页面后退出。
        onDispose { if (activity.turnPage === turn) activity.turnPage = null }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            { web },
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        )
    }
    ReaderChrome(loaded, bars && !viewing, toc, settings, app::updateSettings, onReplace, onGoTo = { web.goTo(it) }) {
        if (zoomable) {
            IconButton(web::rotate) { Icon(MoriIcons.Rotate, "旋转 90 度", tint = Mori.colors.muted) }
            IconButton(web::fit) { Icon(MoriIcons.Fit, "适应屏幕", tint = Mori.colors.muted) }
        } else if (!Formats.isPicture(opened.document.path)) {
            Text("${(percent * 100).toInt()}%", Modifier.padding(end = 14.dp), color = Mori.colors.muted, fontSize = 14.sp)
        }
    }
    if (changed && !viewing) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
            Button(onReload, Modifier.padding(top = if (bars) TITLE_HEIGHT + 10.dp else 10.dp)) { Text("内容已更新，点此刷新") }
        }
    }
}

/** 太大而没有随同步下载的文件，由用户决定是否下载。 */
@Composable
private fun LargeFile(app: MoriApp, entry: SyncEntryEntity, onReady: () -> Unit) {
    val scope = rememberCoroutineScope()
    var received by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun size(bytes: Long) = "${bytes / (1024 * 1024)} MB"
    // 文本超过上限，下载了也打不开。
    val openable = Formats.isImage(entry.path)
    Column(Modifier.fillMaxSize().padding(36.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Text(entry.path.substringAfterLast('/'), color = Mori.colors.text, fontSize = 18.sp)
        Text(error ?: "这个文件有 ${size(entry.size)}，" + if (openable) "没有随书库一起下载。" else "太大了，无法打开。", color = Mori.colors.muted, fontSize = 14.sp)
        if (openable) Button(
            {
                received = 0
                error = null
                scope.launch {
                    try {
                        app.sync.fetch(entry) { received = it }
                        onReady()
                    } catch (e: SyncException) {
                        error = e.message
                        received = null
                    }
                }
            },
            enabled = received == null,
        ) { Text(received?.let { "正在下载 ${size(it)}" } ?: "下载") }
    }
}

/** 所有文件共用的上下栏：标题在上，上一篇、目录、设置、下一篇在下，一起显示或隐藏。 */
@Composable
private fun ReaderChrome(
    loaded: Loaded,
    visible: Boolean,
    toc: List<TocItem>,
    settings: AppSettings,
    onChange: Change,
    onReplace: (Long, Boolean) -> Unit,
    onGoTo: (String) -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var page by rememberSaveable { mutableStateOf(SettingsPage.Theme) }
    val document = loaded.opened.document
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible, Modifier.align(Alignment.TopCenter), enter = slideInVertically { -it }, exit = slideOutVertically { -it }) {
            Bar(WindowInsetsSides.Top) {
                Row(Modifier.fillMaxWidth().height(TITLE_HEIGHT).padding(start = 22.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(document.title, Modifier.weight(1f).padding(end = 10.dp), color = Mori.colors.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    trailing()
                }
                HorizontalDivider(color = Mori.colors.line)
            }
        }
        AnimatedVisibility(visible, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            Bar(WindowInsetsSides.Bottom) {
                HorizontalDivider(color = Mori.colors.line)
                Row(Modifier.fillMaxWidth().height(58.dp)) {
                    BarButton(MoriIcons.Previous, "上一篇", "已是第一篇".takeIf { loaded.previous == null }) { onReplace(loaded.previous!!.id, true) }
                    BarButton(MoriIcons.Contents, "目录", "这篇没有目录".takeIf { toc.isEmpty() }) { sheet = Sheet.Contents }
                    BarButton(MoriIcons.Settings, "设置", null) { sheet = Sheet.Settings }
                    BarButton(MoriIcons.Next, "下一篇", "已是最后一篇".takeIf { loaded.next == null }) { onReplace(loaded.next!!.id, false) }
                }
            }
        }
    }
    when (sheet) {
        Sheet.Contents -> ContentsSheet(toc, onGoTo) { sheet = null }
        Sheet.Settings -> {
            // 字体、字号对图片和图表不起作用。
            val pages = SettingsPage.entries.filter { it != SettingsPage.Text || !Formats.isPicture(document.path) }
            SettingsSheet(pages, page.takeIf { it in pages } ?: pages[0], { page = it }, settings, onChange) { sheet = null }
        }
        null -> Unit
    }
}

/** 盖在正文上的横条，挡住落在上面的点击。 */
@Composable
private fun Bar(side: WindowInsetsSides, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().pointerInput(Unit) {}.background(Mori.colors.surface)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(side + WindowInsetsSides.Horizontal)),
    content = content,
)

/** [unavailable] 是不能用的原因，点灰色的图标时提示。 */
@Composable
private fun RowScope.BarButton(icon: ImageVector, label: String, unavailable: String?, onClick: () -> Unit) {
    val context = LocalContext.current
    Box(
        Modifier.weight(1f).fillMaxSize().clickable(role = Role.Button) {
            if (unavailable == null) onClick() else Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
        },
        Alignment.Center,
    ) {
        Icon(icon, unavailable ?: label, Modifier.size(24.dp), tint = if (unavailable == null) Mori.colors.muted else Mori.colors.line)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContentsSheet(toc: List<TocItem>, onGoTo: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, containerColor = Mori.colors.surface) {
        val top = toc.minOf { it.level }
        LazyColumn(contentPadding = PaddingValues(start = 22.dp, end = 22.dp, bottom = 24.dp)) {
            items(toc, key = { it.id }) { item ->
                Text(
                    item.text,
                    Modifier.fillMaxWidth().clickable { onGoTo(item.id); onDismiss() }
                        .padding(start = ((item.level - top) * 16).dp, top = 12.dp, bottom = 12.dp),
                    color = if (item.level == top) Mori.colors.text else Mori.colors.muted,
                    fontSize = 15.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(pages: List<SettingsPage>, page: SettingsPage, onPage: (SettingsPage) -> Unit, settings: AppSettings, onChange: Change, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Mori.colors.surface) {
        SecondaryTabRow(pages.indexOf(page), containerColor = Mori.colors.surface, contentColor = Mori.colors.accent, divider = { HorizontalDivider(color = Mori.colors.line) }) {
            for (item in pages) {
                Tab(item == page, { onPage(item) }, selectedContentColor = Mori.colors.accent, unselectedContentColor = Mori.colors.muted, text = { Text(item.label, fontSize = 15.sp) })
            }
        }
        // 各页高度一致，切换时面板不会忽高忽低。
        Box(Modifier.heightIn(min = 250.dp).verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 28.dp)) {
            when (page) {
                SettingsPage.Theme -> ThemeSettings(settings, onChange)
                SettingsPage.Text -> TextSettings(settings, onChange)
                SettingsPage.Orientation -> OrientationSettings(settings, onChange)
            }
        }
    }
}
