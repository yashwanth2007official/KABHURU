package com.yourname.yash.service

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.firebase.firestore.FirebaseFirestore
import com.yourname.yash.MainActivity
import com.yourname.yash.data.local.AppDatabase
import com.yourname.yash.data.repository.ContactRepository
import com.yourname.yash.data.repository.MessageRepository
import com.yourname.yash.data.repository.UserRepository
import com.yourname.yash.util.CryptoUtils
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

class MessageService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var messageRepository: MessageRepository? = null
    private var contactRepository: ContactRepository? = null
    private var listeningJob: Job? = null
    
    private val channelId = "message_service_channel"
    private val notificationId = 1001

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        
        startForegroundServiceCompat()
    }

    private fun startForegroundServiceCompat() {
        val notification = getForegroundNotification()
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or 
                       ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            
            // Only add remoteMessaging if on API 34+ as it matches the manifest
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // Using literal to avoid compilation error if target SDK < 34, 
                // but wrapped in check to satisfy runtime.
                type = type or 0x00000200 // ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
            }
            
            try {
                startForeground(notificationId, notification, type)
            } catch (e: Exception) {
                Log.e("MessageService", "Failed to start foreground service with types", e)
                startForeground(notificationId, notification)
            }
        } else {
            startForeground(notificationId, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val userId = intent?.getStringExtra("USER_ID")
        val privateKeyString = intent?.getStringExtra("PRIVATE_KEY")

        if (userId != null && privateKeyString != null) {
            startListening(userId, privateKeyString)
        } else {
            serviceScope.launch {
                val db = AppDatabase.getDatabase(applicationContext)
                db.userDao().getUserFlow()
                    .distinctUntilChanged { old, new -> old?.id == new?.id }
                    .collectLatest { user ->
                        if (user != null) {
                            startListening(user.id, user.privateKey)
                        } else {
                            stopSelf()
                        }
                    }
            }
        }

        return START_STICKY
    }

    private fun getForegroundNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("YASH Messaging Service")
            .setContentText("Keeping you connected to your mesh network.")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun startListening(userId: String, privateKeyString: String) {
        listeningJob?.cancel()
        listeningJob = serviceScope.launch {
            val db = AppDatabase.getDatabase(applicationContext)
            val firestore = FirebaseFirestore.getInstance()
            
            if (messageRepository == null) {
                messageRepository = MessageRepository.getInstance(db.messageDao(), firestore)
                messageRepository?.onMessageReceived = { senderId ->
                    showNewMessageNotification(senderId)
                }
            }
            
            if (contactRepository == null) {
                contactRepository = ContactRepository.getInstance(db.contactDao(), firestore)
            }

            val userRepository = UserRepository.getInstance(db.userDao(), firestore)

            try {
                val privateKey = CryptoUtils.stringToPrivateKey(privateKeyString)
                
                messageRepository?.stopListener()
                messageRepository?.startGlobalMessageListener(applicationContext, userId, privateKey) {
                    userRepository.isPrivacyMode.value
                }
                
                messageRepository?.initMesh(applicationContext, userId, privateKeyString)
                
            } catch (e: Exception) {
                Log.e("MessageService", "Error in startListening", e)
            }
        }
    }

    private fun showNewMessageNotification(senderId: String) {
        serviceScope.launch {
            val contact = contactRepository?.getContactById(senderId)
            val displayName = contact?.name ?: senderId

            val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val intent = Intent(this@MessageService, MainActivity::class.java)
            val pendingIntent = PendingIntent.getActivity(
                this@MessageService, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(this@MessageService, channelId)
                .setContentTitle("New Message")
                .setContentText("You have a new message from $displayName")
                .setSmallIcon(android.R.drawable.ic_dialog_info) 
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()

            notificationManager.notify(System.currentTimeMillis().toInt(), notification)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            channelId,
            "Message Notifications",
            NotificationManager.IMPORTANCE_HIGH
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        messageRepository?.stopListener()
        messageRepository?.stopMesh()
        serviceScope.cancel()
    }
}
