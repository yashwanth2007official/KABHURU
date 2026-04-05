package com.yourname.yash.data.local.dao

import androidx.room.*
import com.yourname.yash.data.local.entities.MessageLocal
import com.yourname.yash.data.local.entities.MessageStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE (senderId = :userId AND receiverId = :otherId) OR (senderId = :otherId AND receiverId = :userId) ORDER BY timestamp ASC")
    fun getChatFlow(userId: String, otherId: String): Flow<List<MessageLocal>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(message: MessageLocal)

    @Update
    suspend fun updateMessage(message: MessageLocal)

    @Query("UPDATE messages SET status = :status WHERE messageId = :globalMessageId")
    suspend fun updateMessageStatusByGlobalId(globalMessageId: String, status: MessageStatus)

    @Query("SELECT * FROM messages ORDER BY timestamp DESC LIMIT 1")
    fun getLastMessageFlow(): Flow<MessageLocal?>

    @Query("DELETE FROM messages")
    suspend fun deleteAllMessages()

    @Query("DELETE FROM messages WHERE (senderId = :userId AND receiverId = :otherId) OR (senderId = :otherId AND receiverId = :userId)")
    suspend fun deleteMessagesWithOtherUser(userId: String, otherId: String)
}
