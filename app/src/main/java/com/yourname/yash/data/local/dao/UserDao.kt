package com.yourname.yash.data.local.dao

import androidx.room.*
import com.yourname.yash.data.local.entities.UserLocal
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Query("SELECT * FROM user_profile LIMIT 1")
    fun getUserFlow(): Flow<UserLocal?>

    @Query("SELECT * FROM user_profile LIMIT 1")
    suspend fun getUser(): UserLocal?

    @Query("SELECT * FROM user_profile WHERE id = :userId LIMIT 1")
    suspend fun getUserById(userId: String): UserLocal?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUser(user: UserLocal)

    @Query("DELETE FROM user_profile")
    suspend fun deleteUser()
}
