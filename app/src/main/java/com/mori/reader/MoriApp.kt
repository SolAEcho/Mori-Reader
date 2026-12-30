package com.mori.reader

import android.app.Application
import android.webkit.WebView
import androidx.room.Room
import com.mori.reader.data.AppSettings
import com.mori.reader.data.MoriDatabase
import com.mori.reader.data.SettingsStore
import com.mori.reader.library.LibraryRepository
import com.mori.reader.reading.LooseDocuments
import com.mori.reader.reading.ReadingRepository
import com.mori.reader.reading.RemoteImages
import com.mori.reader.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 全局对象都在这里创建，不用依赖注入框架。 */
class MoriApp : Application() {
    /** 离开页面后仍需完成的写入使用它，例如保存阅读位置。 */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val database by lazy { Room.databaseBuilder(this, MoriDatabase::class.java, "mori.db").build() }
    private val settingsStore by lazy { SettingsStore(this) }

    val libraries by lazy { LibraryRepository(database, ::skipFolders) }
    val reading by lazy { ReadingRepository(database) }
    val loose by lazy { LooseDocuments(database, contentResolver, filesDir.resolve("loose")) }
    val sync by lazy { SyncManager(this, scope, database, libraries, { settings.value?.syncOnWifiOnly == true }, ::skipFolders) }
    val remoteImages by lazy { RemoteImages(cacheDir.resolve("remote-images")) }

    /** 为空表示还没从磁盘读出来，此时界面先不绘制，避免主题闪烁。 */
    val settings: StateFlow<AppSettings?> by lazy { settingsStore.settings.stateIn(scope, SharingStarted.Eagerly, null) }

    private fun skipFolders() = (settings.value ?: AppSettings()).skipFolders

    fun updateSettings(change: (AppSettings) -> AppSettings) {
        val current = settings.value ?: return
        scope.launch { settingsStore.save(change(current)) }
    }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
        scope.launch { loose.cleanUp() }
    }
}
