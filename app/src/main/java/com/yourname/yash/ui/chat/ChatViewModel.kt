package com.yourname.yash.ui.chat

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.yourname.yash.data.repository.MessageRepository
import com.yourname.yash.data.repository.UserRepository
import com.yourname.yash.data.local.entities.MessageLocal
import com.yourname.yash.data.local.entities.UserLocal
import com.yourname.yash.data.local.entities.MessageType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val contactId: String,
    private val messageRepository: MessageRepository,
    private val userRepository: UserRepository
) : ViewModel() {

    private val _currentUser = MutableStateFlow<UserLocal?>(null)
    val currentUser: StateFlow<UserLocal?> = _currentUser

    val isMeshMode = userRepository.isMeshMode
    val isPrivacyMode = userRepository.isPrivacyMode

    val messages: StateFlow<List<MessageLocal>> = combine(
        _currentUser,
        isPrivacyMode
    ) { user, privacy ->
        user to privacy
    }.flatMapLatest { (user, privacy) ->
        if (user != null) {
            messageRepository.getChatFlow(user.id, contactId, privacy)
        } else {
            flowOf(emptyList())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Voice Recording State
    private var mediaRecorder: MediaRecorder? = null
    private var audioFile: File? = null
    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording

    init {
        viewModelScope.launch {
            userRepository.userFlow.collect { user ->
                _currentUser.value = user
            }
        }
    }

    fun sendMessage(content: String, receiverPublicKey: String) {
        val user = _currentUser.value ?: return
        viewModelScope.launch {
            messageRepository.sendMessage(
                senderId = user.id,
                receiverId = contactId,
                content = content,
                receiverPublicKeyString = receiverPublicKey,
                isMesh = isMeshMode.value,
                isPrivacyMode = isPrivacyMode.value
            )
        }
    }

    fun sendMediaFile(file: File, type: MessageType, receiverPublicKey: String) {
        val user = _currentUser.value ?: return
        
        // Verify Authentication
        if (FirebaseAuth.getInstance().currentUser == null) {
            Log.e("ChatViewModel", "Cannot send media: User not signed in")
            return
        }

        Log.d("ChatViewModel", "Attempting to send media: ${file.absolutePath}, type: $type")
        viewModelScope.launch {
            messageRepository.sendMediaFile(
                file = file,
                senderId = user.id,
                receiverId = contactId,
                type = type,
                receiverPublicKeyString = receiverPublicKey,
                isPrivacyMode = isPrivacyMode.value
            )
        }
    }

    fun startRecording(context: Context) {
        try {
            audioFile = File(context.cacheDir, "VOICE_${System.currentTimeMillis()}.mp4")
            
            mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(audioFile?.absolutePath)
                prepare()
                start()
            }
            _isRecording.value = true
        } catch (e: Exception) {
            Log.e("ChatViewModel", "Recording failed", e)
        }
    }

    fun stopRecording(receiverPublicKey: String) {
        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
            mediaRecorder = null
            _isRecording.value = false
            
            audioFile?.let { file ->
                if (file.exists() && file.length() > 0) {
                    Log.d("ChatViewModel", "Recording finished: ${file.absolutePath}")
                    sendMediaFile(file = file, type = MessageType.VOICE, receiverPublicKey = receiverPublicKey)
                }
            }
        } catch (e: Exception) {
            Log.e("ChatViewModel", "Stop recording failed", e)
        }
    }

    fun toggleMeshMode(enabled: Boolean) {
        userRepository.setMeshMode(enabled)
    }

    fun deleteAllMessages() {
        viewModelScope.launch {
            messageRepository.deleteAllMessages()
            messageRepository.clearMemoryCache()
        }
    }

    override fun onCleared() {
        super.onCleared()
        mediaRecorder?.release()
    }
}
