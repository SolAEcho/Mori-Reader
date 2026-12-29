package com.mori.reader.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class MoriTheme(val key: String, val label: String) {
    White("white", "白"),
    Paper("paper", "纸张"),
    Dark("dark", "黑"),
}

data class AppSettings(
    /** 为空表示跟随系统。 */
    val fixedTheme: MoriTheme? = null,
    /** 跟随系统且系统为浅色时使用的主题。 */
    val lightTheme: MoriTheme = MoriTheme.White,
    val fontSize: Int = 16,
    val lineHeight: Float = 1.85f,
    val margin: Int = 22,
    val remoteImages: Boolean = true,
    val syncOnWifiOnly: Boolean = false,
    /** 仅调试版可见：正文改从电脑上的开发服务器加载。 */
    val devServer: Boolean = false,
) {
    fun theme(systemDark: Boolean): MoriTheme = fixedTheme ?: if (systemDark) MoriTheme.Dark else lightTheme
}

private val Context.store by preferencesDataStore("settings")

class SettingsStore(private val context: Context) {
    val settings: Flow<AppSettings> = context.store.data.map { p ->
        val default = AppSettings()
        AppSettings(
            fixedTheme = MoriTheme.entries.find { it.key == p[FIXED_THEME] },
            lightTheme = MoriTheme.entries.find { it.key == p[LIGHT_THEME] } ?: default.lightTheme,
            fontSize = p[FONT_SIZE] ?: default.fontSize,
            lineHeight = p[LINE_HEIGHT] ?: default.lineHeight,
            margin = p[MARGIN] ?: default.margin,
            remoteImages = p[REMOTE_IMAGES] ?: default.remoteImages,
            syncOnWifiOnly = p[SYNC_ON_WIFI_ONLY] ?: default.syncOnWifiOnly,
            devServer = p[DEV_SERVER] ?: default.devServer,
        )
    }

    suspend fun save(s: AppSettings) {
        context.store.edit { p ->
            if (s.fixedTheme == null) p.remove(FIXED_THEME) else p[FIXED_THEME] = s.fixedTheme.key
            p[LIGHT_THEME] = s.lightTheme.key
            p[FONT_SIZE] = s.fontSize
            p[LINE_HEIGHT] = s.lineHeight
            p[MARGIN] = s.margin
            p[REMOTE_IMAGES] = s.remoteImages
            p[SYNC_ON_WIFI_ONLY] = s.syncOnWifiOnly
            p[DEV_SERVER] = s.devServer
        }
    }

    private companion object {
        val FIXED_THEME = stringPreferencesKey("fixedTheme")
        val LIGHT_THEME = stringPreferencesKey("lightTheme")
        val FONT_SIZE = intPreferencesKey("fontSize")
        val LINE_HEIGHT = floatPreferencesKey("lineHeight")
        val MARGIN = intPreferencesKey("margin")
        val REMOTE_IMAGES = booleanPreferencesKey("remoteImages")
        val SYNC_ON_WIFI_ONLY = booleanPreferencesKey("syncOnWifiOnly")
        val DEV_SERVER = booleanPreferencesKey("devServer")
    }
}
