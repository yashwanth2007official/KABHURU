package com.yourname.yash.data.repository

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.yourname.yash.data.local.dao.ContactDao
import com.yourname.yash.data.local.entities.ContactLocal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await

class ContactRepository private constructor(
    private val contactDao: ContactDao,
    private val firestore: FirebaseFirestore
) {
    val allContactsFlow: Flow<List<ContactLocal>> = contactDao.getAllContactsFlow()

    companion object {
        @Volatile
        private var INSTANCE: ContactRepository? = null

        fun getInstance(contactDao: ContactDao, firestore: FirebaseFirestore): ContactRepository {
            return INSTANCE ?: synchronized(this) {
                val instance = ContactRepository(contactDao, firestore)
                INSTANCE = instance
                instance
            }
        }
    }

    suspend fun addContactByCode(name: String, code: String): Result<Unit> {
        Log.d("ContactRepository", "Attempting to add contact by code: $code")
        return try {
            val doc = firestore.collection("users").document(code).get().await()
            
            if (doc.exists()) {
                val publicKey = doc.getString("publicKey")
                    ?: return Result.failure(Exception("User found but public key is missing"))
                
                // If provided name is default or blank, fetch from Firestore
                val finalName = if (name.startsWith("Contact ") || name.isBlank()) {
                    doc.getString("name") ?: name
                } else {
                    name
                }
                
                val profilePicture = doc.getString("profilePicture")

                val contact = ContactLocal(
                    id = code, 
                    name = finalName,
                    publicKey = publicKey,
                    profilePicture = profilePicture
                )
                contactDao.insertContact(contact)
                Result.success(Unit)
            } else {
                Result.failure(Exception("User not found with code $code."))
            }
        } catch (e: Exception) {
            Log.e("ContactRepository", "Error adding contact", e)
            Result.failure(e)
        }
    }

    suspend fun deleteContactById(contactId: String): Result<Unit> {
        return try {
            contactDao.deleteContactById(contactId)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e("ContactRepository", "Error deleting contact $contactId", e)
            Result.failure(e)
        }
    }

    suspend fun getContactById(contactId: String): ContactLocal? {
        return contactDao.getContactById(contactId)
    }
}
