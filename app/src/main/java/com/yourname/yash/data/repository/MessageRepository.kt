package com.yourname.yash.data.repository

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.yourname.yash.data.local.dao.MessageDao
import com.yourname.yash.data.local.entities.MessageLocal
import com.yourname.yash.data.local.entities.MessageStatus
import com.yourname.yash.data.local.entities.MessageType
import com.yourname.yash.data.mesh.MeshManager
import com.yourname.yash.util.CryptoUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.security.PrivateKey
import java.util.*

class MessageRepository private constructor(
    private val messageDao: MessageDao,
    private val firestore: FirebaseFirestore
) {
    private val repositoryScope = CoroutineScope(Dispatchers.IO)
    private var activeListener: ListenerRegistration? = null
    private var meshManager: MeshManager? = null
    
    var onMessageReceived: ((String) -> Unit)? = null
    private val memoryMessages = MutableStateFlow<Map<String, List<MessageLocal>>>(emptyMap())

    companion object {
        @Volatile
        private var INSTANCE: MessageRepository? = null
        fun getInstance(messageDao: MessageDao, firestore: FirebaseFirestore): MessageRepository {
            return INSTANCE ?: synchronized(this) {
                val instance = MessageRepository(messageDao, firestore)
                INSTANCE = instance
                instance
            }
        }
    }

    fun initMesh(context: Context, userId: String, privateKeyString: String) {
        if (meshManager == null) {
            val db = com.yourname.yash.data.local.AppDatabase.getDatabase(context)
            meshManager = MeshManager(context, messageDao, db.meshPacketDao(), userId, privateKeyString) { 
                onMessageReceived?.invoke(it) 
            }
            meshManager?.startMesh()
        }
    }

    fun getChatFlow(userId: String, otherId: String, isPrivacyMode: Boolean): Flow<List<MessageLocal>> {
        return if (isPrivacyMode) memoryMessages.map { it[otherId] ?: emptyList() }
        else messageDao.getChatFlow(userId, otherId)
    }

    suspend fun sendMessage(
        senderId: String,
        receiverId: String,
        content: String,
        receiverPublicKeyString: String,
        isMesh: Boolean,
        isPrivacyMode: Boolean
    ) {
        sendInternal(senderId, receiverId, content, receiverPublicKeyString, isMesh, isPrivacyMode, MessageType.TEXT)
    }

    suspend fun sendLocation(
        senderId: String,
        receiverId: String,
        latitude: Double,
        longitude: Double,
        receiverPublicKeyString: String,
        isPrivacyMode: Boolean
    ) {
        val locationContent = "$latitude,$longitude"
        sendInternal(senderId, receiverId, locationContent, receiverPublicKeyString, false, isPrivacyMode, MessageType.LOCATION)
    }

    fun sendMediaFile(
        file: File,
        senderId: String,
        receiverId: String,
        type: MessageType,
        receiverPublicKeyString: String,
        isPrivacyMode: Boolean,
        isMesh: Boolean = false
    ) {
        repositoryScope.launch {
            try {
                if (!file.exists()) return@launch

                val fileSize = file.length()
                Log.d("MessageRepo", "Processing media: ${file.name}, size: ${fileSize / 1024} KB")
                
                val base64Content = when (type) {
                    MessageType.IMAGE -> {
                        val threshold = 700 * 1024 
                        if (fileSize > threshold) {
                            val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                            var quality = 80
                            var bytes: ByteArray
                            val out = ByteArrayOutputStream()
                            do {
                                out.reset()
                                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                                bytes = out.toByteArray()
                                quality -= 10
                            } while (bytes.size > threshold && quality > 10)
                            Base64.encodeToString(bytes, Base64.NO_WRAP)
                        } else {
                            Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                        }
                    }
                    else -> {
                        // Docs/Other: Must be < 700KB for Base64 Firestore/Mesh compatibility
                        if (fileSize > 750 * 1024) {
                            Log.e("MessageRepo", "File too large for Mesh/Firestore: ${fileSize / 1024} KB")
                            return@launch
                        }
                        Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                    }
                }

                sendInternal(
                    senderId = senderId,
                    receiverId = receiverId,
                    content = base64Content,
                    receiverPublicKeyString = receiverPublicKeyString,
                    isMesh = isMesh,
                    isPrivacyMode = isPrivacyMode,
                    type = type,
                    localPath = file.absolutePath,
                    extension = file.extension
                )
            } catch (e: Exception) {
                Log.e("MessageRepo", "Media send failed", e)
            }
        }
    }

    suspend fun deleteAllMessages() {
        messageDao.deleteAllMessages()
    }
    
    suspend fun deleteMessagesWithOtherUser(userId: String, otherId: String) {
        messageDao.deleteMessagesWithOtherUser(userId, otherId)
    }

    fun clearMemoryCache() {
        memoryMessages.value = emptyMap()
    }

    private suspend fun sendInternal(
        senderId: String,
        receiverId: String,
        content: String,
        receiverPublicKeyString: String,
        isMesh: Boolean,
        isPrivacyMode: Boolean,
        type: MessageType,
        localPath: String? = null,
        extension: String? = null
    ) {
        try {
            val publicKey = CryptoUtils.stringToPublicKey(receiverPublicKeyString)
            
            // For non-text types, we prepend type info to the content so Mesh receiver knows what it is
            // If extension is available, we prepend it as well: TYPE:FILE:pdf|BASE64
            val typeHeader = if (extension != null && type == MessageType.FILE) "${type.name}:$extension" else type.name
            val rawPayload = if (type == MessageType.TEXT) content else "TYPE:$typeHeader|$content"
            val encryptedContent = CryptoUtils.encrypt(rawPayload, publicKey)
            
            if (encryptedContent.length > 1000000) {
                Log.e("MessageRepo", "Payload too large for transport!")
                return
            }

            val mid = UUID.randomUUID().toString()
            val timestamp = System.currentTimeMillis()

            val message = MessageLocal(
                messageId = mid, senderId = senderId, receiverId = receiverId,
                content = content, timestamp = timestamp, isMesh = isMesh,
                type = type, status = MessageStatus.SENT,
                localFilePath = localPath
            )

            if (isPrivacyMode) addToMemory(receiverId, message) else messageDao.insertMessage(message)

            if (isMesh) {
                meshManager?.sendMeshMessage(receiverId, encryptedContent)
            } else {
                val messageMap = mapOf(
                    "mid" to mid, "senderId" to senderId, "receiverId" to receiverId,
                    "content" to encryptedContent, "timestamp" to timestamp,
                    "isPrivacy" to isPrivacyMode, "type" to type.name
                )
                firestore.collection("messages").document(mid).set(messageMap).await()
                if (!isPrivacyMode) messageDao.updateMessageStatusByGlobalId(mid, MessageStatus.DELIVERED)
            }
        } catch (e: Exception) {
            Log.e("MessageRepo", "sendInternal failed", e)
        }
    }

    private fun addToMemory(otherId: String, message: MessageLocal) {
        val current = memoryMessages.value.toMutableMap()
        val list = current[otherId]?.toMutableList() ?: mutableListOf()
        list.add(message)
        current[otherId] = list
        memoryMessages.value = current
    }

    fun startGlobalMessageListener(context: Context, userId: String, privateKey: PrivateKey, isPrivacyModeProvider: () -> Boolean) {
        if (activeListener != null) return
        activeListener = firestore.collection("messages").whereEqualTo("receiverId", userId)
            .addSnapshotListener { snapshot, _ ->
                snapshot?.documentChanges?.forEach { change ->
                    if (change.type == com.google.firebase.firestore.DocumentChange.Type.ADDED) {
                        val data = change.document.data
                        repositoryScope.launch {
                            try {
                                val encrypted = data["content"] as String
                                val decryptedRaw = CryptoUtils.decrypt(encrypted, privateKey)
                                
                                // Parse type-prepended content: TYPE:FILE:pdf|BASE64
                                val (type, extension, decrypted) = if (decryptedRaw.startsWith("TYPE:")) {
                                    val pipeIndex = decryptedRaw.indexOf("|")
                                    val header = decryptedRaw.substring(5, pipeIndex)
                                    val content = decryptedRaw.substring(pipeIndex + 1)
                                    val headerParts = header.split(":")
                                    val t = MessageType.valueOf(headerParts[0])
                                    val ext = if (headerParts.size > 1) headerParts[1] else null
                                    Triple(t, ext, content)
                                } else {
                                    val t = MessageType.valueOf(data["type"] as? String ?: "TEXT")
                                    Triple(t, null, decryptedRaw)
                                }
                                
                                var localPath: String? = null
                                when (type) {
                                    MessageType.IMAGE -> localPath = saveImageToGallery(context, decrypted)
                                    MessageType.FILE -> localPath = saveFileToDownloads(context, decrypted, extension)
                                    else -> {}
                                }

                                val message = MessageLocal(
                                    messageId = data["mid"] as String,
                                    senderId = data["senderId"] as String,
                                    receiverId = userId,
                                    content = decrypted,
                                    timestamp = data["timestamp"] as Long,
                                    isMesh = false,
                                    type = type,
                                    status = MessageStatus.RECEIVED,
                                    localFilePath = localPath
                                )
                                
                                if ((data["isPrivacy"] as? Boolean ?: false) || isPrivacyModeProvider()) {
                                    addToMemory(message.senderId, message)
                                } else {
                                    messageDao.insertMessage(message)
                                }
                                onMessageReceived?.invoke(message.senderId)
                                change.document.reference.delete()
                            } catch (e: Exception) { 
                                Log.e("MessageRepo", "Error processing received message", e)
                            }
                        }
                    }
                }
            }
    }

    fun processIncomingPayload(context: Context, senderId: String, encryptedData: String, privateKey: PrivateKey): MessageLocal? {
        return try {
            val decryptedRaw = CryptoUtils.decrypt(encryptedData, privateKey)
            
            val (type, extension, decrypted) = if (decryptedRaw.startsWith("TYPE:")) {
                val pipeIndex = decryptedRaw.indexOf("|")
                val header = decryptedRaw.substring(5, pipeIndex)
                val content = decryptedRaw.substring(pipeIndex + 1)
                val headerParts = header.split(":")
                val t = MessageType.valueOf(headerParts[0])
                val ext = if (headerParts.size > 1) headerParts[1] else null
                Triple(t, ext, content)
            } else {
                Triple(MessageType.TEXT, null, decryptedRaw)
            }

            var localPath: String? = null
            when (type) {
                MessageType.IMAGE -> localPath = saveImageToGallery(context, decrypted)
                MessageType.FILE -> localPath = saveFileToDownloads(context, decrypted, extension)
                else -> {}
            }

            MessageLocal(
                messageId = UUID.randomUUID().toString(),
                senderId = senderId,
                receiverId = "me", // Will be corrected by caller
                content = decrypted,
                timestamp = System.currentTimeMillis(),
                isMesh = true,
                type = type,
                status = MessageStatus.RECEIVED,
                localFilePath = localPath
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun saveImageToGallery(context: Context, base64Data: String): String? {
        return try {
            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val filename = "YASH_${System.currentTimeMillis()}.jpg"
            var fos: OutputStream? = null
            var imagePath: String? = null

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/YASH")
                }
                val imageUri: Uri? = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                fos = imageUri?.let { context.contentResolver.openOutputStream(it) }
                imagePath = imageUri?.toString()
            } else {
                val imagesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).toString() + "/YASH"
                val file = File(imagesDir)
                if (!file.exists()) file.mkdirs()
                val image = File(imagesDir, filename)
                fos = FileOutputStream(image)
                imagePath = image.absolutePath
            }

            fos?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it) }
            imagePath
        } catch (e: Exception) { null }
    }

    private fun saveFileToDownloads(context: Context, base64Data: String, extension: String? = null): String? {
        return try {
            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
            val ext = extension ?: "bin"
            val filename = "YASH_DOC_${System.currentTimeMillis()}.$ext"
            var fos: OutputStream? = null
            var filePath: String? = null

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/YASH")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                fos = uri?.let { context.contentResolver.openOutputStream(it) }
                filePath = uri?.toString()
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).toString() + "/YASH"
                val file = File(dir)
                if (!file.exists()) file.mkdirs()
                val doc = File(dir, filename)
                fos = FileOutputStream(doc)
                filePath = doc.absolutePath
            }

            fos?.use { it.write(bytes) }
            filePath
        } catch (e: Exception) { null }
    }

    fun stopListener() {
        activeListener?.remove()
        activeListener = null
    }

    fun stopMesh() {
        meshManager?.stopMesh()
        meshManager = null
    }
}
