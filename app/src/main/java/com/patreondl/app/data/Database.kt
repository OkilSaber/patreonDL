package com.patreondl.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

enum class QueueStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED }

@Entity(tableName = "creators")
data class CreatorEntity(
    @PrimaryKey val campaignId: String,
    val name: String,
    val avatarUrl: String?,
    val url: String?,
    val isFree: Boolean,
    val totalPosts: Int? = null,
    val newPosts: Int = 0,
    val moreThanCounted: Boolean = false,
    val lastCompleteAt: Long? = null,
)

@Entity(tableName = "queue")
data class QueueEntity(
    @PrimaryKey val campaignId: String,
    val name: String,
    val status: QueueStatus,
    val position: Long,
    val nextUrl: String? = null,
    val postsDone: Int = 0,
    val postsTotal: Int? = null,
    val filesDone: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val postsAtCursor: Int = 0,
    val skippedAtCursor: Int = 0,
    val failedAtCursor: Int = 0,
    val selectionOf: String? = null,
    val message: String? = null,
)

val QueueEntity.displayName: String get() = if (selectionOf != null) "$name · sélection" else name

@Entity(tableName = "selection_items", primaryKeys = ["entryId", "postId", "fileKey"])
data class SelectionItem(
    val entryId: String,
    val postId: String,
    val fileKey: String,
    val url: String,
    val name: String?,
    val kind: String,
    val postTitle: String,
    val publishedAt: String?,
)

@Entity(tableName = "completed_items")
data class CompletedItem(@PrimaryKey val itemId: String, val campaignId: String)

@Entity(tableName = "saved_files", primaryKeys = ["itemId", "fileKey"])
data class SavedFileEntity(
    val itemId: String,
    val fileKey: String,
    val path: String,
    /** Dossier du post depuis la racine choisie ; absent des téléchargements d'avant la version 0.3. */
    val folder: String? = null,
)

/** Fichier extrait d'une archive ; [path] est relatif au dossier du post. */
@Entity(tableName = "archive_entries", primaryKeys = ["itemId", "archiveKey", "path"])
data class ArchiveEntryEntity(val itemId: String, val archiveKey: String, val path: String, val position: Int)

@Entity(tableName = "issues")
data class IssueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val campaignId: String,
    val text: String,
)

@Dao
interface AppDao {
    @Query("SELECT * FROM creators ORDER BY name COLLATE NOCASE")
    fun creators(): Flow<List<CreatorEntity>>

    @Query("SELECT * FROM creators WHERE campaignId = :campaignId")
    suspend fun creator(campaignId: String): CreatorEntity?

    @Query("SELECT * FROM creators")
    suspend fun allCreators(): List<CreatorEntity>

    @Upsert
    suspend fun saveCreator(creator: CreatorEntity)

    @Query("DELETE FROM creators WHERE campaignId NOT IN (:keep)")
    suspend fun deleteCreatorsExcept(keep: List<String>)

    @Query("UPDATE creators SET lastCompleteAt = :at WHERE campaignId = :campaignId")
    suspend fun setLastComplete(campaignId: String, at: Long)

    @Query("UPDATE creators SET totalPosts = :total, newPosts = :newPosts, moreThanCounted = :more WHERE campaignId = :campaignId")
    suspend fun setCounts(campaignId: String, total: Int?, newPosts: Int, more: Boolean)

    @Query("SELECT * FROM queue ORDER BY position")
    fun queue(): Flow<List<QueueEntity>>

    @Query("SELECT * FROM queue WHERE campaignId = :campaignId")
    suspend fun queueEntry(campaignId: String): QueueEntity?

    @Query("SELECT * FROM queue WHERE status = 'QUEUED' ORDER BY position LIMIT 1")
    suspend fun nextQueued(): QueueEntity?

    @Query("SELECT COALESCE(MAX(position), 0) + 1 FROM queue")
    suspend fun nextPosition(): Long

    @Upsert
    suspend fun saveQueueEntry(entry: QueueEntity)

    @Query("DELETE FROM queue WHERE campaignId = :campaignId")
    suspend fun removeFromQueue(campaignId: String)

    @Query("DELETE FROM queue WHERE status IN ('DONE', 'FAILED')")
    suspend fun clearFinished()

    @Query("UPDATE queue SET status = 'PAUSED' WHERE status IN ('QUEUED', 'RUNNING')")
    suspend fun pauseAll()

    @Query("UPDATE queue SET status = 'QUEUED', message = NULL WHERE status = 'PAUSED'")
    suspend fun resumeAll()

    @Query("UPDATE queue SET status = 'QUEUED' WHERE status = 'RUNNING'")
    suspend fun requeueRunning()

    @Query("UPDATE queue SET status = :status, message = :message WHERE campaignId = :campaignId")
    suspend fun setStatus(campaignId: String, status: QueueStatus, message: String? = null)

    @Query("UPDATE queue SET nextUrl = :next, postsAtCursor = postsDone, skippedAtCursor = skipped, failedAtCursor = failed WHERE campaignId = :campaignId")
    suspend fun setCursor(campaignId: String, next: String?)

    @Query("UPDATE queue SET postsDone = postsAtCursor, skipped = skippedAtCursor, failed = failedAtCursor WHERE campaignId = :campaignId")
    suspend fun rewindToCursor(campaignId: String)

