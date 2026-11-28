package com.audioread.app.ui.picker

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Shortcut
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.audioread.app.data.drive.DriveApi
import com.audioread.app.data.drive.DriveFile
import com.audioread.app.data.drive.OkHttpDriveApiClient
import kotlinx.coroutines.launch

private data class FolderCrumb(
    val id: String,
    val name: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveFolderPickerScreen(
    driveApi: DriveApi,
    canNavigateBack: Boolean,
    onNavigateBack: () -> Unit,
    onFolderSelected: (folderId: String, folderName: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = My Drive, 1 = Shared, 2 = Paste ID/URL
    val breadcrumbs = remember { mutableStateListOf<FolderCrumb>() }
    var items by remember { mutableStateOf<List<DriveFile>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    var pastedInput by remember { mutableStateOf("") }
    var isResolvingPaste by remember { mutableStateOf(false) }

    fun loadCurrentDirectory() {
        scope.launch {
            isLoading = true
            errorText = null
            try {
                val list = if (breadcrumbs.isEmpty()) {
                    if (selectedTab == 0) driveApi.listRootFolders()
                    else driveApi.listSharedWithMeFolders()
                } else {
                    driveApi.listChildren(breadcrumbs.last().id).filter { it.isFolder }
                }
                items = list
            } catch (e: Exception) {
                errorText = e.localizedMessage ?: "Failed to load Google Drive folders"
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(selectedTab, breadcrumbs.size) {
        if (selectedTab != 2) {
            loadCurrentDirectory()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Choose Audiobooks Folder") },
                navigationIcon = {
                    if (breadcrumbs.isNotEmpty() || canNavigateBack) {
                        IconButton(onClick = {
                            if (breadcrumbs.isNotEmpty()) {
                                breadcrumbs.removeAt(breadcrumbs.lastIndex)
                            } else {
                                onNavigateBack()
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                }
            )
        },
        bottomBar = {
            val currentFolder = breadcrumbs.lastOrNull()
            if (selectedTab != 2 && currentFolder != null) {
                Surface(tonalElevation = 4.dp) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Button(
                            onClick = { onFolderSelected(currentFolder.id, currentFolder.name) },
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Select \"${currentFolder.name}\"",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = {
                        selectedTab = 0
                        breadcrumbs.clear()
                    },
                    text = { Text("My Drive") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = {
                        selectedTab = 1
                        breadcrumbs.clear()
                    },
                    text = { Text("Shared") }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Link / ID") }
                )
            }

            if (selectedTab == 2) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Paste a Google Drive folder link or Folder ID",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Shortcuts (such as The Vault) and shared folder URLs work automatically.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = pastedInput,
                        onValueChange = { pastedInput = it },
                        label = { Text("Drive Folder URL or ID") },
                        placeholder = { Text("https://drive.google.com/drive/folders/...") },
                        leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!errorText.isNullOrBlank()) {
                        Text(
                            text = errorText!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Button(
                        onClick = {
                            val parsedId = OkHttpDriveApiClient.parseFolderIdFromInput(pastedInput)
                            if (parsedId == null) {
                                errorText = "Could not extract a valid Drive Folder ID from that input."
                                return@Button
                            }
                            scope.launch {
                                isResolvingPaste = true
                                errorText = null
                                try {
                                    val meta = driveApi.getFileMetadata(parsedId)
                                    val targetId = meta.effectiveId
                                    if (!meta.isFolder) {
                                        errorText = "That Drive item is not a folder (${meta.mimeType})."
                                    } else {
                                        // Open inside browser so user can drill into Audiobooks subfolder if needed
                                        selectedTab = 0
                                        breadcrumbs.clear()
                                        breadcrumbs.add(FolderCrumb(targetId, meta.name))
                                    }
                                } catch (e: Exception) {
                                    errorText = e.localizedMessage ?: "Failed to verify Drive folder"
                                } finally {
                                    isResolvingPaste = false
                                }
                            }
                        },
                        enabled = !isResolvingPaste && pastedInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        if (isResolvingPaste) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Text("Open Folder")
                        }
                    }
                }
            } else {
                // Breadcrumbs bar
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        TextButton(onClick = { breadcrumbs.clear() }) {
                            Text(if (selectedTab == 0) "My Drive" else "Shared with me")
                        }
                    }
                    itemsIndexed(breadcrumbs) { idx, crumb ->
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = {
                            while (breadcrumbs.size > idx + 1) {
                                breadcrumbs.removeAt(breadcrumbs.lastIndex)
                            }
                        }) {
                            Text(crumb.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                HorizontalDivider()

                when {
                    isLoading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    !errorText.isNullOrBlank() -> {
                        Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(errorText!!, color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { loadCurrentDirectory() }) {
                                Text("Retry")
                            }
                        }
                    }
                    items.isEmpty() -> {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(
                                "No subfolders found here. If this is your Audiobooks folder, tap Select below.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    else -> {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(items, key = { it.id }) { folder ->
                                ListItem(
                                    headlineContent = {
                                        Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    },
                                    supportingContent = if (folder.isShortcut) {
                                        { Text("Drive Shortcut") }
                                    } else null,
                                    leadingContent = {
                                        Icon(
                                            imageVector = when {
                                                folder.isShortcut -> Icons.AutoMirrored.Rounded.Shortcut
                                                selectedTab == 1 -> Icons.Rounded.FolderShared
                                                else -> Icons.Rounded.Folder
                                            },
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    trailingContent = {
                                        Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                                    },
                                    modifier = Modifier.clickable {
                                        breadcrumbs.add(
                                            FolderCrumb(
                                                id = folder.effectiveId,
                                                name = folder.name
                                            )
                                        )
                                    }
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}
