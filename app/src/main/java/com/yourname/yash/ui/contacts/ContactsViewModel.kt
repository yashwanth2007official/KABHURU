package com.yourname.yash.ui.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.yourname.yash.data.local.entities.ContactLocal
import com.yourname.yash.data.repository.ContactRepository
import com.yourname.yash.data.repository.UserRepository
import com.yourname.yash.data.repository.MessageRepository
import com.yourname.yash.ui.theme.ThemeMode
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class ContactsViewModel(
    private val contactRepository: ContactRepository,
    private val userRepository: UserRepository,
    private val messageRepository: MessageRepository
) : ViewModel() {

    val contacts = contactRepository.allContactsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val currentUser = userRepository.userFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null
    )

    val isMeshMode = userRepository.isMeshMode
    val isPrivacyMode = userRepository.isPrivacyMode
    
    val themeMode: StateFlow<ThemeMode> = userRepository.themeModeFlow
        .map { modeString ->
            try {
                ThemeMode.valueOf(modeString)
            } catch (e: Exception) {
                ThemeMode.SYSTEM
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ThemeMode.SYSTEM)

    private val _addContactState = MutableStateFlow<AddContactState>(AddContactState.Idle)
    val addContactState: StateFlow<AddContactState> = _addContactState

    fun toggleMeshMode(enabled: Boolean) {
        userRepository.setMeshMode(enabled)
    }

    fun togglePrivacyMode(enabled: Boolean) {
        userRepository.setPrivacyMode(enabled)
        if (enabled) {
            // When enabling privacy mode, we start fresh for the session
            messageRepository.clearMemoryCache()
        }
    }

    fun updateProfilePicture(base64Image: String) {
        viewModelScope.launch {
            userRepository.updateProfilePicture(base64Image)
        }
    }

    fun updateName(newName: String) {
        viewModelScope.launch {
            userRepository.updateName(newName)
        }
    }
    
    fun setAppTheme(mode: ThemeMode) {
        userRepository.setThemeMode(mode.name)
    }

    fun clearAllChats() {
        viewModelScope.launch {
            messageRepository.deleteAllMessages()
        }
    }

    fun addContact(name: String, code: String) {
        if (code.length != 6) {
            _addContactState.value = AddContactState.Error("Invalid 6-digit code")
            return
        }

        viewModelScope.launch {
            _addContactState.value = AddContactState.Loading
            val result = contactRepository.addContactByCode(name, code)
            if (result.isSuccess) {
                _addContactState.value = AddContactState.Success
            } else {
                _addContactState.value = AddContactState.Error(result.exceptionOrNull()?.message ?: "Failed to add contact")
            }
        }
    }
    
    fun deleteContact(contact: ContactLocal) {
        viewModelScope.launch {
            val currentUserId = currentUser.value?.id ?: return@launch
            contactRepository.deleteContactById(contact.id)
            // Also delete associated chat history for cleanup
            messageRepository.deleteMessagesWithOtherUser(currentUserId, contact.id)
        }
    }

    fun resetAddContactState() {
        _addContactState.value = AddContactState.Idle
    }
}

sealed class AddContactState {
    object Idle : AddContactState()
    object Loading : AddContactState()
    object Success : AddContactState()
    data class Error(val message: String) : AddContactState()
}

class ContactsViewModelFactory(
    private val contactRepository: ContactRepository,
    private val userRepository: UserRepository,
    private val messageRepository: MessageRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ContactsViewModel::class.java)) {
            return ContactsViewModel(contactRepository, userRepository, messageRepository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
