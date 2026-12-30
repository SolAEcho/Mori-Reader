package com.mori.reader.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mori.reader.library.Formats
import com.mori.reader.library.LibraryScanner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class MoriTheme(val key: String, val label: String) {
    White("white", "白"),
    Paper("paper", "纸张"),
    Dark("dark", "黑"),
}

enum class ReadingFont(val key: String, val label: String) {
    System("system", "系统黑体"),
    Serif("serif", "思源宋体"),
}

enum class ReadingOrientation(val key: String, val label: String) {
    Follow("follow", "跟随"),
    Landscape("landscape", "横屏"),
    Portrait("portrait", "竖屏"),
}

data class AppSettings(
    /** 为空表示跟随系统。 */
    val fixedTheme: MoriTheme? = null,
    /** 跟随系统且系统为浅色时使用的主题。 */
    val lightTheme: MoriTheme = MoriTheme.White,
    val font: ReadingFont = ReadingFont.System,
    val fontSize: Int = 16,
    val lineHeight: Float = 1.85f,
    val margin: Int = 22,
    /** 只影响阅读页。 */
    val orientation: ReadingOrientation = ReadingOrientation.Follow,
    val remoteImages: Boolean = true,
    val syncOnWifiOnly: Boolean = false,
    val volumeKeys: Boolean = false,
    /** 附加格式平时不列出来，从链接进入时仍能打开。 */
    val showTexts: Boolean = false,
    val showImages: Boolean = false,
    /** 扫描和同步时跳过的文件夹名。 */
    val skipFolders: Set<String> = LibraryScanner.DEFAULT_SKIP,
    /** 仅调试版可见：正文改从电脑上的开发服务器加载。 */
    val devServer: Boolean = false,
) {
    fun theme(systemDark: Boolean): MoriTheme = fixedTheme ?: if (systemDark) MoriTheme.Dark else lightTheme

    /** 这个文件是否出现在文件树、搜索和“下一篇”里。 */
    fun shows(path: String): Boolean = when {
        Formats.isImage(path) -> showImages
        Formats.isExtraText(path) -> showTexts
        else -> true
    }
}

private val Context.store by preferencesDataStore("settings")

class SettingsStore(private val context: Context) {
    val settings: Flow<AppSettings> = context.store.data.map { p ->
        val default = AppSettings()
        AppSettings(
            fixedTheme = MoriTheme.entries.find { it.key == p[FIXED_THEME] },
            lightTheme = MoriTheme.entries.find { it.key == p[LIGHT_THEME] } ?: default.lightTheme,
            font = ReadingFont.entries.find { it.key == p[FONT] } ?: default.font,
            fontSize = p[FONT_SIZE] ?: default.fontSize,
            lineHeight = p[LINE_HEIGHT] ?: default.lineHeight,
            margin = p[MARGIN] ?: default.margin,
            orientation = ReadingOrientation.entries.find { it.key == p[ORIENTATION] } ?: default.orientation,
            remoteImages = p[REMOTE_IMAGES] ?: default.remoteImages,
            syncOnWifiOnly = p[SYNC_ON_WIFI_ONLY] ?: default.syncOnWifiOnly,
            volumeKeys = p[VOLUME_KEYS] ?: default.volumeKeys,
            showTexts = p[SHOW_TEXTS] ?: default.showTexts,
            showImages = p[SHOW_IMAGES] ?: default.showImages,
            skipFolders = p[SKIP_FOLDERS] ?: default.skipFolders,
            devServer = p[DEV_SERVER] ?: default.devServer,
        )
    }

    suspend fun save(s: AppSettings) {
        context.store.edit { p ->
            if (s.fixedTheme == null) p.remove(FIXED_THEME) else p[FIXED_THEME] = s.fixedTheme.key
            p[LIGHT_THEME] = s.lightTheme.key
            p[FONT] = s.font.key
            p[FONT_SIZE] = s.fontSize
            p[LINE_HEIGHT] = s.lineHeight
            p[MARGIN] = s.margin
            p[ORIENTATION] = s.orientation.key
            p[REMOTE_IMAGES] = s.remoteImages
            p[SYNC_ON_WIFI_ONLY] = s.syncOnWifiOnly
            p[VOLUME_KEYS] = s.volumeKeys
            p[SHOW_TEXTS] = s.showTexts
            p[SHOW_IMAGES] = s.showImages
            p[SKIP_FOLDERS] = s.skipFolders
            p[DEV_SERVER] = s.devServer
        }
    }

    private companion object {
        val FIXED_THEME = stringPreferencesKey("fixedTheme")
        val LIGHT_THEME = stringPreferencesKey("lightTheme")
        val FONT = stringPreferencesKey("font")
        val FONT_SIZE = intPreferencesKey("fontSize")
        val LINE_HEIGHT = floatPreferencesKey("lineHeight")
        val MARGIN = intPreferencesKey("margin")
        val ORIENTATION = stringPreferencesKey("orientation")
        val REMOTE_IMAGES = booleanPreferencesKey("remoteImages")
        val SYNC_ON_WIFI_ONLY = booleanPreferencesKey("syncOnWifiOnly")
        val VOLUME_KEYS = booleanPreferencesKey("volumeKeys")
        val SHOW_TEXTS = booleanPreferencesKey("showTexts")
        val SHOW_IMAGES = booleanPreferencesKey("showImages")
        val SKIP_FOLDERS = stringSetPreferencesKey("skipFolders")
        val DEV_SERVER = booleanPreferencesKey("devServer")
    }
}
