package com.yourname.yash.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "contacts")
data class ContactLocal(
    @PrimaryKey val id: String, // 6-digit code
    val name: String,
    val publicKey: String,
    val profilePicture: String? = null // Base64 string
)
