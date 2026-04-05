package com.yourname.yash

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.google.firebase.firestore.FirebaseFirestore
import com.yourname.yash.data.local.AppDatabase
import com.yourname.yash.data.repository.UserRepository
import com.yourname.yash.service.MessageService
import com.yourname.yash.ui.navigation.KabhuruNavGraph
import com.yourname.yash.ui.theme.YASHTheme
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (allGranted) {
            Log.d("MainActivity", "All permissions granted, checking user to start service")
            checkUserAndStartService()
        } else {
            Log.w("MainActivity", "Not all permissions granted: $permissions")
            // Still try to start, some functionality might work
            checkUserAndStartService()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val db = AppDatabase.getDatabase(applicationContext)
        val userRepository = UserRepository.getInstance(db.userDao(), FirebaseFirestore.getInstance())

        enableEdgeToEdge()
        setContent {
            val themePreference by userRepository.themeModeFlow.collectAsState(initial = "SYSTEM")
            val darkTheme = when (themePreference) {
                "LIGHT" -> false
                "DARK" -> true
                else -> isSystemInDarkTheme()
            }

            YASHTheme(darkTheme = darkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()
                    KabhuruNavGraph(navController = navController)
                }
            }
        }

        checkAndRequestPermissions()
    }

    private fun checkAndRequestPermissions() {
        val permissions = mutableListOf<String>()
        
        // Always need Location for Nearby Connections discovery
        permissions.add(Manifest.permission.ACCESS_FINE_LOCATION)
        permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
            permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
            permissions.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        }

        val missingPermissions = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missingPermissions.isNotEmpty()) {
            Log.d("MainActivity", "Requesting missing permissions: $missingPermissions")
            requestPermissionsLauncher.launch(missingPermissions.toTypedArray())
        } else {
            checkUserAndStartService()
        }
    }

    private fun checkUserAndStartService() {
        lifecycleScope.launch {
            try {
                val db = AppDatabase.getDatabase(applicationContext)
                val user = db.userDao().getUserFlow().firstOrNull()
                if (user != null) {
                    val intent = Intent(this@MainActivity, MessageService::class.java).apply {
                        putExtra("USER_ID", user.id)
                        putExtra("PRIVATE_KEY", user.privateKey)
                    }
                    Log.d("MainActivity", "Starting MessageService for user: ${user.id}")
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            startForegroundService(intent)
                        } else {
                            startService(intent)
                        }
                    } catch (e: Exception) {
                        Log.e("MainActivity", "ForegroundServiceStartNotAllowedException: ${e.message}")
                        // Fallback: the service might be started later when the app is definitely in foreground
                    }
                } else {
                    Log.d("MainActivity", "No user found in DB, not starting service")
                }
            } catch (e: Exception) {
                Log.e("MainActivity", "Error starting MessageService", e)
            }
        }
    }
}
