package com.mori.reader.home

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mori.reader.data.AppSettings
import com.mori.reader.data.DocumentEntity
import com.mori.reader.data.DocumentWithState
import com.mori.reader.data.LibraryEntity
import com.mori.reader.data.MoriTheme
import com.mori.reader.library.Formats
import com.mori.reader.library.TreeRow
import com.mori.reader.library.buildTree
import com.mori.reader.reading.FindText
import com.mori.reader.search.SearchTab
import com.mori.reader.search.SearchViewModel
import com.mori.reader.settings.SettingsTab
import com.mori.reader.ui.MoriIcons
import com.mori.reader.ui.theme.Mori
import com.mori.reader.ui.theme.MoriReaderTheme

enum class HomeTab(val label: String, val icon: ImageVector) {
    Reading("在读", MoriIcons.Reading),
    Library("书库", MoriIcons.Folder),
    Search("搜索", MoriIcons.Search),
    Settings("设置", MoriIcons.Settings),
}

class HomeActions(
    val refresh: () -> Unit = {},
    val toggle: (String) -> Unit = {},
    val openLibrary: (Long) -> Unit = {},
    val removeLibrary: (LibraryEntity) -> Unit = {},
    val addLibrary: () -> Unit = {},
    val addWebDav: () -> Unit = {},
    val editAccount: (Long) -> Unit = {},
    val confirmDeletes: (Boolean) -> Unit = {},
    val open: (Long) -> Unit = {},
    val openAt: (Long, FindText?) -> Unit = { _, _ -> },
    val licenses: () -> Unit = {},
)

@Composable
fun HomeScreen(
    model: HomeViewModel,
    search: SearchViewModel,
    settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    onAddLibrary: () -> Unit,
    onWebDav: (Long?) -> Unit,
    onOpen: (Long, FindText?) -> Unit,
    onLicenses: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(HomeTab.Reading) }
    val actions = HomeActions(
        model::refresh, model::toggle, model::openLibrary, model::removeLibrary,
        onAddLibrary, { onWebDav(null) }, onWebDav, model::confirmDeletes, { onOpen(it, null) }, onOpen, onLicenses,
    )
    state?.let { HomeContent(it, search, tab, { t -> tab = t }, settings, onSettings, actions) }
}

@Composable
fun HomeContent(
    state: HomeState,
    /** 只有预览里为空。 */
    search: SearchViewModel?,
    tab: HomeTab,
    onTab: (HomeTab) -> Unit,
    settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    actions: HomeActions,
) {
    Column(Modifier.fillMaxSize().background(Mori.colors.bg)) {
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                // 键盘会盖住底栏，给键盘让位时要减去底栏的高度。
                .consumeWindowInsets(WindowInsets.navigationBars.add(WindowInsets(bottom = BAR_HEIGHT + 1.dp))),
        ) {
            when (tab) {
                HomeTab.Reading -> ReadingTab(state, actions) { onTab(HomeTab.Library) }
                HomeTab.Library -> LibraryTab(state, settings, actions)
                HomeTab.Search -> search?.let { SearchTab(it, state.current?.name, actions.openAt) }
                HomeTab.Settings -> SettingsTab(settings, onSettings, actions.licenses)
            }
        }
        BottomBar(tab, onTab)
    }
    val doubtful = state.remote?.status?.unconfirmedDeletes.orEmpty()
    if (doubtful.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { actions.confirmDeletes(false) },
            title = { Text("服务器上少了 ${doubtful.size} 个文件") },
            text = { Text("数量较多，可能是你整理过，也可能是服务器的硬盘没有挂载好。要把手机上的这些副本也删掉吗？\n\n" + doubtful.take(5).joinToString("\n") + if (doubtful.size > 5) "\n…" else "") },
            confirmButton = { TextButton({ actions.confirmDeletes(true) }) { Text("删除副本") } },
            dismissButton = { TextButton({ actions.confirmDeletes(false) }) { Text("先保留") } },
        )
    }
}

