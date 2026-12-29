package com.mori.reader.reading

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.mori.reader.data.DocumentEntity
import com.mori.reader.data.LibraryEntity
import com.mori.reader.data.MoriDatabase
import com.mori.reader.library.Formats
import com.mori.reader.library.sha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** 说明文字可以直接显示给用户的错误。 */
class LooseException(message: String) : Exception(message)

/** 决定散篇保存时用的文件名；不支持的格式返回空。 */
fun looseFileName(displayName: String?, mimeType: String?): String? {
    val clean = displayName.orEmpty().replace(Regex("[/\\\\\\p{Cntrl}]"), "_").trim().trimStart('.')
    val extension = Formats.extension(clean)
    val stem = (if (extension.isEmpty()) clean else clean.substringBeforeLast('.')).take(100).ifBlank { "未命名" }
    return when {
        extension in Formats.all -> "$stem.$extension"
        mimeType == "text/markdown" || mimeType == "text/x-markdown" -> "$stem.md"
        // 有别的扩展名时不猜，那多半是代码或日志。
        mimeType == "text/plain" && extension.isEmpty() -> "$stem.txt"
        mimeType in setOf("text/csv", "text/comma-separated-values") -> "$stem.csv"
        else -> null
    }
}

/**
 * 散篇：从其他应用打开的单个文稿。来源应用给的读取权限很快会失效，所以复制一份到应用私有目录，
 * 放在一个隐藏的内置书库里，路径为 `{内容哈希}/{文件名}`。
 */
class LooseDocuments(private val db: MoriDatabase, private val resolver: ContentResolver, private val root: File) {
    private val lock = Mutex()
    val documents = db.documents().observeLoose()

    /** 返回文稿编号。同样的内容再次打开时沿用原来的记录和阅读位置。 */
    suspend fun import(uri: Uri): Long = lock.withLock {
        withContext(Dispatchers.IO) {
            val name = looseFileName(displayName(uri), resolver.getType(uri)) ?: throw LooseException("不支持这种格式")
            root.mkdirs()
            val temp = File.createTempFile("incoming", null, root)
            try {
                copy(uri, temp)
                val libraryId = libraryId()
                val hash = sha256(temp)
                val existing = db.documents().all(libraryId)
                    .find { it.folder == hash && Formats.extension(it.path) == Formats.extension(name) }
                val path = existing?.path ?: "$hash/$name"
                val target = root.resolve(path)
                target.parentFile!!.mkdirs()
                if (!temp.renameTo(target)) throw IOException("无法保存")
                if (existing != null) return@withContext existing.id
                db.documents().insert(
                    listOf(DocumentEntity(libraryId = libraryId, path = path, size = target.length(), modifiedAt = target.lastModified(), contentHash = hash)),
                )
                db.documents().findByPath(libraryId, path)!!.id
            } finally {
                temp.delete()
            }
        }
    }

    /** 清理长期没有打开的散篇。 */
    suspend fun cleanUp() = lock.withLock {
        withContext(Dispatchers.IO) {
            val library = db.libraries().findByPath(root.path) ?: return@withContext
            val before = System.currentTimeMillis() - KEEP_MS
            val old = db.documents().all(library.id).filter { (db.readingStates().get(it.id)?.lastOpenedAt ?: it.modifiedAt) < before }
            old.forEach { root.resolve(it.folder).deleteRecursively() }
            db.documents().delete(old.map { it.id })
        }
    }

    private suspend fun libraryId(): Long = db.libraries().findByPath(root.path)?.id
        ?: db.libraries().insert(LibraryEntity(name = "散篇", type = LibraryEntity.TYPE_LOOSE, rootPath = root.path, lastOpenedAt = 0))

    private fun displayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun copy(uri: Uri, target: File) {
        val input = try {
            resolver.openInputStream(uri)
        } catch (e: Exception) {
            throw LooseException("无法读取这个文件")
        } ?: throw LooseException("无法读取这个文件")
        input.use {
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) throw LooseException("文件超过 20 MB，无法打开")
                    output.write(buffer, 0, n)
                }
            }
        }
    }

    private companion object {
        const val MAX_BYTES = 20L * 1024 * 1024
        const val KEEP_MS = 90L * 24 * 60 * 60 * 1000
    }
}
