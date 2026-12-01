package com.naai.app.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "conversations")
data class Conversation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val updatedAt: Long
)

@Entity(
    tableName = "messages",
    foreignKeys = [ForeignKey(
        entity = Conversation::class, parentColumns = ["id"],
        childColumns = ["conversationId"], onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("conversationId")]
)
data class ChatMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val role: String,
    val text: String,
    val imagePaths: String = "",
    val fileNames: String = "",
    val fileContext: String = "",
    val createdAt: Long
)

@Entity(tableName = "memories")
data class Memory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val createdAt: Long
)

@Dao
interface ChatDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun conversations(): Flow<List<Conversation>>

    @Query(
        "SELECT * FROM conversations WHERE title LIKE '%' || :q || '%' OR id IN " +
            "(SELECT conversationId FROM messages WHERE text LIKE '%' || :q || '%') ORDER BY updatedAt DESC"
    )
    fun search(q: String): Flow<List<Conversation>>

    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY id ASC")
    suspend fun messages(id: Long): List<ChatMessage>

    @Insert suspend fun insertConversation(c: Conversation): Long
    @Insert suspend fun insertMessage(m: ChatMessage): Long

    @Query("UPDATE conversations SET updatedAt = :t WHERE id = :id")
    suspend fun touch(id: Long, t: Long)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: Long)

    @Query("DELETE FROM conversations")
    suspend fun clearAll()

    @Query("SELECT imagePaths FROM messages WHERE imagePaths != '' AND conversationId = :id")
    suspend fun imagePathsOf(id: Long): List<String>

    @Query("SELECT imagePaths FROM messages WHERE imagePaths != ''")
    suspend fun allImagePaths(): List<String>

    @Query("SELECT * FROM memories ORDER BY id DESC")
    fun memories(): Flow<List<Memory>>

    @Query("SELECT text FROM memories ORDER BY id ASC")
    suspend fun memoryTexts(): List<String>

    @Insert suspend fun insertMemory(m: Memory): Long

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun deleteMemory(id: Long)

    @Query("DELETE FROM memories")
    suspend fun clearMemories()
}

@Database(entities = [Conversation::class, ChatMessage::class, Memory::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): ChatDao

    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(ctx: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "naai.db").build().also { inst = it }
        }
    }
}
