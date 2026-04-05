package com.yourname.yash.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "user_profile")
data class UserLocal(
    @PrimaryKey val id: String, // 6-digit code
    val name: String,
    val email: String,
    val publicKey: String,
    val privateKey: String,
    val isMeshMode: Boolean = false,
    val isPrivacyMode: Boolean = false,
    val profilePicture: String? = null, // Base64 string
    val themeMode: String = "SYSTEM" // LIGHT, DARK, SYSTEM
)
