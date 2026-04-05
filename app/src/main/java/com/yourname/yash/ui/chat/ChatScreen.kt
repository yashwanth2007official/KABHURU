package com.yourname.yash.ui.chat

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.yourname.yash.data.local.AppDatabase
import com.yourname.yash.data.local.entities.MessageLocal
import com.yourname.yash.data.local.entities.MessageType
import com.yourname.yash.data.repository.MessageRepository
import com.yourname.yash.data.repository.UserRepository
import com.yourname.yash.util.CompressionUtils
import com.google.firebase.firestore.FirebaseFirestore
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.rememberPermissionState
import com.google.accompanist.permissions.isGranted
import com.yourname.yash.data.repository.ContactRepository
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
@Composable
fun ChatScreen(
    contactId: String,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val db = AppDatabase.getDatabase(context)
    val firestore = FirebaseFirestore.getInstance()
    
    val userRepository = remember { UserRepository.getInstance(db.userDao(), firestore) }
    val messageRepository = remember { MessageRepository.getInstance(db.messageDao(), firestore) }
    val contactRepository = remember { ContactRepository.getInstance(db.contactDao(), firestore) }
    
    val currentUser by userRepository.userFlow.collectAsState(initial = null)
    val coroutineScope = rememberCoroutineScope()
    
    val viewModel = remember(currentUser, contactId) { 
        ChatViewModel(contactId, messageRepository, userRepository) 
    }

    val messages by viewModel.messages.collectAsState()
    val isMeshMode by viewModel.isMeshMode.collectAsState()
    val isRecording by viewModel.isRecording.collectAsState()
    
    var contactName by remember { mutableStateOf("Connection") }
    var contactProfilePic by remember { mutableStateOf<String?>(null) }
    var contactPublicKey by remember { mutableStateOf("") }
    var showSettingsMenu by remember { mutableStateOf(false) }
    var showDeleteContactConfirm by remember { mutableStateOf(false) }

    // State for full-screen image viewer
    var fullscreenImageModel by remember { mutableStateOf<Any?>(null) }

    val recordPermissionState = rememberPermissionState(Manifest.permission.RECORD_AUDIO)

    LaunchedEffect(contactId) {
        db.contactDao().getAllContactsFlow().firstOrNull()?.find { it.id == contactId }?.let {
            contactName = it.name
            contactPublicKey = it.publicKey
            contactProfilePic = it.profilePicture
        }
    }

    var inputText by remember { mutableStateOf("") }
    var showAttachmentMenu by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            CompressionUtils.copyToCache(context, it, "IMG_")?.let { file ->
                viewModel.sendMediaFile(file, MessageType.IMAGE, contactPublicKey)
            }
        }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            CompressionUtils.copyToCache(context, it, "VID_")?.let { file ->
                viewModel.sendMediaFile(file, MessageType.VIDEO, contactPublicKey)
            }
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            CompressionUtils.copyToCache(context, it, "FILE_")?.let { file ->
                viewModel.sendMediaFile(file, MessageType.FILE, contactPublicKey)
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(color = MaterialTheme.colorScheme.background.copy(alpha = 0.8f), modifier = Modifier.statusBarsPadding()) {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val profileModel = remember(contactProfilePic) {
                                if (contactProfilePic != null) {
                                    try {
                                        Base64.decode(contactProfilePic, Base64.DEFAULT)
                                    } catch (e: Exception) { null }
                                } else { null }
                            }
                            if (profileModel != null) {
                                AsyncImage(
                                    model = profileModel,
                                    contentDescription = null,
                                    modifier = Modifier.size(36.dp).clip(CircleShape).border(1.dp, MaterialTheme.colorScheme.primary, CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Surface(modifier = Modifier.size(36.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                                    Icon(Icons.Default.Person, null, modifier = Modifier.padding(8.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(text = contactName.uppercase(), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black, letterSpacing = 2.sp))
                        }
                    },
                    navigationIcon = { IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) } },
                    actions = {
                        OutlinedButton(
                            onClick = { viewModel.toggleMeshMode(!isMeshMode) },
                            modifier = Modifier.padding(end = 8.dp),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            border = BorderStroke(1.dp, if (isMeshMode) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(if (isMeshMode) MaterialTheme.colorScheme.tertiary else Color.Gray))
                                Spacer(Modifier.width(8.dp))
                                Text(if (isMeshMode) "MESH" else "CLOUD", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        Box {
                            IconButton(onClick = { showSettingsMenu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Settings") }
                            DropdownMenu(expanded = showSettingsMenu, onDismissRequest = { showSettingsMenu = false }) {
                                DropdownMenuItem(text = { Text("Private Message") }, leadingIcon = { Icon(Icons.Default.Lock, null) }, onClick = { showSettingsMenu = false })
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("Delete All Chats", color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) }, onClick = { viewModel.deleteAllMessages(); showSettingsMenu = false })
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("Delete Contact", color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Default.PersonRemove, null, tint = MaterialTheme.colorScheme.error) }, onClick = { showDeleteContactConfirm = true; showSettingsMenu = false })
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                val reversedMessages = remember(messages) { messages.asReversed() }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    reverseLayout = true,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(reversedMessages, key = { it.messageId }) { message ->
                        PremiumMessageBubble(
                            message = message, 
                            isCurrentUser = message.senderId == currentUser?.id,
                            onImageClick = { model -> fullscreenImageModel = model }
                        )
                    }
                }

                // Input Panel
                Surface(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp).imePadding().fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.05f)),
                    shadowElevation = 20.dp
                ) {
                    Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            IconButton(onClick = { showAttachmentMenu = true }) {
                                Icon(Icons.Default.AttachFile, contentDescription = "Attach", tint = MaterialTheme.colorScheme.primary)
                            }
                            DropdownMenu(expanded = showAttachmentMenu, onDismissRequest = { showAttachmentMenu = false }) {
                                DropdownMenuItem(text = { Text("Photo") }, leadingIcon = { Icon(Icons.Default.Photo, null) }, onClick = { showAttachmentMenu = false; imagePicker.launch("image/*") })
                                DropdownMenuItem(text = { Text("Video") }, leadingIcon = { Icon(Icons.Default.Videocam, null) }, onClick = { showAttachmentMenu = false; videoPicker.launch("video/*") })
                                DropdownMenuItem(text = { Text("Document") }, leadingIcon = { Icon(Icons.Default.Description, null) }, onClick = { showAttachmentMenu = false; filePicker.launch("*/*") })
                            }
                        }

                        TextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text(if (isRecording) "Recording..." else "Encrypted message...", color = MaterialTheme.colorScheme.outline) },
                            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent)
                        )

                        FloatingActionButton(
                            onClick = { if (inputText.isNotBlank()) { viewModel.sendMessage(inputText, contactPublicKey); inputText = "" } },
                            modifier = Modifier.size(48.dp),
                            shape = RoundedCornerShape(16.dp),
                            containerColor = if (inputText.isNotBlank()) (if (isMeshMode) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primaryContainer) else Color.White.copy(alpha = 0.05f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            elevation = FloatingActionButtonDefaults.elevation(0.dp)
                        ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(20.dp)) }
                        
                        Spacer(Modifier.width(8.dp))

                        FloatingActionButton(
                            onClick = {
                                if (recordPermissionState.status.isGranted) {
                                    if (isRecording) viewModel.stopRecording(contactPublicKey)
                                    else viewModel.startRecording(context)
                                } else {
                                    recordPermissionState.launchPermissionRequest()
                                }
                            },
                            modifier = Modifier.size(48.dp),
                            shape = RoundedCornerShape(16.dp),
                            containerColor = if (isRecording) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer,
                            elevation = FloatingActionButtonDefaults.elevation(0.dp)
                        ) {
                            Icon(
                                if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = "Voice Record",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Full-screen image viewer overlay
            if (fullscreenImageModel != null) {
                FullScreenImageViewer(
                    model = fullscreenImageModel!!,
                    onDismiss = { fullscreenImageModel = null }
                )
            }
        }
    }

    if (showDeleteContactConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteContactConfirm = false },
            title = { Text("Delete Contact") },
            text = { Text("Are you sure you want to delete this contact and all its messages?") },
            confirmButton = {
                Button(
                    onClick = {
                        coroutineScope.launch {
                            contactRepository.deleteContactById(contactId)
                            messageRepository.deleteMessagesWithOtherUser(currentUser?.id ?: "", contactId)
                            showDeleteContactConfirm = false
                            onNavigateBack()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showDeleteContactConfirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun FullScreenImageViewer(model: Any, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            val state = rememberTransformableState { zoomChange, offsetChange, _ ->
                scale = (scale * zoomChange).coerceIn(1f, 5f)
                offset += offsetChange
            }

            AsyncImage(
                model = model,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
                    .transformable(state = state),
                contentScale = ContentScale.Fit
            )

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp)
                    .statusBarsPadding()
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
            }
        }
    }
    BackHandler { onDismiss() }
}

