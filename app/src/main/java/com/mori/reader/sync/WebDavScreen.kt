package com.mori.reader.sync

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mori.reader.home.Hint
import com.mori.reader.library.Formats
import com.mori.reader.library.NaturalOrder
import com.mori.reader.ui.MoriIcons
import com.mori.reader.ui.theme.Mori
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** 添加 WebDAV 书库，或修改已有书库的账号。先测试连接，再选择服务器上的文件夹。 */
@Composable
fun WebDavScreen(sync: SyncManager, libraryId: Long?, onDone: () -> Unit, onClose: () -> Unit) {
    var verified by remember { mutableStateOf<WebDavAccount?>(null) }
    // 密码只留在内存里，不写入系统保存的界面状态。
    val draft = remember { Draft() }
    val scope = rememberCoroutineScope()
    val save = { account: WebDavAccount ->
        scope.launch {
            sync.save(account, libraryId)
            onDone()
        }
        Unit
    }
    Column(Modifier.fillMaxSize().background(Mori.colors.bg).safeDrawingPadding().imePadding()) {
        // 浏览文件夹时仍保留表单，返回后不用重新填写。
        val account = verified
        if (account != null) FolderBrowser(account, save) { verified = null }
        else AccountForm(sync, draft, libraryId, onClose) { if (libraryId == null) verified = it else save(it) }
    }
}

private class Draft {
    var address by mutableStateOf("")
    var username by mutableStateOf("")
    var password by mutableStateOf("")
}

private sealed interface Question {
    class ClearText(val account: WebDavAccount) : Question
    class Certificate(val account: WebDavAccount, val problem: UntrustedCertificate) : Question
}

