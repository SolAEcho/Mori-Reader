package com.mori.reader.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** 书库。目前只有本地书库；WebDAV 书库在第 3 步加入。 */
@Entity(tableName = "library", indices = [Index("rootPath", unique = true)])
data class LibraryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String = TYPE_LOCAL,
    val rootPath: String,
    val lastOpenedAt: Long,
) {
    companion object {
        const val TYPE_LOCAL = "local"

        /** 收纳散篇的隐藏书库，不出现在书库列表里。 */
        const val TYPE_LOOSE = "loose"
    }
}

/** 文稿。文件消失后先保留记录，用来识别改名和找回阅读位置。 */
@Entity(
    tableName = "document",
    foreignKeys = [
        ForeignKey(LibraryEntity::class, ["id"], ["libraryId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("libraryId", "path", unique = true)],
)
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val libraryId: Long,
    /** 相对书库根目录的路径，以 / 分隔。 */
    val path: String,
    val size: Long,
    val modifiedAt: Long,
    /** 上次打开时的内容哈希；没打开过则为空。 */
    val contentHash: String? = null,
    val missingSince: Long? = null,
) {
    val fileName: String get() = path.substringAfterLast('/')
    val title: String get() = fileName.substringBeforeLast('.').ifEmpty { fileName }
    val folder: String get() = path.substringBeforeLast('/', "")
}

@Entity(
    tableName = "reading_state",
    foreignKeys = [
        ForeignKey(DocumentEntity::class, ["id"], ["documentId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class ReadingStateEntity(
    @PrimaryKey val documentId: Long,
    /** 正文网页产生的位置数据（JSON，自带版本号），原生端不解析。 */
    val position: String? = null,
    val percent: Float = 0f,
    val finished: Boolean = false,
    val lastOpenedAt: Long,
)
