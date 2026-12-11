package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.LocalFileItem
import com.example.ui.EasyPrintViewModel
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintIconBadge
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.theme.StatusRed
import java.io.File

@Composable
fun FileManagerScreen(
    viewModel: EasyPrintViewModel,
    currentFolder: File,
    files: List<LocalFileItem>,
    onPrintFile: (File) -> Unit
) {
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<LocalFileItem?>(null) }

    val importDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importFileToCurrentFolder(it) }
    }
    val importImgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { viewModel.importFileToCurrentFolder(it) }
    }

    val isAtRoot = currentFolder.absolutePath == viewModel.repository.workspaceRoot.absolutePath
    val displayPath = "EasyPrint/" + currentFolder.relativeTo(viewModel.repository.workspaceRoot).path

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("file_manager_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            EasyPrintCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isAtRoot) {
                            IconButton(onClick = { viewModel.navigateUpFolder() }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Parent folder")
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Local Document Workspace", style = MaterialTheme.typography.titleMedium)
                            Text(
                                displayPath,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { showNewFolderDialog = true }) {
                            Icon(Icons.Rounded.CreateNewFolder, contentDescription = "Create folder")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EasyPrintPrimaryButton(
                            text = "Import PDF",
                            icon = Icons.Rounded.UploadFile,
                            onClick = { importDocLauncher.launch(arrayOf("application/pdf")) },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                importImgLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import Photo")
                        }
                    }
                }
            }
        }

        if (files.isEmpty()) {
            item {
                EasyPrintCard(contentPadding = PaddingValues(24.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("This folder is empty", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Import PDFs/photos or save scanned and converted documents here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(files, key = { it.path }) { item ->
                val icon = when {
                    item.isDirectory -> Icons.Rounded.Folder
                    item.mimeType == "application/pdf" -> Icons.Rounded.PictureAsPdf
                    item.mimeType.startsWith("image/") -> Icons.Rounded.Image
                    else -> Icons.Rounded.Description
                }
                EasyPrintCard(
                    onClick = {
                        val f = File(item.path)
                        if (item.isDirectory) viewModel.openFolder(f) else onPrintFile(f)
                    },
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EasyPrintIconBadge(icon = icon, contentDescription = item.name, size = 44.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                item.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (item.isDirectory) "${item.childCount} item(s)" else viewModel.formatBytes(item.sizeBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!item.isDirectory) {
                            IconButton(onClick = { onPrintFile(File(item.path)) }) {
                                Icon(Icons.Rounded.Print, contentDescription = "Print file", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { viewModel.shareFile(File(item.path)) }) {
                                Icon(Icons.Rounded.Share, contentDescription = "Share file")
                            }
                        }
                        IconButton(onClick = { renameTarget = item }) {
                            Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = "Rename")
                        }
                        IconButton(onClick = { viewModel.deleteFile(File(item.path)) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = StatusRed)
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Create New Folder") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                EasyPrintPrimaryButton(
                    text = "Create",
                    enabled = folderName.isNotBlank(),
                    onClick = {
                        viewModel.createFolder(folderName)
                        showNewFolderDialog = false
                    }
                )
            },
            dismissButton = { TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") } }
        )
    }

    renameTarget?.let { target ->
        var newName by remember(target) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Item") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                EasyPrintPrimaryButton(
                    text = "Rename",
                    enabled = newName.isNotBlank(),
                    onClick = {
                        viewModel.renameFile(File(target.path), newName)
                        renameTarget = null
                    }
                )
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }
}
