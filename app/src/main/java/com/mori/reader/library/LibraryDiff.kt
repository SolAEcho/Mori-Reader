package com.mori.reader.library

import com.mori.reader.data.DocumentEntity

data class LibraryChanges(
    val insert: List<DocumentEntity>,
    val update: List<DocumentEntity>,
)

/**
 * 比较扫描结果与已有记录。消失的文稿如果在新文件里有唯一的同内容文件，
 * 就视为改名或移动，沿用原记录，阅读位置随之保留。
 */
fun diffLibrary(
    libraryId: Long,
    known: List<DocumentEntity>,
    scanned: List<ScannedFile>,
    unreadable: List<String>,
    now: Long,
    hashOf: (String) -> String?,
): LibraryChanges {
    val byPath = known.associateBy { it.path }
    val scannedPaths = scanned.mapTo(HashSet()) { it.path }
    val added = scanned.filter { it.path !in byPath }.toMutableList()
    val update = mutableListOf<DocumentEntity>()

    for (file in scanned) {
        val doc = byPath[file.path] ?: continue
        if (doc.size != file.size || doc.modifiedAt != file.modifiedAt || doc.missingSince != null) {
            update += doc.copy(size = file.size, modifiedAt = file.modifiedAt, missingSince = null)
        }
    }

    val gone = known.filter { doc -> doc.path !in scannedPaths && unreadable.none { doc.path.startsWith(it) } }
    val hashes = HashMap<String, String?>()
    val claims = gone.filter { it.contentHash != null }.associateWith { doc ->
        added.filter { it.size == doc.size && hashes.getOrPut(it.path) { hashOf(it.path) } == doc.contentHash }
    }
    for (doc in gone) {
        val target = claims[doc]?.singleOrNull()?.takeIf { t -> claims.values.count { t in it } == 1 }
        if (target != null) {
            added -= target
            update += doc.copy(path = target.path, modifiedAt = target.modifiedAt, missingSince = null)
        } else if (doc.missingSince == null) {
            update += doc.copy(missingSince = now)
        }
    }
    return LibraryChanges(
        insert = added.map { DocumentEntity(libraryId = libraryId, path = it.path, size = it.size, modifiedAt = it.modifiedAt) },
        update = update,
    )
}
