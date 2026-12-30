package com.mori.reader.data

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class DocumentWithState(
    @Embedded val document: DocumentEntity,
    val percent: Float?,
    val finished: Boolean?,
    val openedAt: Long?,
)

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library WHERE type != 'loose' ORDER BY lastOpenedAt DESC")
    fun observeAll(): Flow<List<LibraryEntity>>

    @Query("SELECT * FROM library WHERE id = :id")
    suspend fun get(id: Long): LibraryEntity?

    @Query("SELECT * FROM library WHERE rootPath = :path")
    suspend fun findByPath(path: String): LibraryEntity?

    @Insert
    suspend fun insert(library: LibraryEntity): Long

    @Query("UPDATE library SET lastOpenedAt = :at WHERE id = :id")
    suspend fun touch(id: Long, at: Long)

    @Query("DELETE FROM library WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface DocumentDao {
    @Query(
        "SELECT d.*, s.percent AS percent, s.finished AS finished, s.lastOpenedAt AS openedAt FROM document d " +
            "LEFT JOIN reading_state s ON s.documentId = d.id WHERE d.libraryId = :libraryId AND d.missingSince IS NULL",
    )
    fun observe(libraryId: Long): Flow<List<DocumentWithState>>

    @Query(
        "SELECT d.*, s.percent AS percent, s.finished AS finished, s.lastOpenedAt AS openedAt FROM document d " +
            "JOIN library l ON l.id = d.libraryId JOIN reading_state s ON s.documentId = d.id WHERE l.type = 'loose'",
    )
    fun observeLoose(): Flow<List<DocumentWithState>>

    @Query("SELECT * FROM document WHERE libraryId = :libraryId")
    suspend fun all(libraryId: Long): List<DocumentEntity>

    @Query("SELECT * FROM document WHERE id = :id")
    suspend fun get(id: Long): DocumentEntity?

    @Query("SELECT * FROM document WHERE id = :id")
    fun observeOne(id: Long): Flow<DocumentEntity?>

    @Query("SELECT * FROM document WHERE libraryId = :libraryId AND path = :path AND missingSince IS NULL")
    suspend fun findByPath(libraryId: Long, path: String): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(documents: List<DocumentEntity>)

    @Update
    suspend fun update(documents: List<DocumentEntity>)

    @Query("DELETE FROM document WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("UPDATE document SET contentHash = :hash WHERE id = :id")
    suspend fun setHash(id: Long, hash: String)

    @Query(
        "SELECT id FROM document WHERE libraryId = :libraryId AND missingSince IS NOT NULL AND " +
            "(missingSince < :before OR id NOT IN (SELECT documentId FROM reading_state))",
    )
    suspend fun expired(libraryId: Long, before: Long): List<Long>
}

@Dao
interface ReadingStateDao {
    @Query("SELECT * FROM reading_state WHERE documentId = :id")
    suspend fun get(id: Long): ReadingStateEntity?

    @Upsert
    suspend fun upsert(state: ReadingStateEntity)

    @Query("UPDATE reading_state SET position = :position, percent = :percent WHERE documentId = :id")
    suspend fun setPosition(id: Long, position: String, percent: Float)

    @Query("UPDATE reading_state SET finished = 1 WHERE documentId = :id")
    suspend fun setFinished(id: Long)
}

@Dao
interface SyncDao {
    @Query("SELECT * FROM webdav_config")
    fun observeConfigs(): Flow<List<WebDavConfigEntity>>

    @Query("SELECT * FROM webdav_config WHERE libraryId = :libraryId")
    suspend fun config(libraryId: Long): WebDavConfigEntity?

    @Query("SELECT * FROM webdav_config WHERE url = :url AND username = :username LIMIT 1")
    suspend fun findConfig(url: String, username: String): WebDavConfigEntity?

    @Upsert
    suspend fun putConfig(config: WebDavConfigEntity)

    @Insert
    suspend fun insertLibrary(library: LibraryEntity): Long

    @Transaction
    suspend fun addLibrary(library: LibraryEntity, config: (Long) -> WebDavConfigEntity): Long =
        insertLibrary(library).also { putConfig(config(it)) }

    @Query("UPDATE webdav_config SET lastSyncAt = :at WHERE libraryId = :libraryId")
    suspend fun setSyncedAt(libraryId: Long, at: Long)

    @Query("SELECT * FROM sync_entry WHERE libraryId = :libraryId")
    suspend fun entries(libraryId: Long): List<SyncEntryEntity>

    @Query("SELECT * FROM sync_entry WHERE libraryId = :libraryId AND path = :path")
    suspend fun entry(libraryId: Long, path: String): SyncEntryEntity?

    @Query("SELECT * FROM sync_entry WHERE libraryId = :libraryId AND large")
    suspend fun large(libraryId: Long): List<SyncEntryEntity>

    @Upsert
    suspend fun put(entry: SyncEntryEntity)

    @Query("DELETE FROM sync_entry WHERE libraryId = :libraryId AND path IN (:paths)")
    suspend fun remove(libraryId: Long, paths: List<String>)
}

@Database(
    entities = [LibraryEntity::class, DocumentEntity::class, ReadingStateEntity::class, WebDavConfigEntity::class, SyncEntryEntity::class],
    version = 2,
    autoMigrations = [AutoMigration(1, 2)],
)
abstract class MoriDatabase : RoomDatabase() {
    abstract fun libraries(): LibraryDao
    abstract fun documents(): DocumentDao
    abstract fun readingStates(): ReadingStateDao
    abstract fun sync(): SyncDao
}
