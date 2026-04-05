package com.yourname.yash.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class MessageLocal(
    @PrimaryKey val messageId: String,
    val senderId: String,
    val receiverId: String,
    val content: String, // Encrypted text or URL/Metadata for media
    val timestamp: Long,
    val isMesh: Boolean,
    val type: MessageType = MessageType.TEXT,
    val status: MessageStatus = MessageStatus.SENT,
    val localFilePath: String? = null // For downloaded/captured media
)

enum class MessageStatus {
    SENT, RECEIVED, READ, FAILED, DELIVERED
}

enum class MessageType {
    TEXT, IMAGE, VIDEO, FILE, LOCATION, VOICE
}
