package com.mori.reader.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.mori.reader.data.LibraryEntity
import com.mori.reader.data.MoriDatabase
import com.mori.reader.data.SyncEntryEntity
import com.mori.reader.data.WebDavConfigEntity
import com.mori.reader.library.LibraryRepository
import com.mori.reader.library.LibraryScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File
import java.util.UUID

data class SyncStatus(
    val running: Boolean = false,
    val done: Int = 0,
    /** 为空表示还在列目录。 */
    val total: Int? = null,
    val message: String? = null,
    /** 服务器上不见了、但数量可疑的文件，等用户决定。 */
    val unconfirmedDeletes: List<String> = emptyList(),
)

/** WebDAV 书库的添加、同步和移除。所有调用都在主线程。 */
class SyncManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val db: MoriDatabase,
    private val libraries: LibraryRepository,
    private val wifiOnly: () -> Boolean,
) {
    private val jobs = HashMap<Long, Job>()
    private val _status = MutableStateFlow<Map<Long, SyncStatus>>(emptyMap())
    val status: StateFlow<Map<Long, SyncStatus>> = _status
    val configs = db.sync().observeConfigs()

    /** 保存已经验证过的账号。[libraryId] 不为空时修改原有书库，否则新建。 */
    suspend fun save(account: WebDavAccount, libraryId: Long?): Long {
        val password = withContext(Dispatchers.IO) { Secrets.encrypt(account.password) }
        val address = account.url.toString()
        val existing = libraryId ?: db.sync().findConfig(address, account.username)?.libraryId
        if (existing != null) {
            stop(existing)
            db.sync().putConfig(WebDavConfigEntity(existing, address, account.username, password, account.fingerprint, db.sync().config(existing)?.lastSyncAt))
            libraries.open(existing)
            sync(existing)
            return existing
        }
        val name = account.url.pathSegments.lastOrNull { it.isNotEmpty() } ?: account.url.host
        val root = context.filesDir.resolve("mirror/${UUID.randomUUID()}/files")
        return db.sync().addLibrary(
            LibraryEntity(name = name, type = LibraryEntity.TYPE_WEBDAV, rootPath = root.path, lastOpenedAt = System.currentTimeMillis()),
        ) { WebDavConfigEntity(it, address, account.username, password, account.fingerprint, null) }
    }

    /** 读取已保存的账号，用于修改。 */
    suspend fun account(libraryId: Long): WebDavAccount {
        val config = db.sync().config(libraryId) ?: throw SyncException("缺少账号")
        return withContext(Dispatchers.IO) {
            WebDavAccount(config.url.toHttpUrl(), config.username, Secrets.decrypt(config.password), config.fingerprint)
        }
    }

    /** 移除书库，连同手机上的镜像。服务器上的文件不受影响。 */
    suspend fun remove(library: LibraryEntity) {
        stop(library.id)
        libraries.remove(library.id)
        withContext(Dispatchers.IO) { File(library.rootPath).parentFile!!.deleteRecursively() }
        _status.update { it - library.id }
    }

    fun sync(libraryId: Long) {
        if (jobs[libraryId]?.isActive == true) return
        jobs[libraryId] = scope.launch {
            if (wifiOnly() && !onWifi()) {
                set(libraryId, SyncStatus(message = "当前不是 Wi-Fi，没有同步"))
                return@launch
            }
            set(libraryId, SyncStatus(running = true))
            val result = try {
                val syncer = syncer(libraryId)
                val result = syncer.run(
                    onProgress = { done, total -> _status.update { it + (libraryId to SyncStatus(true, done, total)) } },
                    onReadable = { libraries.refresh(libraryId) },
                )
                if (result.failed == 0) db.sync().setSyncedAt(libraryId, System.currentTimeMillis())
                SyncStatus(
                    message = if (result.failed > 0) "有 ${result.failed} 个文件没有下载成功" else null,
                    unconfirmedDeletes = result.unconfirmedDeletes,
                )
            } catch (e: UntrustedCertificate) {
                SyncStatus(message = "服务器证书变了，请在书库列表里点“账号”重新确认")
            } catch (e: SyncException) {
                SyncStatus(message = e.message)
            }
            // 失败时也可能已经下载了一部分，一并显示出来。
            try {
                libraries.refresh(libraryId)
            } finally {
                set(libraryId, result)
            }
        }
    }

    fun confirmDeletes(libraryId: Long, accepted: Boolean) {
        val paths = _status.value[libraryId]?.unconfirmedDeletes.orEmpty()
        _status.update { it + (libraryId to SyncStatus(message = if (accepted) null else "服务器上少了 ${paths.size} 个文件，手机上仍保留")) }
        if (accepted) scope.launch {
            try {
                syncer(libraryId).delete(paths)
                libraries.refresh(libraryId)
            } catch (e: SyncException) {
                set(libraryId, SyncStatus(message = e.message))
            }
        }
    }

    /** 还没有下载的大文件；不是则返回空。 */
    suspend fun largeFile(libraryId: Long, path: String): SyncEntryEntity? = db.sync().entry(libraryId, path)?.takeIf { it.large }

    suspend fun fetch(entry: SyncEntryEntity, onBytes: (Long) -> Unit) {
        syncer(entry.libraryId).fetch(entry, onBytes)
        libraries.refresh(entry.libraryId)
    }

    private fun set(id: Long, status: SyncStatus) = _status.update { it + (id to status) }

    private suspend fun stop(id: Long) {
        jobs.remove(id)?.cancelAndJoin()
    }

    private suspend fun syncer(libraryId: Long): Syncer {
        val library = db.libraries().get(libraryId) ?: throw SyncException("书库已经移除")
        val root = File(library.rootPath)
        val store = object : SyncStore {
            override suspend fun all() = db.sync().entries(libraryId)
            override suspend fun put(entry: SyncEntryEntity) = db.sync().put(entry)
            override suspend fun remove(paths: List<String>) = paths.chunked(500).forEach { db.sync().remove(libraryId, it) }
        }
        return Syncer(WebDavClient(account(libraryId)), libraryId, root, root.resolveSibling("part"), store, LibraryScanner.DEFAULT_SKIP)
    }

    private fun onWifi(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || network.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}
