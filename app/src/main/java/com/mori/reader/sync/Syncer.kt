package com.mori.reader.sync

import com.mori.reader.data.SyncEntryEntity
import com.mori.reader.library.Formats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** 镜像里每个文件上次同步时的服务器版本。 */
interface SyncStore {
    suspend fun all(): List<SyncEntryEntity>
    suspend fun put(entry: SyncEntryEntity)
    suspend fun remove(paths: List<String>)
}

class SyncPlan(
    val download: List<RemoteItem>,
    /** 太大，只登记，点开时再下载。 */
    val large: List<RemoteItem>,
    val delete: List<String>,
    /** 用户改了设置后不再需要的文件，不算服务器上不见了。 */
    val dropped: List<String>,
    /** 删除得可疑，要先问用户。 */
    val suspicious: Boolean,
)

const val LARGE_FILE_BYTES = 50L * 1024 * 1024

/** 比较服务器清单与上次的记录。[skip] 是跳过的文件夹名，[present] 判断本地文件是否还在。 */
fun planSync(known: List<SyncEntryEntity>, remote: List<RemoteItem>, skip: Set<String>, present: (String) -> Boolean): SyncPlan {
    val before = known.associateBy { it.path }
    fun unchanged(item: RemoteItem, entry: SyncEntryEntity) =
        if (item.etag != null && entry.etag != null) item.etag == entry.etag
        else item.modified == entry.modified && item.size == entry.size

    val download = mutableListOf<RemoteItem>()
    val large = mutableListOf<RemoteItem>()
    for (item in remote) {
        val entry = before[item.path]
        val same = entry != null && unchanged(item, entry)
        if (same && (entry.large || present(item.path))) continue
        if (item.size > LARGE_FILE_BYTES) large += item else download += item
    }
    val remotePaths = remote.mapTo(HashSet()) { it.path }
    val (dropped, delete) = known.map { it.path }.filter { it !in remotePaths }
        .partition { path -> path.split('/').dropLast(1).any { it in skip } }
    val suspicious = delete.isNotEmpty() && (remote.isEmpty() || delete.size * 2 > known.size - dropped.size)
    return SyncPlan(download, large, delete, dropped, suspicious)
}

class SyncResult(val downloaded: Int, val failed: Int, val unconfirmedDeletes: List<String>)

/** 把服务器上的一个文件夹单向下载到 [root]。任何一步失败都不会删除文件。 */
class Syncer(
    private val client: WebDavClient,
    private val libraryId: Long,
    private val root: File,
    private val temp: File,
    private val store: SyncStore,
    private val skip: Set<String>,
) {
    /**
     * [onProgress] 报告已下载数和总数，总数为空表示还在列目录。
     * [onReadable] 在下载途中定期调用，让已经下好的文稿先显示出来。
     */
    suspend fun run(onProgress: (Int, Int?) -> Unit = { _, _ -> }, onReadable: suspend () -> Unit = {}): SyncResult {
        onProgress(0, null)
        val remote = listAll()
        val plan = planSync(store.all(), remote, skip) { root.resolve(it).isFile }
        for (item in plan.large) {
            root.resolve(item.path).delete()
            store.put(entry(item, large = true))
        }
        root.mkdirs()
        if (plan.download.sumOf { it.size } > root.usableSpace) throw SyncException("手机存储空间不足")
        val failed = download(plan, onProgress, onReadable)
        // 有文件没下载成功时先不删，避免改名的文件新旧两份都没有。
        val delete = if (failed > 0) emptyList() else plan.delete
        delete(plan.dropped)
        if (!plan.suspicious) delete(delete)
        return SyncResult(plan.download.size - failed, failed, if (plan.suspicious) delete else emptyList())
    }

    /** 从镜像里删除服务器上已经没有的文件。 */
    suspend fun delete(paths: List<String>) {
        for (path in paths) {
            root.resolve(path).delete()
            // 顺手清掉变空的文件夹；非空文件夹删不掉，正好停下。
            var folder = root.resolve(path).parentFile
            while (folder != null && folder != root && folder.delete()) folder = folder.parentFile
        }
        store.remove(paths)
    }

    /** 单独下载一个大文件。 */
    suspend fun fetch(entry: SyncEntryEntity, onBytes: (Long) -> Unit) {
        save(RemoteItem(entry.path, false, entry.size, entry.modified, entry.etag), onBytes)
        store.put(entry.copy(large = false))
    }

    /** 逐层列出全部可以打开的文件。任何一层失败都会抛出，整次同步作废。 */
    private suspend fun listAll(): List<RemoteItem> = coroutineScope {
        val files = mutableListOf<RemoteItem>()
        val permits = Semaphore(4)
        var level = listOf("")
        while (level.isNotEmpty()) {
            val items = level.map { folder ->
                async { permits.withPermit { runInterruptible(Dispatchers.IO) { client.list(folder) } } }
            }.awaitAll().flatten()
            files += items.filter { !it.isFolder && Formats.extension(it.name) in Formats.all }
            level = items.filter { it.isFolder && it.name !in skip }.map { it.path }
        }
        files
    }

    private suspend fun download(plan: SyncPlan, onProgress: (Int, Int?) -> Unit, onReadable: suspend () -> Unit): Int = coroutineScope {
        val total = plan.download.size
        if (total == 0) return@coroutineScope 0
        temp.deleteRecursively()
        val permits = Semaphore(3)
        val counting = Mutex()
        var done = 0
        var failed = 0
        onProgress(0, total)
        plan.download.map { item ->
            async {
                permits.withPermit {
                    val ok = try {
                        save(item)
                        true
                    } catch (_: HttpStatusException) {
                        false
                    }
                    if (ok) store.put(entry(item, large = false))
                    counting.withLock {
                        if (ok) done++ else failed++
                        onProgress(done + failed, total)
                        // 有删除时要等最后一起扫描，否则认不出改名。
                        if (plan.delete.isEmpty() && (done + failed) % 40 == 0) onReadable()
                    }
                }
            }
        }.awaitAll()
        failed
    }

    /** 先写到临时文件，完整后再替换正式文件。 */
    private suspend fun save(item: RemoteItem, onBytes: (Long) -> Unit = {}) = runInterruptible(Dispatchers.IO) {
        temp.mkdirs()
        val part = File.createTempFile("mori", ".part", temp)
        try {
            client.download(item.path, part, onBytes)
            item.modified?.let(::parseHttpDate)?.let { part.setLastModified(it) }
            val target = root.resolve(item.path)
            // 服务器上原来的文件换成了同名文件夹，或者反过来。
            generateSequence(target.parentFile) { it.parentFile }.takeWhile { it != root }.filter { it.isFile }.forEach { it.delete() }
            if (target.isDirectory) target.deleteRecursively()
            target.parentFile!!.mkdirs()
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            throw SyncException("无法保存 ${item.name}", e)
        } finally {
            part.delete()
        }
    }

    private fun entry(item: RemoteItem, large: Boolean) =
        SyncEntryEntity(libraryId, item.path, item.etag, item.modified, item.size, large)
}

private fun parseHttpDate(text: String): Long? =
    runCatching { ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