@Composable
private fun AccountForm(sync: SyncManager, draft: Draft, libraryId: Long?, onClose: () -> Unit, onVerified: (WebDavAccount) -> Unit) {
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<WebDavAccount?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var question by remember { mutableStateOf<Question?>(null) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(libraryId) {
        if (libraryId == null) return@LaunchedEffect
        try {
            saved = sync.account(libraryId).also { draft.address = it.url.toString(); draft.username = it.username }
        } catch (e: SyncException) {
            error = e.message
        }
    }

    fun connect(account: WebDavAccount, clearTextAccepted: Boolean = false) {
        if (!clearTextAccepted && sendsPasswordInClear(account.url)) {
            question = Question.ClearText(account)
            return
        }
        busy = true
        error = null
        scope.launch {
            try {
                runInterruptible(Dispatchers.IO) { WebDavClient(account).list("") }
                onVerified(account)
            } catch (e: UntrustedCertificate) {
                question = Question.Certificate(account, e)
            } catch (e: SyncException) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    fun submit() {
        val url = parseAddress(draft.address)
        // 换了服务器就要重新输入密码，不把旧密码发给新地址。
        val old = saved?.takeIf { it.url.host == url?.host && it.url.port == url.port && it.url.scheme == url.scheme }
        val password = draft.password.ifEmpty { old?.password.orEmpty() }
        when {
            url == null -> error = "地址格式不对"
            draft.username.isBlank() || password.isEmpty() -> error = "请填写用户名和密码"
            else -> connect(WebDavAccount(url, draft.username.trim(), password, old?.fingerprint))
        }
    }

    TopBar(if (libraryId == null) "添加 WebDAV 书库" else "修改账号", null, onClose)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Hint("文稿会从服务器下载到手机，断网也能看。应用只下载，不会改动服务器上的文件。")
        OutlinedTextField(
            draft.address, { draft.address = it }, Modifier.fillMaxWidth(), label = { Text("地址") },
            placeholder = { Text("https://nas.example:5006/notebook") }, singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        )
        OutlinedTextField(
            draft.username, { draft.username = it }, Modifier.fillMaxWidth(), label = { Text("用户名") }, singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        )
        OutlinedTextField(
            draft.password, { draft.password = it }, Modifier.fillMaxWidth(), label = { Text("密码") }, singleLine = true,
            placeholder = if (saved != null) ({ Text("不改就留空") }) else null,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { TextButton({ visible = !visible }) { Text(if (visible) "隐藏" else "显示") } },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
        )
        error?.let { Text(it, color = Mori.colors.danger, fontSize = 14.sp) }
        Button(::submit, Modifier.fillMaxWidth(), enabled = !busy) { Text(if (busy) "正在连接…" else "连接") }
    }

    when (val q = question) {
        is Question.ClearText -> AlertDialog(
            onDismissRequest = { question = null },
            title = { Text("密码会明文传输") },
            text = { Text("${q.account.url.host} 不是内网地址，又没有使用 https。沿途的网络都能看到你的密码和文稿内容。建议改用 https 地址。") },
            confirmButton = { TextButton({ question = null; connect(q.account, clearTextAccepted = true) }) { Text("仍然连接") } },
            dismissButton = { TextButton({ question = null }) { Text("返回修改") } },
        )
        is Question.Certificate -> AlertDialog(
            onDismissRequest = { question = null },
            title = { Text("无法验证服务器证书") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    Text("如果这是你自己的服务器，请核对下面的指纹与服务器上显示的一致。信任后，只接受这一张证书。")
                    Hint(q.problem.subject)
                    Hint("SHA-256\n" + q.problem.fingerprint)
                }
            },
            confirmButton = {
                TextButton({
                    question = null
                    val a = q.account
                    connect(WebDavAccount(a.url, a.username, a.password, q.problem.fingerprint), clearTextAccepted = true)
                }) { Text("信任这张证书") }
            },
            dismissButton = { TextButton({ question = null }) { Text("取消") } },
        )
        null -> Unit
    }
}

private class Listing(val folders: List<RemoteItem>, val files: Int, val error: String?)

@Composable
private fun ColumnScope.FolderBrowser(account: WebDavAccount, onPicked: (WebDavAccount) -> Unit, onClose: () -> Unit) {
    val client = remember(account) { WebDavClient(account) }
    var current by remember { mutableStateOf("") }
    val up = { if (current.isEmpty()) onClose() else current = current.substringBeforeLast('/', "") }
    BackHandler(onBack = up)
    val listing by produceState<Listing?>(null, current) {
        value = null
        value = try {
            val items = runInterruptible(Dispatchers.IO) { client.list(current) }
            Listing(items.filter { it.isFolder }.sortedWith(compareBy(NaturalOrder) { it.name }), items.count { !it.isFolder && Formats.extension(it.name) in Formats.core }, null)
        } catch (e: SyncException) {
            Listing(emptyList(), 0, e.message)
        }
    }
    val root = account.url.pathSegments.lastOrNull { it.isNotEmpty() } ?: account.url.host
    TopBar(current.substringAfterLast('/').ifEmpty { root }, current.ifEmpty { account.url.host }, up)
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 8.dp)) {
        val state = listing
        when {
            state == null -> item { Hint("正在读取…", Modifier.padding(vertical = 16.dp)) }
            state.error != null -> item { Hint(state.error, Modifier.padding(vertical = 16.dp)) }
            else -> item { Hint("${state.folders.size} 个文件夹，${state.files} 篇文稿", Modifier.padding(vertical = 8.dp)) }
        }
        items(listing?.folders.orEmpty(), key = { it.path }) { folder ->
            Column(Modifier.clickable { current = folder.path }) {
                Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Icon(MoriIcons.Folder, null, Modifier.size(20.dp), tint = if (folder.name.startsWith('.')) Mori.colors.muted else Mori.colors.accent)
                    Text(folder.name, Modifier.weight(1f), color = Mori.colors.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(MoriIcons.Right, null, Modifier.size(16.dp), tint = Mori.colors.muted)
                }
                HorizontalDivider(color = Mori.colors.line)
            }
        }
    }
    Button(
        {
            val url = account.url.newBuilder().apply { if (current.isNotEmpty()) (current.split('/') + "").forEach { addPathSegment(it) } }.build()
            onPicked(WebDavAccount(url, account.username, account.password, account.fingerprint))
        },
        Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp), enabled = listing?.error == null && listing != null,
    ) { Text("把这个文件夹添加为书库") }
}

@Composable
private fun TopBar(title: String, detail: String?, onBack: () -> Unit) {
    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(MoriIcons.Back, "返回", tint = Mori.colors.text) }
        Column(Modifier.weight(1f)) {
            Text(title, color = Mori.colors.text, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, color = Mori.colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.StartEllipsis)
        }
    }
    HorizontalDivider(color = Mori.colors.line)
}
