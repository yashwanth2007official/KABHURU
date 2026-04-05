package com.yourname.yash.data.repository

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.yourname.yash.data.local.dao.UserDao
import com.yourname.yash.data.local.entities.UserLocal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class UserRepository private constructor(
    private val userDao: UserDao,
    private val firestore: FirebaseFirestore
) {
    private val repositoryScope = CoroutineScope(Dispatchers.IO)
    val userFlow: Flow<UserLocal?> = userDao.getUserFlow()

    private val _isMeshMode = MutableStateFlow(false)
    val isMeshMode: StateFlow<Boolean> = _isMeshMode

    private val _isPrivacyMode = MutableStateFlow(false)
    val isPrivacyMode: StateFlow<Boolean> = _isPrivacyMode
    
    val themeModeFlow: Flow<String> = userFlow.map { it?.themeMode ?: "SYSTEM" }.distinctUntilChanged()

    init {
        repositoryScope.launch {
            userFlow.collectLatest { user ->
                user?.let {
                    _isMeshMode.value = it.isMeshMode
                    _isPrivacyMode.value = it.isPrivacyMode
                }
            }
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: UserRepository? = null

        fun getInstance(userDao: UserDao, firestore: FirebaseFirestore): UserRepository {
            return INSTANCE ?: synchronized(this) {
                val instance = UserRepository(userDao, firestore)
                INSTANCE = instance
                instance
            }
        }
    }

    fun setThemeMode(mode: String) {
        repositoryScope.launch {
            val user = userDao.getUser()
            user?.let {
                userDao.insertUser(it.copy(themeMode = mode))
            }
        }
    }

    fun setMeshMode(enabled: Boolean) {
        _isMeshMode.value = enabled
        repositoryScope.launch {
            val user = userDao.getUser()
            user?.let {
                userDao.insertUser(it.copy(isMeshMode = enabled))
            }
        }
    }

    fun setPrivacyMode(enabled: Boolean) {
        _isPrivacyMode.value = enabled
        repositoryScope.launch {
            val user = userDao.getUser()
            user?.let {
                userDao.insertUser(it.copy(isPrivacyMode = enabled))
            }
        }
    }

    suspend fun updateName(newName: String) {
        val user = userDao.getUser() ?: return
        val updatedUser = user.copy(name = newName)
        userDao.insertUser(updatedUser)
        
        try {
            firestore.collection("users").document(user.id)
                .update("name", newName)
                .await()
        } catch (e: Exception) {
            Log.e("UserRepository", "Failed to update name in Firestore", e)
        }
    }

    suspend fun updateProfilePicture(base64Image: String) {
        val user = userDao.getUser() ?: return
        val updatedUser = user.copy(profilePicture = base64Image)
        userDao.insertUser(updatedUser)
        
        try {
            firestore.collection("users").document(user.id)
                .update("profilePicture", base64Image)
                .await()
        } catch (e: Exception) {
            Log.e("UserRepository", "Failed to update profile picture in Firestore", e)
        }
    }

    suspend fun registerUser(name: String, email: String, id: String, publicKey: String, privateKey: String) {
        Log.d("UserRepository", "Registering new user: $id")
        val userLocal = UserLocal(
            id = id,
            name = name,
            email = email,
            publicKey = publicKey,
            privateKey = privateKey,
            isMeshMode = false,
            isPrivacyMode = false,
            profilePicture = null,
            themeMode = "SYSTEM"
        )
        
        userDao.insertUser(userLocal)

        val userMap = mapOf(
            "id" to id,
            "name" to name,
            "email" to email,
            "publicKey" to publicKey,
            // "privateKey" to privateKey, // REMOVED for security: Never upload private keys to the cloud
            "profilePicture" to null,
            "themeMode" to "SYSTEM"
        )
        try {
            firestore.collection("users").document(id).set(userMap).await()
        } catch (e: Exception) {
            Log.e("UserRepository", "Firestore upload failed", e)
        }
    }

    suspend fun findUserByEmail(email: String): UserLocal? {
        return try {
            val snapshot = firestore.collection("users")
                .whereEqualTo("email", email)
                .get()
                .await()
            
            if (!snapshot.isEmpty) {
                val doc = snapshot.documents[0]
                UserLocal(
                    id = doc.getString("id") ?: "",
                    name = doc.getString("name") ?: "",
                    email = doc.getString("email") ?: "",
                    publicKey = doc.getString("publicKey") ?: "",
                    privateKey = doc.getString("privateKey") ?: "",
                    isMeshMode = false,
                    isPrivacyMode = false,
                    profilePicture = doc.getString("profilePicture"),
                    themeMode = doc.getString("themeMode") ?: "SYSTEM"
                )
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e("UserRepository", "Error finding user by email", e)
            null
        }
    }

    suspend fun restoreExistingUser(user: UserLocal) {
        Log.d("UserRepository", "Restoring existing user locally: ${user.email}")
        userDao.insertUser(user)
    }

    suspend fun isUserRegistered(): Boolean {
        return userDao.getUser() != null
    }
}
