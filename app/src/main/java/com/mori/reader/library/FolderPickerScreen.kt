package com.mori.reader.library

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.mori.reader.home.Hint
import com.mori.reader.home.ScreenTitle
import com.mori.reader.ui.MoriIcons
import com.mori.reader.ui.theme.Mori
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun FolderPickerScreen(onPicked: (File) -> Unit, onClose: () -> Unit) {
    var granted by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = Environment.isExternalStorageManager() }
    Column(Modifier.fillMaxSize().background(Mori.colors.bg).safeDrawingPadding()) {
        if (granted) Picker(onPicked, onClose) else PermissionRequest(onClose)
    }
}

@Composable
private fun PermissionRequest(onClose: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center) {
        ScreenTitle("需要文件访问权限")
        Hint(
            "Mori Reader 要读取你选的文件夹，包括 . 开头的隐藏文件夹。安卓只有“所有文件访问权限”能做到。\n\n应用只读取文件，不会修改或上传。",
            Modifier.padding(vertical = 16.dp),
        )
        Button({ context.openAllFilesSettings() }) { Text("去授权") }
        TextButton(onClose) { Text("以后再说") }
    }
}

@SuppressLint("InlinedApi")
private fun Context.openAllFilesSettings() {
    val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null))
    // 个别系统没有单个应用的授权页，退回到总列表。
    runCatching { startActivity(own) }.onFailure { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
}

@Composable
private fun Picker(onPicked: (File) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val volumes = remember {
        context.getSystemService(StorageManager::class.java).storageVolumes
            .mapNotNull { v -> v.directory?.let { it to v.getDescription(context) } }
    }
    val roots = volumes.map { it.first.path }
    // 只有一个存储空间时直接进入；空字符串表示正在选择存储空间。
    var current by rememberSaveable { mutableStateOf(roots.singleOrNull().orEmpty()) }
    val up = { if (current in roots) { if (roots.size > 1) current = "" else onClose() } else if (current.isEmpty()) onClose() else current = File(current).parent!! }
    BackHandler(onBack = up)

    val folders by produceState<List<File>?>(null, current) {
        value = null
        value = withContext(Dispatchers.IO) {
            if (current.isEmpty()) volumes.map { it.first }
            else File(current).listFiles { f -> f.isDirectory }.orEmpty().sortedWith(compareBy(NaturalOrder) { it.name })
        }
    }

    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(up) { Icon(MoriIcons.Back, "返回上一级", tint = Mori.colors.text) }
        Column(Modifier.weight(1f)) {
            val volume = volumes.find { it.first.path == current }?.second
            Text(volume ?: File(current).name.ifEmpty { "选择存储空间" }, color = Mori.colors.text, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (current.isNotEmpty()) Text(current, color = Mori.colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.StartEllipsis)
        }
        TextButton(onClose) { Text("取消") }
    }
    HorizontalDivider(color = Mori.colors.line)
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 8.dp)) {
            if (folders?.isEmpty() == true) item { Hint("没有子文件夹。", Modifier.padding(vertical = 16.dp)) }
            items(folders.orEmpty(), key = { it.path }) { folder ->
                Column(Modifier.clickable { current = folder.path }) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        val hidden = folder.name.startsWith('.')
                        Icon(MoriIcons.Folder, null, Modifier.size(20.dp), tint = if (hidden) Mori.colors.muted else Mori.colors.accent)
                        Text(
                            volumes.find { it.first == folder }?.second ?: folder.name, Modifier.weight(1f),
                            color = if (hidden) Mori.colors.muted else Mori.colors.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Icon(MoriIcons.Right, null, Modifier.size(16.dp), tint = Mori.colors.muted)
                    }
                    HorizontalDivider(color = Mori.colors.line)
                }
            }
        }
        if (current.isNotEmpty()) {
            Button({ onPicked(File(current)) }, Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp)) { Text("把这个文件夹添加为书库") }
        }
    }
}