@Composable
fun PremiumMessageBubble(
    message: MessageLocal, 
    isCurrentUser: Boolean,
    onImageClick: (Any) -> Unit
) {
    val context = LocalContext.current
    val bubbleShape = if (isCurrentUser) RoundedCornerShape(24.dp, 24.dp, 4.dp, 24.dp) else RoundedCornerShape(24.dp, 24.dp, 24.dp, 4.dp)
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = if (isCurrentUser) Alignment.End else Alignment.Start) {
        Surface(
            modifier = Modifier.widthIn(max = 280.dp),
            shape = bubbleShape,
            color = if (isCurrentUser) (if (message.isMesh) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primaryContainer) else MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp),
            border = if (!isCurrentUser) BorderStroke(1.dp, Color.White.copy(alpha = 0.05f)) else null
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                when (message.type) {
                    MessageType.IMAGE -> {
                        val imageModel = remember(message.content, message.localFilePath) {
                            if (message.localFilePath != null && File(message.localFilePath).exists()) {
                                File(message.localFilePath)
                            } else if (message.content.startsWith("http")) {
                                message.content
                            } else {
                                try {
                                    Base64.decode(message.content, Base64.DEFAULT)
                                } catch (e: Exception) {
                                    message.content
                                }
                            }
                        }
                        AsyncImage(
                            model = imageModel,
                            contentDescription = "Image",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 350.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onImageClick(imageModel) },
                            contentScale = ContentScale.Fit
                        )
                    }
                    MessageType.VIDEO -> {
                        Box(modifier = Modifier.fillMaxWidth().height(200.dp).background(Color.Black, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.PlayCircle, contentDescription = "Video", tint = Color.White, modifier = Modifier.size(48.dp))
                        }
                    }
                    MessageType.FILE -> {
                        val extension = remember(message.localFilePath) {
                            message.localFilePath?.let { File(it).extension.uppercase() } ?: ""
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable {
                                message.localFilePath?.let { path ->
                                    try {
                                        val file = File(path)
                                        if (file.exists()) {
                                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
                                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                                setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "Open File"))
                                        } else {
                                            Toast.makeText(context, "File not found", Toast.LENGTH_SHORT).show()
                                        }
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Could not open file", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Default.Description, contentDescription = "File")
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (extension.isNotEmpty()) "$extension Document" else "Document",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    MessageType.VOICE -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Mic, contentDescription = "Voice")
                            Spacer(Modifier.width(8.dp))
                            Text("Voice Message", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Default.PlayArrow, null)
                        }
                    }
                    MessageType.LOCATION -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.LocationOn, contentDescription = "Location")
                            Spacer(Modifier.width(8.dp))
                            Text("Location Shared", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    else -> {
                        Text(text = message.content, style = MaterialTheme.typography.bodyLarge.copy(color = if (isCurrentUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface, lineHeight = 22.sp))
                    }
                }

                Row(modifier = Modifier.align(Alignment.End).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestamp)), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, color = (if (isCurrentUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.secondary).copy(alpha = 0.6f)))
                }
            }
        }
    }
}