private val BAR_HEIGHT = 60.dp

@Composable
private fun BottomBar(tab: HomeTab, onTab: (HomeTab) -> Unit) {
    Column(Modifier.background(Mori.colors.surface)) {
        HorizontalDivider(color = Mori.colors.line)
        Row(Modifier.navigationBarsPadding().height(BAR_HEIGHT).fillMaxWidth()) {
            for (item in HomeTab.entries) {
                val color = if (item == tab) Mori.colors.accent else Mori.colors.muted
                Column(
                    Modifier.weight(1f).fillMaxSize().selectable(item == tab, role = Role.Tab) { onTab(item) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(item.icon, null, Modifier.size(23.dp), tint = color)
                    Text(item.label, color = color, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        }
    }
}

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier, color = Mori.colors.text, fontSize = 26.sp, lineHeight = 36.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = Mori.colors.muted, fontSize = 13.sp, lineHeight = 20.sp)
}

private val pagePadding = PaddingValues(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 32.dp)

private fun progressLabel(item: DocumentWithState): String = when {
    Formats.isPicture(item.document.path) -> ""
    item.finished == true -> "读完"
    item.percent != null && item.percent >= 0.01f -> "${(item.percent * 100).toInt()}%"
    else -> ""
}

@Composable
private fun ReadingTab(state: HomeState, actions: HomeActions, onBrowse: () -> Unit) {
    if (state.current == null && state.recent.isEmpty()) return NoLibrary(actions)
    val loose = remember(state.loose) { state.loose.mapTo(HashSet()) { it.document.id } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding) {
        item {
            ScreenTitle("在读")
            state.current?.let { Hint(it.name) }
        }
        val latest = state.recent.firstOrNull()
        if (latest == null) {
            item {
                Hint("还没有打开过文稿。", Modifier.padding(top = 28.dp, bottom = 12.dp))
                Button(onBrowse) { Text("去书库看看") }
            }
        } else {
            item { ContinueCard(latest, latest.document.id in loose) { actions.open(latest.document.id) } }
            val rest = state.recent.drop(1)
            if (rest.isNotEmpty()) item { Hint("最近打开", Modifier.padding(bottom = 4.dp)) }
            items(rest, key = { it.document.id }) { DocumentRow(it, 0, false) { actions.open(it.document.id) } }
        }
    }
}

@Composable
private fun ContinueCard(item: DocumentWithState, loose: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.padding(top = 22.dp, bottom = 26.dp).fillMaxWidth().clip(shape)
            .background(Mori.colors.surface).border(1.dp, Mori.colors.line, shape)
            .clickable(onClick = onClick).padding(18.dp),
    ) {
        Hint("继续阅读")
        Text(
            item.document.title, Modifier.padding(vertical = 4.dp), color = Mori.colors.text,
            fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Row {
            Hint(if (loose) "从其他应用打开" else item.document.folder.replace("/", " / "), Modifier.weight(1f))
            Hint(progressLabel(item))
        }
        if (!Formats.isPicture(item.document.path)) Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Mori.colors.line)) {
            Box(Modifier.fillMaxWidth(if (item.finished == true) 1f else item.percent ?: 0f).height(3.dp).background(Mori.colors.accent))
        }
    }
}

