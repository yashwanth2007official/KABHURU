package com.yourname.yash.ui.contacts

import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.yourname.yash.data.local.AppDatabase
import com.yourname.yash.data.local.entities.ContactLocal
import com.yourname.yash.data.local.entities.UserLocal
import com.yourname.yash.data.repository.ContactRepository
import com.yourname.yash.data.repository.UserRepository
import com.yourname.yash.data.repository.MessageRepository
import com.yourname.yash.ui.theme.ThemeMode
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    onNavigateToChat: (String) -> Unit
) {
    val context = LocalContext.current
    val db = AppDatabase.getDatabase(context)
    val firestore = FirebaseFirestore.getInstance()
    val userRepository = remember { UserRepository.getInstance(db.userDao(), firestore) }
    val contactRepository = remember { ContactRepository.getInstance(db.contactDao(), firestore) }
    val messageRepository = remember { MessageRepository.getInstance(db.messageDao(), firestore) }

    val viewModel: ContactsViewModel = viewModel(
        factory = ContactsViewModelFactory(contactRepository, userRepository, messageRepository)
    )
    
    val contacts by viewModel.contacts.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    
    var showAddContactDialog by remember { mutableStateOf(false) }
    var contactName by remember { mutableStateOf("") }
    var contactCode by remember { mutableStateOf("") }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showIdentityDialog by remember { mutableStateOf(false) }

    val themeMode by viewModel.themeMode.collectAsState()

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            scope.launch {
                val inputStream = context.contentResolver.openInputStream(it)
                val bytes = inputStream?.readBytes() ?: return@launch
                val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                viewModel.updateProfilePicture(base64)
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(300.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                drawerContentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(MaterialTheme.colorScheme.primaryContainer, Color.Transparent)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val user = currentUser
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(modifier = Modifier.size(100.dp).clickable { imagePicker.launch("image/*") }) {
                            val profileModel = remember(user?.profilePicture) {
                                val pic = user?.profilePicture
                                if (pic != null) {
                                    try {
                                        Base64.decode(pic, Base64.DEFAULT)
                                    } catch (_: Exception) { null }
                                } else {
                                    null
                                }
                            }
                            if (profileModel != null) {
                                AsyncImage(
                                    model = profileModel,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize().clip(CircleShape).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Surface(
                                    modifier = Modifier.fillMaxSize(),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                                ) {
                                    Icon(Icons.Default.Person, null, modifier = Modifier.padding(24.dp), tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                            Surface(
                                modifier = Modifier.align(Alignment.BottomEnd).size(32.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                tonalElevation = 4.dp
                            ) {
                                Icon(Icons.Default.CameraAlt, null, modifier = Modifier.padding(6.dp), tint = Color.White)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(user?.name ?: "User", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        Text("ID: ${user?.id ?: ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.QrCode, null) },
                    label = { Text("My Identity") },
                    selected = false,
                    onClick = { 
                        scope.launch { drawerState.close() }
                        showIdentityDialog = true 
                    }
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Settings, null) },
                    label = { Text("Settings") },
                    selected = false,
                    onClick = { 
                        scope.launch { drawerState.close() }
                        showSettingsDialog = true 
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Info, null) },
                    label = { Text("About Kabhuru") },
                    selected = false,
                    onClick = { }
                )
            }
        }
    ) {
        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text("KABHURU", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black, letterSpacing = 4.sp)) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Menu")
                        }
                    },
                    actions = {
                        IconButton(onClick = { showAddContactDialog = true }) {
                            Icon(Icons.Default.PersonAdd, contentDescription = "Add Contact")
                        }
                    }
                )
            }
        ) { padding ->
            if (contacts.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Forum, null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.outline)
                        Spacer(Modifier.height(16.dp))
                        Text("No conversations yet", color = MaterialTheme.colorScheme.outline)
                        Button(onClick = { showAddContactDialog = true }, modifier = Modifier.padding(top = 16.dp)) {
                            Text("Find Someone")
                        }
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                    items(contacts) { contact ->
                        ContactItem(contact = contact, onClick = { onNavigateToChat(contact.id) })
                    }
                }
            }
        }
    }

    if (showAddContactDialog) {
        AlertDialog(
            onDismissRequest = { showAddContactDialog = false },
            title = { Text("Add New Connection") },
            text = {
                Column {
                    Text("Enter the 6-digit identity code and name of the person you want to connect with.")
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedTextField(
                        value = contactName,
                        onValueChange = { contactName = it },
                        label = { Text("Contact Name (Optional)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = contactCode,
                        onValueChange = { if (it.length <= 6) contactCode = it },
                        label = { Text("6-Digit Code") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val nameToSend = contactName.ifBlank { "Contact $contactCode" }
                        if (contactCode.length == 6) {
                            viewModel.addContact(nameToSend, contactCode)
                            showAddContactDialog = false
                            contactCode = ""
                            contactName = ""
                        }
                    },
                    enabled = contactCode.length == 6
                ) { Text("Add Connection") }
            },
            dismissButton = {
                TextButton(onClick = { showAddContactDialog = false }) { Text("Cancel") }
            }
        )
    }

    val userForId = currentUser
    if (showIdentityDialog && userForId != null) {
        AlertDialog(
            onDismissRequest = { showIdentityDialog = false },
            title = { Text("Your Identity Code") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text("Share this 6-digit code with people you trust to connect with them.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )
                    Surface(
                        modifier = Modifier.wrapContentSize().padding(16.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = userForId.id,
                            style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 8.sp),
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                    Text("Your User ID: ${userForId.id}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { showIdentityDialog = false }) { Text("Close") }
            }
        )
    }
    
    if (showSettingsDialog) {
        SettingsDialog(
            viewModel = viewModel,
            currentUser = currentUser,
            themeMode = themeMode,
            onUpdateProfilePicture = { imagePicker.launch("image/*") },
            onDismissRequest = { showSettingsDialog = false }
        )
    }
}

@Composable
fun ContactItem(contact: ContactLocal, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(contact.name, fontWeight = FontWeight.Bold) },
        supportingContent = { Text("Tap to start chatting") },
        leadingContent = {
            val profileModel = remember(contact.profilePicture) {
                val pic = contact.profilePicture
                if (pic != null) {
                    try {
                        Base64.decode(pic, Base64.DEFAULT)
                    } catch (_: Exception) { null }
                } else {
                    null
                }
            }
            if (profileModel != null) {
                AsyncImage(
                    model = profileModel,
                    contentDescription = null,
                    modifier = Modifier.size(50.dp).clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
            } else {
                Surface(
                    modifier = Modifier.size(50.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(contact.name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
        },
        trailingContent = { Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.outline) }
    )
}

@Composable
fun SettingsDialog(
    viewModel: ContactsViewModel,
    currentUser: UserLocal?, 
    themeMode: ThemeMode,
    onUpdateProfilePicture: () -> Unit,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    var nameInput by remember { mutableStateOf(currentUser?.name ?: "") }
    
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Settings") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text("Profile", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(64.dp).clickable { onUpdateProfilePicture() }) {
                        val user = currentUser
                        val profileModel = remember(user?.profilePicture) {
                            val pic = user?.profilePicture
                            if (pic != null) {
                                try {
                                    Base64.decode(pic, Base64.DEFAULT)
                                } catch (_: Exception) { null }
                            } else {
                                null
                            }
                        }
                        if (profileModel != null) {
                            AsyncImage(
                                model = profileModel,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Surface(modifier = Modifier.fillMaxSize(), shape = CircleShape, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)) {
                                Icon(Icons.Default.Person, null, modifier = Modifier.padding(16.dp))
                            }
                        }
                        Icon(Icons.Default.Edit, null, modifier = Modifier.align(Alignment.BottomEnd).size(20.dp).background(MaterialTheme.colorScheme.primary, CircleShape).padding(4.dp), tint = Color.White)
                    }
                    Spacer(Modifier.width(16.dp))
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Your Name") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                
                Button(
                    onClick = {
                        if (nameInput.isNotBlank()) {
                            viewModel.updateName(nameInput)
                            Toast.makeText(context, "Name updated", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = nameInput.isNotBlank() && nameInput != (currentUser?.name ?: ""),
                    modifier = Modifier.padding(top = 8.dp).align(Alignment.End)
                ) {
                    Text("Update Name")
                }
                
                HorizontalDivider(Modifier.padding(vertical = 16.dp))

                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                
                ThemeMode.entries.forEach { mode ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setAppTheme(mode) }
                            .padding(vertical = 4.dp)
                    ) {
                        RadioButton(
                            selected = mode == themeMode,
                            onClick = { viewModel.setAppTheme(mode) }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when(mode) {
                                ThemeMode.LIGHT -> "Light Mode"
                                ThemeMode.DARK -> "Dark Mode"
                                ThemeMode.SYSTEM -> "System Default"
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) { Text("Close") }
        }
    )
}
