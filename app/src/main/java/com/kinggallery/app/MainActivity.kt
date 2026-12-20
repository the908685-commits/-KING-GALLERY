package com.kinggallery.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.util.zip.ZipFile
import java.util.Locale

private val Forest = Color(0xFF071B16)
private val Panel = Color(0xFF102A22)
private val Emerald = Color(0xFF20C889)
private val Muted = Color(0xFF9CB8AC)

data class GalleryEntry(val file: File, val category: String) {
    val title: String get() = file.nameWithoutExtension
    val size: String get() = if (file.length() < 1024 * 1024) "${file.length() / 1024} KB" else String.format(Locale.US, "%.1f MB", file.length() / 1048576.0)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { KingGalleryApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KingGalleryApp() {
    val context = LocalContext.current
    val folder = remember { File(context.filesDir, "gallery").apply { mkdirs() } }
    var entries by remember { mutableStateOf(loadEntries(folder)) }
    var selected by remember { mutableStateOf("All") }
    var query by remember { mutableStateOf("") }
    var showSkinViewer by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    val categories = listOf("All", "Add-ons", "Worlds", "Resource Packs", "Behavior Packs", "Skins", "Maps", "Other")
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                val name = queryDisplayName(context, uri) ?: "Minecraft-${System.currentTimeMillis()}.mcpack"
                val safeName = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._ -]"), "_")
                val dest = File(folder, safeName).let { if (it.exists()) File(folder, "${System.currentTimeMillis()}_$safeName") else it }
                context.contentResolver.openInputStream(uri)?.use { input -> dest.outputStream().use { output -> input.copyTo(output) } }
                entries = loadEntries(folder)
                notice = "Imported: ${dest.name}"
            } catch (e: Exception) { notice = "Import failed: ${e.message ?: "unknown error"}" }
        }
    }
    val filtered = entries.filter {
        (selected == "All" || it.category == selected) &&
            it.title.contains(query, ignoreCase = true)
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Emerald, secondary = Emerald, background = Forest, surface = Panel,
        onPrimary = Forest, onBackground = Color.White, onSurface = Color.White
    )) {
        Scaffold(
            containerColor = Forest,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("KING GALLERY", fontWeight = FontWeight.Black)
                            Text("MINECRAFT BEDROCK LIBRARY  •  OFFLINE", style = MaterialTheme.typography.labelSmall, color = Muted)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Forest)
                )
            },
            floatingActionButton = {
                FloatingActionButton(onClick = { picker.launch(arrayOf("*/*")) }, containerColor = Emerald, contentColor = Forest) {
                    Icon(Icons.Default.Add, contentDescription = "Import files")
                }
            }
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("FILES", entries.size.toString(), Modifier.weight(1f))
                    StatCard("STORAGE", formatBytes(entries.sumOf { it.file.length() }), Modifier.weight(1f))
                    StatCard("MODE", "OFFLINE", Modifier.weight(1f))
                }
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search your gallery…", color = Muted) },
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) },
                    singleLine = true, shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Emerald, unfocusedBorderColor = Panel,
                        focusedContainerColor = Panel, unfocusedContainerColor = Panel
                    )
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    TextButton(onClick = { showSkinViewer = true }) { Text("3D SKIN VIEWER") }
                    TextButton(onClick = { picker.launch(arrayOf("image/png")) }) { Text("IMPORT SKIN PNG") }
                }
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(categories) { cat ->
                        FilterChip(selected = selected == cat, onClick = { selected = cat }, label = { Text(cat) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (notice.isNotBlank()) {
                    Text(notice, color = Emerald, style = MaterialTheme.typography.bodySmall)
                }
                if (filtered.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.FolderOpen, null, tint = Emerald, modifier = Modifier.size(54.dp))
                            Spacer(Modifier.height(10.dp))
                            Text(if (entries.isEmpty()) "Your gallery is empty" else "No matching files", fontWeight = FontWeight.Bold)
                            Text("Tap + to import .mcaddon, .mcpack, .mcworld or PNG", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 90.dp)) {
                        items(filtered, key = { it.file.absolutePath }) { item ->
                            GalleryCard(item, context.cacheDir,
                                onOpen = { openInMinecraft(context, item.file) { notice = it } },
                                onDelete = {
                                    item.file.delete()
                                    entries = loadEntries(folder)
                                    notice = "File deleted"
                                })
                        }
                    }
                }
            }
        }
        if (showSkinViewer) {
            AlertDialog(
                onDismissRequest = { showSkinViewer = false },
                title = { Text("3D Skin Viewer") },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Skin preview workspace", color = Emerald, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        Box(Modifier.fillMaxWidth().height(180.dp).background(Panel, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                            Text("3D PLAYER PREVIEW", color = Muted, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Import a Minecraft PNG skin to preview it here. Full textured 3D model controls are being added.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = { TextButton(onClick = { showSkinViewer = false }) { Text("CLOSE") } }
            )
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.background(Panel, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
        Text(value, color = Emerald, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun GalleryCard(item: GalleryEntry, cacheDir: File, onOpen: () -> Unit, onDelete: () -> Unit) {
    val thumbnail = remember(item.file.absolutePath, item.file.lastModified()) {
        thumbnailFor(item.file, cacheDir)
    }
    val bitmap = remember(thumbnail?.absolutePath, thumbnail?.lastModified()) {
        thumbnail?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
    }
    Row(
        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(58.dp).background(Forest, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(bitmap = bitmap, contentDescription = "${item.title} preview",
                    modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            } else {
                Text(when (item.category) { "Skins" -> "👤"; "Worlds" -> "🌍"; "Add-ons" -> "🧩"; else -> "📦" },
                    style = MaterialTheme.typography.headlineSmall)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, fontWeight = FontWeight.Bold, maxLines = 1)
            Text("${item.category}  •  ${item.size}", color = Muted, style = MaterialTheme.typography.bodySmall)
            if (thumbnail != null) Text("PREVIEW", color = Emerald, style = MaterialTheme.typography.labelSmall)
        }
        IconButton(onClick = onOpen) { Icon(Icons.Default.FolderOpen, "Open in Minecraft", tint = Emerald) }
        IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Delete", tint = Muted) }
    }
}

private fun thumbnailFor(file: File, cacheDir: File): File? {
    if (!file.exists()) return null
    if (file.extension.equals("png", ignoreCase = true)) return file
    val preferred = when (file.extension.lowercase(Locale.ROOT)) {
        "mcworld" -> listOf("world_icon.png", "icon.png", "pack_icon.png")
        "mcaddon", "mcpack", "zip" -> listOf("pack_icon.png", "icon.png", "world_icon.png")
        else -> return null
    }
    val thumbDir = File(cacheDir, "king_gallery_thumbnails").apply { mkdirs() }
    val cached = File(thumbDir, "${file.name.hashCode()}_${file.lastModified()}.png")
    if (cached.exists() && cached.length() > 0) return cached
    return try {
        ZipFile(file).use { zip ->
            val candidates = zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.substringAfterLast('/').lowercase(Locale.ROOT) in preferred }
                .sortedBy { entry ->
                    preferred.indexOf(entry.name.substringAfterLast('/').lowercase(Locale.ROOT))
                }
            val entry = candidates.firstOrNull() ?: return@use null
            zip.getInputStream(entry).use { input ->
                cached.outputStream().use { output -> input.copyTo(output) }
            }
            if (cached.exists() && cached.length() > 0) cached else null
        }
    } catch (_: Exception) { null }
}

private fun loadEntries(folder: File): List<GalleryEntry> =
    folder.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }?.map {
        GalleryEntry(it, categoryFor(it.name))
    } ?: emptyList()

private fun categoryFor(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
    "mcaddon" -> "Add-ons"
    "mcworld" -> "Worlds"
    "mcpack" -> "Resource Packs"
    "png" -> "Skins"
    "zip" -> "Other"
    else -> "Other"
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) return cursor.getString(0)
    }
    return uri.lastPathSegment
}

private fun openInMinecraft(context: android.content.Context, file: File, report: (String) -> Unit) {
    try {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".provider", file)
        val mime = when (file.extension.lowercase(Locale.ROOT)) {
            "mcaddon" -> "application/x-minecraft-addon"
            "mcpack" -> "application/x-minecraft-pack"
            "mcworld" -> "application/x-minecraft-world"
            "png" -> "image/png"
            "zip" -> "application/zip"
            else -> "*/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open with Minecraft"))
    } catch (e: Exception) {
        report("Could not open this file. Check Minecraft is installed and supports this file type.")
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
    bytes >= 1024L -> "${bytes / 1024} KB"
    else -> "$bytes B"
}
