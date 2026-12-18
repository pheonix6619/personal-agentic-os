package com.agenticos.app.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "cached_conversations")
data class CachedConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val selectedModel: String,
    val pinnedModelId: String?,
    val updatedAt: String,
)

@Entity(tableName = "cached_messages")
data class CachedMessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String,
    val contentText: String,
    val modelId: String?,
    val status: String,
    val thinkingText: String,
    val errorDetail: String?,
    val attachmentsJson: String,
    val referencesJson: String,
    val toolRunsJson: String,
    val branchIndex: Int = 0,
    val siblingCount: Int = 1,
    val siblingsJson: String = "[]",
    val promptTreeJson: String = "",
    val createdAt: String,
    val sortOrder: Int,
)

@Dao
interface AosCacheDao {
    @Query("SELECT * FROM cached_conversations ORDER BY updatedAt DESC")
    fun observeConversations(): Flow<List<CachedConversationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversations(items: List<CachedConversationEntity>)

    @Query("DELETE FROM cached_conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    @Query("SELECT * FROM cached_conversations ORDER BY updatedAt DESC")
    suspend fun listConversationsSnapshot(): List<CachedConversationEntity>

    @Query("SELECT * FROM cached_messages ORDER BY conversationId, sortOrder ASC, createdAt ASC")
    suspend fun listMessagesSnapshot(): List<CachedMessageEntity>

    @Query("DELETE FROM cached_conversations")
    suspend fun clearConversations()

    @Query("SELECT * FROM cached_messages WHERE conversationId = :conversationId ORDER BY sortOrder ASC, createdAt ASC")
    fun observeMessages(conversationId: String): Flow<List<CachedMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(items: List<CachedMessageEntity>)

    @Query("DELETE FROM cached_messages WHERE conversationId = :conversationId")
    suspend fun clearMessagesForConversation(conversationId: String)

    @Query("DELETE FROM cached_messages")
    suspend fun clearAllMessages()
}

@Database(
    entities = [CachedConversationEntity::class, CachedMessageEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cacheDao(): AosCacheDao
}
