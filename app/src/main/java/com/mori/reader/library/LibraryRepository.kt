package com.mori.reader.library

import androidx.room.withTransaction
import com.mori.reader.data.DocumentEntity
import com.mori.reader.data.LibraryEntity
import com.mori.reader.data.MoriDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

class LibraryRepository(private val db: MoriDatabase) {
    private val scanning = Mutex()
    private val links = ConcurrentHashMap<Long, LinkIndex>()
    val libraries = db.libraries().observeAll()

    fun documents(libraryId: Long) = db.documents().observe(libraryId)

    /** 添加书库；同一文件夹已添加过时直接打开它。 */
    suspend fun add(folder: File): Long = withContext(Dispatchers.IO) {
        val path = folder.canonicalPath
        val now = System.currentTimeMillis()
        val existing = db.libraries().findByPath(path)
        if (existing != null) {
            db.libraries().touch(existing.id, now)
            existing.id
        } else {
            db.libraries().insert(LibraryEntity(name = folder.name.ifEmpty { path }, rootPath = path, lastOpenedAt = now))
        }
    }

    suspend fun get(id: Long) = db.libraries().get(id)

    suspend fun open(id: Long) = db.libraries().touch(id, System.currentTimeMillis())

    /** 只移除记录，不碰文件。 */
    suspend fun remove(id: Long) = db.libraries().delete(id)

    /** 双链索引。刷新书库时顺便重建；还没刷新过就现扫一遍。 */
    suspend fun links(libraryId: Long): LinkIndex = links[libraryId] ?: withContext(Dispatchers.IO) {
        val library = db.libraries().get(libraryId)
        if (library == null || library.type == LibraryEntity.TYPE_LOOSE) return@withContext LinkIndex(emptyList())
        LinkIndex(LibraryScanner(File(library.rootPath)).files().map { it.path }.toList()).also { links[libraryId] = it }
    }

    suspend fun refresh(libraryId: Long) = scanning.withLock {
        withContext(Dispatchers.IO) {
            val library = db.libraries().get(libraryId) ?: return@withContext
            val root = File(library.rootPath)
            // 根目录读不了（存储卡拔出、权限被收回）时保持原样，不能当作文稿都被删了。
            if (library.type == LibraryEntity.TYPE_WEBDAV) root.mkdirs()
            if (!root.isDirectory || root.listFiles() == null) throw IOException("无法读取 ${library.rootPath}")

            val known = db.documents().all(libraryId)
            val scanner = LibraryScanner(root)
            val scanned = mutableListOf<ScannedFile>()
            val linkable = mutableListOf<String>()
            scanner.files().onEach { linkable += it.path }.filter { Formats.extension(it.path) in Formats.core }.chunked(200).forEach { batch ->
                scanned += batch
                // 首次扫描边扫边显示；之后要等全部扫完才能判断改名。
                if (known.isEmpty()) db.documents().insert(batch.map { DocumentEntity(libraryId = libraryId, path = it.path, size = it.size, modifiedAt = it.modifiedAt) })
            }
            links[libraryId] = LinkIndex(linkable)
            // 镜像里还没下载的大文件也要列出来。
            val onDisk = scanned.mapTo(HashSet()) { it.path }
            val large = db.sync().large(libraryId).filter { it.path !in onDisk && Formats.extension(it.path) in Formats.core }
                .map { ScannedFile(it.path, it.size, 0) }
            scanned += large
            if (known.isEmpty()) {
                db.documents().insert(large.map { DocumentEntity(libraryId = libraryId, path = it.path, size = it.size, modifiedAt = it.modifiedAt) })
                return@withContext
            }

            val now = System.currentTimeMillis()
            val changes = diffLibrary(libraryId, known, scanned, scanner.unreadable, now) { path ->
                resolveInside(root, path)?.let { runCatching { sha256(it) }.getOrNull() }
            }
            db.withTransaction {
                db.documents().update(changes.update)
                db.documents().insert(changes.insert)
                db.documents().expired(libraryId, now - KEEP_MISSING_MS).chunked(500).forEach { db.documents().delete(it) }
            }
        }
    }

    private companion object {
        const val KEEP_MISSING_MS = 90L * 24 * 60 * 60 * 1000
    }
}