@Composable
private fun NoLibrary(actions: HomeActions) {
    Column(Modifier.fillMaxSize().padding(36.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(MoriIcons.Reading, null, Modifier.size(44.dp), tint = Mori.colors.accent)
        Spacer(Modifier.height(18.dp))
        Text("选一个文件夹，开始阅读", color = Mori.colors.text, fontSize = 18.sp)
        Hint("里面的 Markdown 和 Mermaid 文件会按原来的结构列出来。", Modifier.padding(top = 6.dp, bottom = 22.dp))
        Button(actions.addLibrary) { Text("选择手机上的文件夹") }
        TextButton(actions.addWebDav) { Text("从 WebDAV 服务器添加") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryTab(state: HomeState, settings: AppSettings, actions: HomeActions) {
    val current = state.current ?: return NoLibrary(actions)
    var choosing by remember { mutableStateOf(false) }
    val documents = remember(state.documents, settings.showTexts, settings.showImages) { state.documents.filter { settings.shows(it.document.path) } }
    val rows = remember(documents, state.expanded) { buildTree(documents, state.expanded) }
    val latest = documents.filter { it.openedAt != null }.maxByOrNull { it.openedAt!! }?.document?.id
    PullToRefreshBox(state.refreshing, actions.refresh, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding) {
            item(key = "title") {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "切换书库") { choosing = true },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScreenTitle(current.name, Modifier.weight(1f, fill = false))
                    Icon(MoriIcons.Down, null, Modifier.padding(start = 6.dp).size(20.dp), tint = Mori.colors.muted)
                }
                Hint(statusLine(state, documents.size), Modifier.padding(bottom = 14.dp))
            }
            if (rows.isEmpty() && !state.refreshing && state.error == null) {
                item { Hint("这个文件夹里没有 Markdown 或 Mermaid 文件。") }
            }
            items(rows, key = { row -> when (row) { is TreeRow.Folder -> "f:" + row.path; is TreeRow.Document -> row.item.document.id } }) { row ->
                when (row) {
                    is TreeRow.Folder -> FolderRow(row) { actions.toggle(row.path) }
                    is TreeRow.Document -> DocumentRow(row.item, row.depth, row.item.document.id == latest) { actions.open(row.item.document.id) }
                }
            }
        }
    }
    if (choosing) LibrarySheet(state, actions) { choosing = false }
}

private fun statusLine(state: HomeState, documents: Int): String {
    val count = "$documents 篇文稿"
    val remote = state.remote ?: return state.error ?: count
    val status = remote.status
    return when {
        status.running && status.total == null -> "$count · 正在检查服务器…"
        status.running -> "正在下载 ${status.done} / ${status.total}"
        status.message != null -> "$count · ${status.message}"
        remote.lastSyncAt == null -> count
        System.currentTimeMillis() - remote.lastSyncAt < 60_000 -> "$count · 刚刚同步"
        else -> "$count · 同步于 " + DateUtils.getRelativeTimeSpanString(remote.lastSyncAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }
}

@Composable
private fun TreeLine(depth: Int, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(start = (depth.coerceAtMost(6) * 18).dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { content() }
        HorizontalDivider(color = Mori.colors.line)
    }
}

@Composable
private fun FolderRow(row: TreeRow.Folder, onClick: () -> Unit) = TreeLine(row.depth, onClick) {
    Icon(MoriIcons.Folder, "文件夹", Modifier.size(20.dp), tint = if (row.expanded) Mori.colors.accent else Mori.colors.muted)
    Text(row.name, Modifier.weight(1f), color = Mori.colors.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Hint(row.count.toString())
    Icon(if (row.expanded) MoriIcons.Down else MoriIcons.Right, if (row.expanded) "已展开" else "已收起", Modifier.size(16.dp), tint = Mori.colors.muted)
}

@Composable
fun DocumentIcon(name: String, tint: Color) {
    val (icon, label) = when {
        Formats.isDiagram(name) -> MoriIcons.Diagram to "图表"
        Formats.isImage(name) -> MoriIcons.Image to "图片"
        Formats.isSheet(name) -> MoriIcons.Sheet to "表格"
        else -> MoriIcons.Document to "文稿"
    }
    Icon(icon, label, Modifier.size(20.dp), tint = tint)
}

@Composable
private fun DocumentRow(item: DocumentWithState, depth: Int, highlight: Boolean, onClick: () -> Unit) = TreeLine(depth, onClick) {
    DocumentIcon(item.document.fileName, if (highlight) Mori.colors.accent else Mori.colors.muted)
    Text(
        item.document.title, Modifier.weight(1f), color = if (highlight) Mori.colors.accent else Mori.colors.text,
        fontSize = 15.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    Hint(progressLabel(item))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibrarySheet(state: HomeState, actions: HomeActions, onDismiss: () -> Unit) {
    var removing by remember { mutableStateOf<LibraryEntity?>(null) }
    ModalBottomSheet(onDismiss, containerColor = Mori.colors.surface) {
        LazyColumn(contentPadding = PaddingValues(start = 22.dp, end = 22.dp, bottom = 24.dp)) {
            items(state.libraries, key = { it.id }) { library ->
                Row(
                    Modifier.fillMaxWidth().clickable { actions.openLibrary(library.id); onDismiss() }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(library.name, color = if (library.id == state.current?.id) Mori.colors.accent else Mori.colors.text, fontSize = 16.sp)
                        Hint(state.remotes[library.id]?.url ?: library.rootPath)
                    }
                    if (library.id in state.remotes) TextButton({ onDismiss(); actions.editAccount(library.id) }) { Text("账号", color = Mori.colors.muted) }
                    TextButton({ removing = library }) { Text("移除", color = Mori.colors.muted) }
                }
            }
            item {
                TextButton({ onDismiss(); actions.addLibrary() }) {
                    Icon(MoriIcons.Plus, null, Modifier.size(18.dp))
                    Text("选择手机上的文件夹", Modifier.padding(start = 6.dp))
                }
                TextButton({ onDismiss(); actions.addWebDav() }) {
                    Icon(MoriIcons.Plus, null, Modifier.size(18.dp))
                    Text("从 WebDAV 服务器添加", Modifier.padding(start = 6.dp))
                }
            }
        }
    }
    removing?.let { library ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("移除“${library.name}”？") },
            text = {
                Text(
                    if (library.type == LibraryEntity.TYPE_WEBDAV) "手机上下载的副本和阅读进度会一起删除，服务器上的文件不受影响。"
                    else "文件夹里的文件不会改动，但这个书库的阅读进度会一起删除。",
                )
            },
            confirmButton = { TextButton({ actions.removeLibrary(library); onDismiss() }) { Text("移除") } },
            dismissButton = { TextButton({ removing = null }) { Text("取消") } },
        )
    }
}

private fun previewState(): HomeState {
    val paths = listOf("设计/安静的界面设计.md", "设计/信息架构.mmd", ".claude/notes.md", "数学/傅里叶变换.md", "README.md")
    val docs = paths.mapIndexed { i, path ->
        DocumentWithState(DocumentEntity(i.toLong(), 1, path, 1, 1), if (i == 0) 0.62f else null, i == 3, if (i in listOf(0, 1, 3)) 100L - i else null)
    }
    val library = LibraryEntity(1, "森の笔记", rootPath = "/storage/emulated/0/Notes", lastOpenedAt = 1)
    return HomeState(listOf(library), library, docs, expanded = setOf("设计"))
}

@Composable
private fun PreviewHome(theme: MoriTheme, tab: HomeTab) =
    MoriReaderTheme(theme) { HomeContent(previewState(), null, tab, {}, AppSettings(), {}, HomeActions()) }

@Preview(name = "在读 白")
@Composable
private fun ReadingWhite() = PreviewHome(MoriTheme.White, HomeTab.Reading)

@Preview(name = "书库 纸张")
@Composable
private fun LibraryPaper() = PreviewHome(MoriTheme.Paper, HomeTab.Library)

@Preview(name = "设置 黑")
@Composable
private fun SettingsDark() = PreviewHome(MoriTheme.Dark, HomeTab.Settings)

@Preview(name = "书库 横屏", widthDp = 860, heightDp = 400)
@Composable
private fun LibraryLandscape() = PreviewHome(MoriTheme.White, HomeTab.Library)
