package com.mori.reader.reading

import com.mori.reader.data.DocumentEntity
import com.mori.reader.data.LibraryEntity
import com.mori.reader.data.MoriDatabase
import com.mori.reader.data.ReadingStateEntity
import com.mori.reader.library.resolveInside
import com.mori.reader.library.sha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

data class OpenedDocument(val library: LibraryEntity, val document: DocumentEntity, val state: ReadingStateEntity) {
    val file = File(library.rootPath, document.path)

    /** 打开时的文件版本，用来发现阅读途中的更新。 */
    val stamp = stamp()

    fun stamp() = file.length() to file.lastModified()
}

class ReadingRepository(private val db: MoriDatabase) {
    suspend fun open(documentId: Long): OpenedDocument? = withContext(Dispatchers.IO) {
        val document = db.documents().get(documentId) ?: return@withContext null
        val library = db.libraries().get(document.libraryId) ?: return@withContext null
        val now = System.currentTimeMillis()
        val state = (db.readingStates().get(documentId) ?: ReadingStateEntity(documentId, lastOpenedAt = now)).copy(lastOpenedAt = now)
        db.readingStates().upsert(state)
        OpenedDocument(library, document, state)
    }

    /** 记下内容哈希，以后文件改名时靠它认出来。 */
    suspend fun remember(opened: OpenedDocument) = withContext(Dispatchers.IO) {
        val file = resolveInside(File(opened.library.rootPath), opened.document.path) ?: return@withContext
        runCatching { sha256(file) }.onSuccess { db.documents().setHash(opened.document.id, it) }
    }

    /** 打开之后文件内容是否变过。每次刷新书库或同步后重新判断。 */
    fun changed(opened: OpenedDocument): Flow<Boolean> = db.documents().observeOne(opened.document.id)
        .map { opened.file.isFile && opened.stamp() != opened.stamp }.flowOn(Dispatchers.IO)

    suspend fun find(libraryId: Long, path: String) = db.documents().findByPath(libraryId, path)

    suspend fun savePosition(documentId: Long, position: String, percent: Float) =
        db.readingStates().setPosition(documentId, position, percent)

    suspend fun markFinished(documentId: Long) = db.readingStates().setFinished(documentId)

    suspend fun libraryRoot(libraryId: Long): File? = db.libraries().get(libraryId)?.let { File(it.rootPath) }
}
