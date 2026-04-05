package com.yourname.yash.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "mesh_packets")
data class MeshPacketLocal(
    @PrimaryKey val mid: String, // Message ID
    val sid: String,             // Sender ID
    val rid: String,             // Recipient ID
    val data: String,            // Encrypted Payload
    val ts: Long,                // Timestamp
    val hops: Int,               // Current Hop Count
    val ttl: Int                 // Time To Live
)