    @Query("UPDATE queue SET postsAtCursor = 0, skippedAtCursor = 0, failedAtCursor = 0, postsDone = 0, postsTotal = NULL, skipped = 0, failed = 0, message = NULL WHERE campaignId = :campaignId")
    suspend fun resetCounters(campaignId: String)

    @Query("UPDATE queue SET postsTotal = :total WHERE campaignId = :campaignId")
    suspend fun setTotal(campaignId: String, total: Int)

    @Query("UPDATE queue SET postsDone = postsDone + :posts, filesDone = filesDone + :files, skipped = skipped + :skipped, failed = failed + :failed WHERE campaignId = :campaignId")
    suspend fun addCounts(campaignId: String, posts: Int, files: Int, skipped: Int, failed: Int)

    @Query("SELECT EXISTS(SELECT 1 FROM completed_items WHERE itemId = :itemId)")
    suspend fun isComplete(itemId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun markComplete(item: CompletedItem)

    @Query("SELECT * FROM saved_files")
    fun savedFiles(): Flow<List<SavedFileEntity>>

    @Query("SELECT * FROM saved_files WHERE itemId IN (:itemIds)")
    suspend fun savedFilesOf(itemIds: List<String>): List<SavedFileEntity>

    @Query("SELECT * FROM saved_files WHERE itemId = :itemId AND fileKey = :key")
    suspend fun savedFile(itemId: String, key: String): SavedFileEntity?

    @Query("SELECT * FROM archive_entries ORDER BY position")
    fun archiveEntries(): Flow<List<ArchiveEntryEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM archive_entries WHERE itemId = :itemId AND archiveKey = :key)")
    suspend fun isExtracted(itemId: String, key: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addArchiveEntries(entries: List<ArchiveEntryEntity>)

    @Query("DELETE FROM archive_entries")
    suspend fun clearArchiveEntries()

    @Query("SELECT path FROM saved_files WHERE itemId = :itemId AND fileKey = :key")
    suspend fun savedPath(itemId: String, key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveFile(file: SavedFileEntity)

    @Insert
    suspend fun addIssue(issue: IssueEntity)

    @Query("SELECT text FROM issues WHERE campaignId = :campaignId ORDER BY id")
    suspend fun issues(campaignId: String): List<String>

    @Query("DELETE FROM issues WHERE campaignId = :campaignId")
    suspend fun clearIssues(campaignId: String)

    @Query("SELECT * FROM selection_items WHERE entryId = :entryId")
    suspend fun selectionItems(entryId: String): List<SelectionItem>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSelectionItems(items: List<SelectionItem>): List<Long>

    @Query("DELETE FROM selection_items WHERE entryId = :entryId AND postId = :postId AND fileKey = :key")
    suspend fun removeSelectionItem(entryId: String, postId: String, key: String)

    @Query("DELETE FROM selection_items WHERE entryId = :entryId")
    suspend fun clearSelection(entryId: String)

    @Query("DELETE FROM selection_items")
    suspend fun clearAllSelections()

    @Query("UPDATE queue SET postsTotal = COALESCE(postsTotal, 0) + :added WHERE campaignId = :entryId")
    suspend fun addToTotal(entryId: String, added: Int)

    @Query("DELETE FROM completed_items")
    suspend fun clearCompleted()

    @Query("DELETE FROM saved_files")
    suspend fun clearSavedFiles()

    @Query("DELETE FROM issues")
    suspend fun clearAllIssues()

    @Query("DELETE FROM queue")
    suspend fun clearQueue()

    @Query("DELETE FROM creators")
    suspend fun clearCreators()

    @Query("UPDATE creators SET lastCompleteAt = NULL")
    suspend fun resetLastComplete()

    /** Un nouveau dossier est vide : tout l'historique de reprise devient faux. */
    @Transaction
    suspend fun forgetDownloads() {
        clearCompleted()
        clearSavedFiles()
        clearArchiveEntries()
        clearAllSelections()
        clearAllIssues()
        clearQueue()
        resetLastComplete()
    }

    @Transaction
    suspend fun clearEverything() {
        forgetDownloads()
        clearCreators()
    }
}

@Database(
    entities = [CreatorEntity::class, QueueEntity::class, CompletedItem::class, SavedFileEntity::class, IssueEntity::class, SelectionItem::class, ArchiveEntryEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao
}

/** Conserve le suivi de ce qui est déjà téléchargé lors de la mise à jour de l'app. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE queue ADD COLUMN selectionOf TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS selection_items (entryId TEXT NOT NULL, postId TEXT NOT NULL, fileKey TEXT NOT NULL, " +
                "url TEXT NOT NULL, name TEXT, kind TEXT NOT NULL, postTitle TEXT NOT NULL, publishedAt TEXT, " +
                "PRIMARY KEY(entryId, postId, fileKey))",
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE saved_files ADD COLUMN folder TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS archive_entries (itemId TEXT NOT NULL, archiveKey TEXT NOT NULL, path TEXT NOT NULL, " +
                "position INTEGER NOT NULL, PRIMARY KEY(itemId, archiveKey, path))",
        )
    }
}
