package com.mori.reader.search

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mori.reader.data.AppSettings
import com.mori.reader.data.DocumentEntity
import com.mori.reader.home.DocumentIcon
import com.mori.reader.home.Hint
import com.mori.reader.home.ScreenTitle
import com.mori.reader.library.LibraryRepository
import com.mori.reader.reading.FindText
import com.mori.reader.ui.MoriIcons
import com.mori.reader.ui.theme.Mori
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModel(libraries: LibraryRepository, settings: Flow<AppSettings>) : ViewModel() {
    var query by mutableStateOf("")

    /** 没有输入搜索词时为空。 */
    val state = combine(
        snapshotFlow { termsOf(query) }.distinctUntilChanged(),
        libraries.libraries.map { it.firstOrNull() }.distinctUntilChanged { a, b -> a?.id == b?.id },
        settings,
    ) { terms, library, current -> Triple(terms, library, current) }
        .distinctUntilChanged()
        .transformLatest { (terms, library, current) ->
            if (terms.isEmpty() || library == null) return@transformLatest emit(null)
            // 等输入停下来再找。
            delay(250)
            val documents = libraries.documents(library.id).first().map { it.document }.filter { current.shows(it.path) }
            emitAll(search(File(library.rootPath), documents, terms))
        }
        .conflate()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, Long.MAX_VALUE), null)
}

@Composable
fun SearchTab(model: SearchViewModel, libraryName: String?, onOpen: (Long, FindText?) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    SearchContent(model.query, { model.query = it }, state, libraryName, onOpen)
}

@Composable
private fun SearchContent(query: String, onQuery: (String) -> Unit, state: SearchState?, libraryName: String?, onOpen: (Long, FindText?) -> Unit) {
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    // 开始翻看结果时收起键盘。
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.collect { if (it) focus.clearFocus() } }
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 10.dp)) {
            ScreenTitle("搜索")
            Hint(libraryName ?: "还没有添加书库")
            SearchField(query, onQuery, Modifier.padding(top = 14.dp)) { focus.clearFocus() }
        }
        LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(start = 22.dp, end = 22.dp, bottom = 32.dp)) {
            if (state == null) {
                item { Hint("先列出文件名，再列出正文。用空格隔开几个词，可以找同时含有它们的文稿。", Modifier.padding(top = 10.dp)) }
                return@LazyColumn
            }
            if (state.names.isNotEmpty()) {
                item(key = "names") { Section("文件名", "${state.names.size}") }
                items(state.names, key = { "n${it.id}" }) { NameRow(it) { onOpen(it.id, null) } }
            }
            if (state.texts.isNotEmpty()) {
                item(key = "texts") { Section("正文", "${state.texts.size} 篇") }
                items(state.texts, key = { "t${it.document.id}" }) { TextRow(it, onOpen) }
            }
            item(key = "end") {
                val text = when {
                    state.running -> "正在搜索正文…"
                    state.truncated -> "结果太多，只列出了前面一部分。可以多加一个词。"
                    state.names.isEmpty() && state.texts.isEmpty() -> "没有找到。"
                    else -> return@item
                }
                Hint(text, Modifier.padding(top = 16.dp))
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier, onDone: () -> Unit) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (query.isEmpty()) requester.requestFocus() }
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).border(1.dp, Mori.colors.line, RoundedCornerShape(14.dp)).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(MoriIcons.Search, null, Modifier.size(20.dp), tint = Mori.colors.muted)
        BasicTextField(
            query, onQuery,
            Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 12.dp).focusRequester(requester).semantics { contentDescription = "搜索词" },
            singleLine = true, textStyle = TextStyle(color = Mori.colors.text, fontSize = 16.sp), cursorBrush = SolidColor(Mori.colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onDone() }),
            decorationBox = { field ->
                Box {
                    if (query.isEmpty()) Text("文件名或正文", color = Mori.colors.muted, fontSize = 16.sp)
                    field()
                }
            },
        )
        if (query.isNotEmpty()) {
            IconButton({ onQuery(""); requester.requestFocus() }) { Icon(MoriIcons.Close, "清空", Modifier.size(18.dp), tint = Mori.colors.muted) }
        }
    }
}

@Composable
private fun Section(title: String, count: String) {
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp)) {
        Text(title, Modifier.weight(1f), color = Mori.colors.accent, fontSize = 13.sp, lineHeight = 20.sp)
        Hint(count)
    }
}

@Composable
private fun NameRow(document: DocumentEntity, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            DocumentIcon(document.fileName, Mori.colors.muted)
            Column(Modifier.padding(start = 12.dp)) { Heading(document) }
        }
        HorizontalDivider(color = Mori.colors.line)
    }
}

@Composable
private fun Heading(document: DocumentEntity) {
    Text(document.title, color = Mori.colors.text, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (document.folder.isNotEmpty()) {
        Text(document.folder.replace("/", " / "), color = Mori.colors.muted, fontSize = 12.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.StartEllipsis)
    }
}

@Composable
private fun TextRow(result: TextResult, onOpen: (Long, FindText?) -> Unit) {
    val document = result.document
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().clickable { onOpen(document.id, null) }.padding(top = 12.dp, bottom = 4.dp)) { Heading(document) }
        for (hit in result.hits) {
            Text(
                highlight(hit),
                Modifier.fillMaxWidth().clickable(onClickLabel = "打开并跳到这里") { onOpen(document.id, FindText(hit.term, hit.line)) }.padding(vertical = 7.dp),
                color = Mori.colors.muted, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        if (result.lines > result.hits.size) Hint("还有 ${result.lines - result.hits.size} 处", Modifier.padding(bottom = 4.dp))
        HorizontalDivider(Modifier.padding(top = 5.dp), color = Mori.colors.line)
    }
}

@Composable
private fun highlight(hit: TextHit) = buildAnnotatedString {
    // 命中的词尽量靠前，免得被截断。
    val from = (hit.at - 20).coerceAtLeast(0)
    if (from > 0) append("…")
    append(hit.line.substring(from, hit.at))
    withStyle(SpanStyle(color = Mori.colors.accent, fontWeight = FontWeight.SemiBold)) { append(hit.line.substring(hit.at, hit.at + hit.term.length)) }
    append(hit.line.substring(hit.at + hit.term.length))
}
