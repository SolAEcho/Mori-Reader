package com.mori.reader.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mori.reader.BuildConfig
import com.mori.reader.data.AppSettings
import com.mori.reader.data.MoriTheme
import com.mori.reader.data.ReadingFont
import com.mori.reader.data.ReadingOrientation
import com.mori.reader.home.Hint
import com.mori.reader.home.ScreenTitle
import com.mori.reader.library.LibraryScanner
import com.mori.reader.ui.theme.Mori
import com.mori.reader.ui.theme.colors
import java.util.Locale
import kotlin.math.roundToInt

typealias Change = ((AppSettings) -> AppSettings) -> Unit

@Composable
fun SettingsTab(settings: AppSettings, onChange: Change, onLicenses: () -> Unit) {
    var skipping by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ScreenTitle("设置")
        Section("外观")
        Hint("主题")
        ThemeSettings(settings, onChange)
        TextSettings(settings, onChange)
        Section("阅读")
        SwitchRow("音量键翻页", "只在正文里有效，看图片和图表时仍是调音量。", settings.volumeKeys) { v -> onChange { it.copy(volumeKeys = v) } }
        SwitchRow("加载联网图片", "图片所在的网站会知道你的 IP 和打开时间。", settings.remoteImages) { v -> onChange { it.copy(remoteImages = v) } }
        Section("书库与同步")
        SwitchRow("仅在 Wi-Fi 下同步", "关闭时，用流量也会同步 WebDAV 书库。", settings.syncOnWifiOnly) { v -> onChange { it.copy(syncOnWifiOnly = v) } }
        LinkRow("跳过的文件夹", settings.skipFolders.sorted().joinToString("、").ifEmpty { "没有" }) { skipping = true }
        Section("文件显示")
        SwitchRow("列出文本和表格文件", "txt、csv、tsv。不列出时，仍能从文稿里的链接打开。", settings.showTexts) { v -> onChange { it.copy(showTexts = v) } }
        SwitchRow("列出图片文件", "png、jpg、webp、gif、svg。", settings.showImages) { v -> onChange { it.copy(showImages = v) } }
        Section("关于")
        Column(Modifier.padding(vertical = 6.dp)) {
            Text("Mori Reader ${BuildConfig.VERSION_NAME}", color = Mori.colors.text, fontSize = 15.sp)
            Hint("只读，不会改动你的任何文件。")
        }
        LinkRow("开源许可", "用到的开源软件和字体") { onLicenses() }
        if (BuildConfig.DEBUG) {
            SwitchRow("使用电脑上的正文网页", "先在电脑上运行 npm run dev 和 adb reverse tcp:5173 tcp:5173。", settings.devServer) { v ->
                onChange { it.copy(devServer = v) }
            }
        }
    }
    if (skipping) SkipDialog(settings.skipFolders, { v -> onChange { it.copy(skipFolders = v) } }) { skipping = false }
}

@Composable
private fun Section(title: String) =
    Text(title, Modifier.padding(top = 18.dp), color = Mori.colors.accent, fontSize = 13.sp, lineHeight = 20.sp)

@Composable
private fun SkipDialog(folders: Set<String>, onSave: (Set<String>) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(folders.sorted().joinToString("\n")) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("跳过的文件夹") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("每行写一个文件夹名，任何一层的同名文件夹都会跳过。WebDAV 书库下次同步时，会删掉手机上这些文件夹的副本。")
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 4, maxLines = 8)
            }
        },
        confirmButton = { TextButton({ onSave(parseFolders(text)); onDismiss() }) { Text("保存") } },
        dismissButton = {
            Row {
                TextButton({ text = LibraryScanner.DEFAULT_SKIP.sorted().joinToString("\n") }) { Text("恢复默认") }
                TextButton(onDismiss) { Text("取消") }
            }
        },
    )
}

internal fun parseFolders(text: String): Set<String> = text.lines().map { it.trim().trim('/', '\\') }.filter { it.isNotEmpty() }.toSet()

@Composable
fun ThemeSettings(settings: AppSettings, onChange: Change) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("跟随系统", settings.fixedTheme == null, null, Modifier.weight(1.4f)) { onChange { it.copy(fixedTheme = null) } }
            for (theme in MoriTheme.entries) {
                Choice(theme.label, settings.fixedTheme == theme, theme, Modifier.weight(1f)) { onChange { it.copy(fixedTheme = theme) } }
            }
        }
        if (settings.fixedTheme == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Hint("系统为浅色时用", Modifier.weight(1.4f))
                for (theme in listOf(MoriTheme.White, MoriTheme.Paper)) {
                    Choice(theme.label, settings.lightTheme == theme, theme, Modifier.weight(1f)) { onChange { it.copy(lightTheme = theme) } }
                }
            }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, theme: MoriTheme?, modifier: Modifier, onClick: () -> Unit) {
    val colors = theme?.colors() ?: Mori.colors
    val shape = RoundedCornerShape(12.dp)
    Text(
        label,
        modifier.heightIn(min = 48.dp).clip(shape).background(if (theme == null) Mori.colors.surface else colors.bg)
            .border(if (selected) 2.dp else 1.dp, if (selected) Mori.colors.accent else Mori.colors.line, shape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 13.dp),
        color = colors.text, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, maxLines = 1,
    )
}

@Composable
fun OrientationSettings(settings: AppSettings, onChange: Change) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Hint("只影响阅读页。选“跟随”时，由手机的自动旋转决定。")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (value in ReadingOrientation.entries) {
                Choice(value.label, settings.orientation == value, null, Modifier.weight(1f)) { onChange { it.copy(orientation = value) } }
            }
        }
    }
}

@Composable
fun TextSettings(settings: AppSettings, onChange: Change) {
    Column {
        Row(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text("字体", Modifier.weight(0.6f), color = Mori.colors.text, fontSize = 15.sp)
            for (font in ReadingFont.entries) {
                Choice(font.label, settings.font == font, null, Modifier.weight(1f)) { onChange { it.copy(font = font) } }
            }
        }
        SliderRow("字号", settings.fontSize.toFloat(), 13f..26f, 12, { it.roundToInt().toString() }) { v -> onChange { it.copy(fontSize = v.roundToInt()) } }
        SliderRow("行距", settings.lineHeight, 1.4f..2.2f, 15, { String.format(Locale.ROOT, "%.2f", it) }) { v -> onChange { it.copy(lineHeight = v) } }
        SliderRow("页边距", settings.margin.toFloat(), 12f..40f, 13, { it.roundToInt().toString() }) { v -> onChange { it.copy(margin = v.roundToInt()) } }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, format: (Float) -> String, onDone: (Float) -> Unit) {
    // 拖动时只更新界面，松手后再保存。
    var current by remember(value) { mutableFloatStateOf(value) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(label, Modifier.weight(0.22f), color = Mori.colors.text, fontSize = 15.sp)
        Slider(
            current, { current = it }, Modifier.weight(0.63f).semantics { contentDescription = label },
            valueRange = range, steps = steps, onValueChangeFinished = { onDone(current) },
        )
        Hint(format(current), Modifier.weight(0.15f))
    }
}

@Composable
private fun LinkRow(label: String, hint: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp)) {
        Text(label, color = Mori.colors.text, fontSize = 15.sp)
        Hint(hint)
    }
}

@Composable
private fun SwitchRow(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Mori.colors.text, fontSize = 15.sp)
            Hint(hint)
        }
        Switch(checked, onCheckedChange = null)
    }
}
