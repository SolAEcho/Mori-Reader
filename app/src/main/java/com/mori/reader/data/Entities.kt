package com.mori.reader.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mori.reader.library.Formats

/** 书库。WebDAV 书库的 [rootPath] 指向应用私有目录里的镜像。 */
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
        const val TYPE_WEBDAV = "webdav"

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

    /** 附加格式保留扩展名，免得和同名的文稿分不清。 */
    val title: String get() = if (Formats.extension(fileName) in Formats.core) fileName.substringBeforeLast('.').ifEmpty { fileName } else fileName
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

@Entity(
    tableName = "webdav_config",
    foreignKeys = [
        ForeignKey(LibraryEntity::class, ["id"], ["libraryId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class WebDavConfigEntity(
    @PrimaryKey val libraryId: Long,
    val url: String,
    val username: String,
    /** 已加密，见 Secrets。 */
    val password: String,
    /** 用户确认过的自签名证书指纹。 */
    val fingerprint: String?,
    val lastSyncAt: Long?,
)

/** 镜像中一个文件上次同步时在服务器上的版本。 */
@Entity(
    tableName = "sync_entry",
    primaryKeys = ["libraryId", "path"],
    foreignKeys = [
        ForeignKey(LibraryEntity::class, ["id"], ["libraryId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class SyncEntryEntity(
    val libraryId: Long,
    val path: String,
    val etag: String?,
    val modified: String?,
    val size: Long,
    /** 文件太大，只登记了，还没有下载。 */
    val large: Boolean,
)
