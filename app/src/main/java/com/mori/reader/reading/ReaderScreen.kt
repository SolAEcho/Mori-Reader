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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import com.mori.reader.data.MoriTheme
import com.mori.reader.data.SyncEntryEntity
import com.mori.reader.library.Formats
import com.mori.reader.library.nextInFolder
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

private class Loaded(val opened: OpenedDocument, val nextId: Long?, val nextTitle: String?, val large: SyncEntryEntity?)

private enum class Sheet { Contents, Text, Theme }

@Composable
fun ReaderScreen(
    app: MoriApp,
    documentId: Long,
    hash: String?,
    find: FindText?,
    settings: AppSettings,
    theme: MoriTheme,
    onOpen: (Long, String) -> Unit,
    onReplace: (Long) -> Unit,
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
        val next = siblings.find { it.document.id == documentId }?.let { nextInFolder(siblings, it) }?.document
        val large = if (opened.file.isFile) null else app.sync.largeFile(opened.library.id, opened.document.path)
        value = Loaded(opened, next?.id, next?.title, large)
        if (large == null) app.scope.launch { app.reading.remember(opened) }
    }
    Box(Modifier.fillMaxSize().background(Mori.colors.bg)) {
        loaded?.let {
            key(it) {
                if (it.large != null) LargeFile(app, it.large) { attempt++ }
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
    onReplace: (Long) -> Unit,
    onReload: () -> Unit,
) {
    val context = LocalContext.current
    val opened = loaded.opened
    val id = opened.document.id
    var bars by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var toc by remember { mutableStateOf(emptyList<TocItem>()) }
    var percent by remember { mutableFloatStateOf(opened.state.percent) }
    var viewing by remember { mutableStateOf(false) }
    var activity by remember { mutableIntStateOf(0) }
    val currentSettings by rememberUpdatedState(settings)

    val web = remember {
        val events = object : ReaderEvents {
            override fun onOpened(items: List<TocItem>, at: Float) { toc = items; percent = at }
            override fun onPosition(position: String, percent: Float) {
                report(percent)
                app.scope.launch { app.reading.savePosition(id, position, percent) }
            }
            private fun report(value: Float) {
                // 滚动时收起工具栏，把屏幕留给正文。
                if (kotlin.math.abs(value - percent) > 0.002f) bars = false
                percent = value
                activity++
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
            override fun onNext() { loaded.nextId?.let(onReplace) }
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
            open(OpenRequest(ReaderWebView.documentUrl(opened.library.id, opened.document.path), opened.state.position, hash, find, loaded.nextTitle))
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
        AnimatedVisibility(bars && !viewing, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            ReaderBar(percent.takeUnless { Formats.isPicture(opened.document.path) }, toc.isNotEmpty()) { sheet = it }
        }
    }
    if (changed && !viewing) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
            Button(onReload, Modifier.padding(top = 10.dp)) { Text("内容已更新，点此刷新") }
        }
    }
    sheet?.let { current ->
        ReaderSheet(current, toc, settings, app::updateSettings, onGoTo = { web.goTo(it) }) { sheet = null }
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

@Composable
private fun ReaderBar(percent: Float?, hasContents: Boolean, onSheet: (Sheet) -> Unit) {
    Column(Modifier.background(Mori.colors.surface)) {
        HorizontalDivider(color = Mori.colors.line)
        Row(
            Modifier.navigationBarsPadding().fillMaxWidth().height(58.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarButton(MoriIcons.Contents, "目录", Modifier.weight(1f), hasContents) { onSheet(Sheet.Contents) }
            BarButton(MoriIcons.Text, "字体", Modifier.weight(1f)) { onSheet(Sheet.Text) }
            BarButton(MoriIcons.Theme, "主题", Modifier.weight(1f)) { onSheet(Sheet.Theme) }
            if (percent != null) Box(Modifier.weight(1f), Alignment.Center) { Text("${(percent * 100).toInt()}%", color = Mori.colors.muted, fontSize = 14.sp) }
        }
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (enabled) Mori.colors.muted else Mori.colors.line
    Column(modifier.fillMaxSize().clickable(enabled, onClick = onClick), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(22.dp), tint = color)
        Text(label, color = color, fontSize = 11.sp, lineHeight = 16.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSheet(
    sheet: Sheet,
    toc: List<TocItem>,
    settings: AppSettings,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onGoTo: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismiss, containerColor = Mori.colors.surface) {
        when (sheet) {
            Sheet.Contents -> {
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
            Sheet.Text -> Box(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 28.dp)) { TextSettings(settings, onChange) }
            Sheet.Theme -> Box(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 28.dp)) { ThemeSettings(settings, onChange) }
        }
    }
}
