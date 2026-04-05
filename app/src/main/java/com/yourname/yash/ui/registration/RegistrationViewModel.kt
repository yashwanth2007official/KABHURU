package com.yourname.yash.ui.registration

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.yourname.yash.data.repository.UserRepository
import com.yourname.yash.util.CryptoUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class RegistrationViewModel(private val userRepository: UserRepository) : ViewModel() {

    private val _uiState = MutableStateFlow<RegistrationUiState>(RegistrationUiState.Idle)
    val uiState: StateFlow<RegistrationUiState> = _uiState

    fun registerWithGoogle(name: String, email: String, idToken: String?) {
        if (_uiState.value is RegistrationUiState.Loading) return

        Log.d("RegistrationVM", "Processing authentication for: $email")
        
        viewModelScope.launch {
            _uiState.value = RegistrationUiState.Loading
            try {
                // 1. Authenticate with Firebase if idToken is available
                if (idToken != null) {
                    val credential = GoogleAuthProvider.getCredential(idToken, null)
                    FirebaseAuth.getInstance().signInWithCredential(credential).await()
                    Log.d("RegistrationVM", "Firebase Auth successful")
                }

                // 2. Check if user already exists in cloud/database
                val existingUser = userRepository.findUserByEmail(email)
                
                if (existingUser != null) {
                    Log.d("RegistrationVM", "Existing user found. Signing in.")
                    // Restore existing account locally
                    userRepository.restoreExistingUser(existingUser)
                    _uiState.value = RegistrationUiState.Success(email)
                } else {
                    Log.d("RegistrationVM", "No existing user. Creating new account.")
                    // 3. Generate new secure identity assets using ECC
                    val (publicKey, privateKey) = withContext(Dispatchers.Default) {
                        val keyPair = CryptoUtils.generateECCKeyPair()
                        CryptoUtils.keyToString(keyPair.public) to CryptoUtils.keyToString(keyPair.private)
                    }
                    val code = CryptoUtils.generate6DigitCode()

                    // 4. Persist new user
                    userRepository.registerUser(
                        name = name,
                        email = email,
                        id = code,
                        publicKey = publicKey,
                        privateKey = privateKey
                    )
                    _uiState.value = RegistrationUiState.Success(email)
                }

            } catch (e: Exception) {
                Log.e("RegistrationVM", "Authentication failed", e)
                _uiState.value = RegistrationUiState.Error(e.message ?: "Failed to authenticate")
            }
        }
    }
    
    fun resetToIdle() {
        _uiState.value = RegistrationUiState.Idle
    }
}

sealed class RegistrationUiState {
    object Idle : RegistrationUiState()
    object Loading : RegistrationUiState()
    data class Success(val email: String) : RegistrationUiState()
    data class Error(val message: String) : RegistrationUiState()
}
