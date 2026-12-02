package com.kai.harness.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface KaiDao {
    @Query("SELECT * FROM chats ORDER BY updatedAt DESC, id DESC")
    fun observeChats(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats ORDER BY updatedAt DESC, id DESC")
    suspend fun allChats(): List<ChatEntity>

    @Insert
    suspend fun insertChat(chat: ChatEntity): Long

    @Query("UPDATE chats SET title = :title, updatedAt = :at WHERE id = :id")
    suspend fun renameChat(id: Long, title: String, at: Long)

    @Query("UPDATE chats SET updatedAt = :at WHERE id = :id")
    suspend fun touchChat(id: Long, at: Long)

    @Query("DELETE FROM chats WHERE id = :id")
    suspend fun deleteChat(id: Long)

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY id ASC")
    fun observeMessages(chatId: Long): Flow<List<ChatMessageEntity>>

    @Insert
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY id ASC")
    suspend fun allMessages(chatId: Long): List<ChatMessageEntity>

    @Query("DELETE FROM messages WHERE chatId = :chatId")
    suspend fun clearMessages(chatId: Long)

    @Query("SELECT * FROM automations ORDER BY createdAt DESC")
    fun observeAutomations(): Flow<List<AutomationEntity>>

    @Query("SELECT * FROM automations ORDER BY createdAt DESC")
    suspend fun allAutomations(): List<AutomationEntity>

    @Query("SELECT * FROM automations WHERE id = :id")
    suspend fun automationById(id: Long): AutomationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAutomation(automation: AutomationEntity): Long

    @Update
    suspend fun updateAutomation(automation: AutomationEntity)

    @Query("UPDATE automations SET nextRunAt = :at WHERE id = :id")
    suspend fun setNextRunAt(id: Long, at: Long)

    /**
     * Atomically claims one due run: succeeds (1 row) only for the first caller
     * while lastRunAt is still before the due time, so an alarm, the watchdog
     * catch-up and a periodic worker can never run the same due time twice.
     */
    @Query(
        "UPDATE automations SET lastRunAt = :now WHERE id = :id AND enabled = 1 " +
            "AND :dueAt > 0 AND lastRunAt < :dueAt"
    )
    suspend fun claimRun(id: Long, dueAt: Long, now: Long): Int

    @Query("DELETE FROM automations WHERE id = :id")
    suspend fun deleteAutomation(id: Long)

    @Query("SELECT * FROM logs ORDER BY id DESC LIMIT 300")
    fun observeLogs(): Flow<List<ActionLogEntity>>

    @Insert
    suspend fun insertLog(log: ActionLogEntity)

    @Query("DELETE FROM logs")
    suspend fun clearLogs()

    @Query("SELECT * FROM auto_replies ORDER BY id DESC LIMIT 200")
    fun observeReplies(): Flow<List<AutoReplyEntity>>

    @Insert
    suspend fun insertReply(reply: AutoReplyEntity)

    @Query("SELECT * FROM auto_replies ORDER BY id DESC LIMIT 1")
    suspend fun latestReply(): AutoReplyEntity?

    @Query("SELECT * FROM auto_replies WHERE appPackage = :pkg AND sender = :sender ORDER BY id DESC LIMIT :limit")
    suspend fun conversation(pkg: String, sender: String, limit: Int): List<AutoReplyEntity>

    @Query("SELECT * FROM auto_replies WHERE status = 'ASKED' ORDER BY id DESC LIMIT 1")
    suspend fun awaitingGuidance(): AutoReplyEntity?

    @Query("SELECT * FROM auto_replies WHERE status = 'ASKED' ORDER BY id DESC LIMIT 1")
    fun observeAwaiting(): Flow<AutoReplyEntity?>

    @Query("UPDATE auto_replies SET outgoing = :reply, status = :status WHERE id = :id")
    suspend fun updateReply(id: Long, reply: String, status: String)

    @Query("UPDATE auto_replies SET status = 'SKIPPED' WHERE status = 'ASKED'")
    suspend fun clearAsking()

    @Query("SELECT * FROM memories ORDER BY updatedAt DESC LIMIT 200")
    fun observeMemories(): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories ORDER BY updatedAt DESC LIMIT 200")
    suspend fun allMemories(): List<MemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemory(memory: MemoryEntity): Long

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun deleteMemory(id: Long)

    @Query("UPDATE memories SET uses = uses + 1, updatedAt = :now WHERE id = :id")
    suspend fun markMemoryUsed(id: Long, now: Long)
}

@Database(
    entities = [ChatEntity::class, ChatMessageEntity::class, AutomationEntity::class, ActionLogEntity::class, AutoReplyEntity::class, MemoryEntity::class],
    version = 4,
    exportSchema = false
)
abstract class KaiDatabase : RoomDatabase() {
    abstract fun dao(): KaiDao

    companion object {
        @Volatile
        private var instance: KaiDatabase? = null

        /** Adds the learned-reply table without dropping existing automations or chats. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE auto_replies ADD COLUMN notificationKey TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `memories` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`appPackage` TEXT NOT NULL, `contact` TEXT NOT NULL, " +
                        "`incoming` TEXT NOT NULL, `reply` TEXT NOT NULL, `uses` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
            }
        }

        /** Remembers the next due time so a run missed by the system can be caught up. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE automations ADD COLUMN nextRunAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Real conversations: every old message becomes the main chat. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val now = System.currentTimeMillis()
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chats` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`title` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL("ALTER TABLE messages ADD COLUMN chatId INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE messages ADD COLUMN attachmentName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN attachmentPath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN attachmentMime TEXT NOT NULL DEFAULT ''")
                db.execSQL("INSERT INTO chats (id, title, createdAt, updatedAt) VALUES (1, 'Main chat', $now, $now)")
            }
        }

        fun get(context: Context): KaiDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                KaiDatabase::class.java,
                "kai_harness.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .fallbackToDestructiveMigration(dropAllTables = true).build().also { instance = it }
        }
    }
}
