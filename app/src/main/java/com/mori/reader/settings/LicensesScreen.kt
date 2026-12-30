package com.mori.reader.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mori.reader.ui.MoriIcons
import com.mori.reader.ui.theme.Mori
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 前一份是手写的原生部分，后一份由正文网页构建时自动生成。 */
private val FILES = listOf("licenses.txt", "reader/licenses.md")

@Composable
fun LicensesScreen(onClose: () -> Unit) {
    val assets = LocalContext.current.assets
    val paragraphs by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            FILES.flatMap { name -> assets.open(name).bufferedReader().use { it.readText() }.split(Regex("\\R\\s*\\R")) }.filter { it.isNotBlank() }
        }
    }
    Column(Modifier.fillMaxSize().background(Mori.colors.bg).safeDrawingPadding()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(MoriIcons.Back, "返回", tint = Mori.colors.text) }
            Text("开源许可", color = Mori.colors.text, fontSize = 18.sp)
        }
        HorizontalDivider(color = Mori.colors.line)
        LazyColumn(contentPadding = PaddingValues(22.dp)) {
            items(paragraphs) { Text(it.trim(), Modifier.padding(bottom = 12.dp), color = Mori.colors.muted, fontSize = 12.sp, lineHeight = 18.sp) }
        }
    }
}
