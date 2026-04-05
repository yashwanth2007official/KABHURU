package com.yourname.yash

import android.app.Application
import android.content.Intent
import android.os.Build
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import com.yourname.yash.data.local.AppDatabase
import com.yourname.yash.service.MessageService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class YashApplication : Application() {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        
        try {
            FirebaseApp.initializeApp(this)
            
            val firestore = FirebaseFirestore.getInstance()
            val settings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(PersistentCacheSettings.newBuilder().build())
                .build()
            firestore.firestoreSettings = settings
            
            observeUserAndStartService()
            
        } catch (e: Exception) {
            Log.e("YashApplication", "Error during initialization", e)
        }
    }

    private fun observeUserAndStartService() {
        applicationScope.launch(Dispatchers.IO) {
            val db = AppDatabase.getDatabase(this@YashApplication)
            
            db.userDao().getUserFlow()
                .distinctUntilChanged { old, new -> old?.id == new?.id }
                .collectLatest { user ->
                    val intent = Intent(this@YashApplication, MessageService::class.java)
                    if (user != null) {
                        Log.d("YashApplication", "User detected: ${user.id}. Starting MessageService.")
                        intent.putExtra("USER_ID", user.id)
                        intent.putExtra("PRIVATE_KEY", user.privateKey)
                        
                        try {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                startForegroundService(intent)
                            } else {
                                startService(intent)
                            }
                        } catch (e: Exception) {
                            // This catches ForegroundServiceStartNotAllowedException on Android 12+
                            Log.e("YashApplication", "Could not start MessageService from background: ${e.message}")
                        }
                    } else {
                        Log.d("YashApplication", "No user profile found. Stopping MessageService.")
                        stopService(intent)
                    }
                }
        }
    }
}
