package com.kinggallery.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID

private val Forest = Color(0xFF071B16)
private val Panel = Color(0xFF102A22)
private val Emerald = Color(0xFF20C889)
private val Muted = Color(0xFF9CB8AC)

data class GalleryEntry(val file: File, val category: String) {
    val title: String get() = file.nameWithoutExtension
    val size: String get() = formatBytes(file.length())
    val extension: String get() = file.extension.uppercase(Locale.ROOT)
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
    val coversDir = remember { File(context.filesDir, "covers").apply { mkdirs() } }
    val prefs = remember { context.getSharedPreferences("king_gallery", 0) }
    var entries by remember { mutableStateOf(loadEntries(folder)) }
    var selected by remember { mutableStateOf("All") }
    var query by remember { mutableStateOf("") }
    var favoritesOnly by remember { mutableStateOf(false) }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()) }
    var sortNewest by remember { mutableStateOf(true) }
    var gridMode by remember { mutableStateOf(true) }
    var detail by remember { mutableStateOf<GalleryEntry?>(null) }
    var renameTarget by remember { mutableStateOf<GalleryEntry?>(null) }
    var renameText by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var previewRevision by remember { mutableIntStateOf(0) }
    var coverTarget by remember { mutableStateOf<GalleryEntry?>(null) }
    var skinViewer by remember { mutableStateOf<GalleryEntry?>(null) }
    var skinEditorTarget by remember { mutableStateOf<File?>(null) }
    var showNewSkinEditor by remember { mutableStateOf(false) }
    var driveTreeUri by remember { mutableStateOf(prefs.getString("drive_tree_uri", null)?.let(Uri::parse)) }
    var showDriveUpload by remember { mutableStateOf(false) }
    var uploadTarget by remember { mutableStateOf<GalleryEntry?>(null) }
    var uploadTitle by remember { mutableStateOf("") }
    var uploadDescription by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val driveFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            driveTreeUri = uri
            prefs.edit().putString("drive_tree_uri", uri.toString()).apply()
            notice = "Drive folder connected. Tap SYNC DRIVE."
        } catch (_: Exception) { notice = "Could not save folder permission" }
    }
    val categories = listOf("All", "Add-ons", "World Templates", "Worlds", "Resource Packs", "Behavior Packs", "Skins", "Maps", "Textures", "Other")

    fun toggleFavorite(item: GalleryEntry) {
        val key = item.file.name
        favorites = if (key in favorites) favorites - key else favorites + key
        prefs.edit().putStringSet("favorites", favorites).apply()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        var imported = 0
        var skipped = 0
        var importedBytes = 0L
        val maxFileBytes = 536870912L
        val maxBatchBytes = 1073741824L
        uris.forEach { uri ->
            var temporary: File? = null
            try {
                val displayName = queryDisplayName(context, uri).orEmpty()
                val safeName = displayName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._ -]"), "_").trim()
                if (safeName.isBlank() || !isAllowedGalleryFile(safeName)) error("Unsupported file type")
                val base = File(folder, safeName)
                var destination = base
                var suffix = 2
                while (destination.exists()) {
                    destination = File(folder, base.nameWithoutExtension + " (" + suffix + ")." + base.extension)
                    suffix++
                }
                temporary = File(folder, ".import-" + UUID.randomUUID().toString() + ".part")
                val input = context.contentResolver.openInputStream(uri) ?: error("Cannot read selected file")
                var copied = 0L
                input.use { source ->
                    temporary!!.outputStream().buffered().use { output ->
                        val buffer = ByteArray(32768)
                        while (true) {
                            val read = source.read(buffer)
                            if (read < 0) break
                            copied += read
                            if (copied > maxFileBytes) error("File exceeds 512 MB limit")
                            if (importedBytes + copied > maxBatchBytes) error("Selection exceeds 1 GB import limit")
                            output.write(buffer, 0, read)
                        }
                    }
                }
                if (copied == 0L) error("Empty file")
                if (!temporary!!.renameTo(destination)) error("Could not save imported file")
                importedBytes += copied
                imported++
            } catch (_: Exception) {
                temporary?.delete()
                skipped++
            }
        }
        entries = loadEntries(folder)
        notice = "Imported " + imported + " • Skipped " + skipped + " • " + formatBytes(importedBytes)
    }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = coverTarget
        if (uri != null && target != null) {
            try {
                val destination = File(coversDir, target.file.name.hashCode().toString() + ".cover")
                val input = context.contentResolver.openInputStream(uri) ?: error("Cannot read image")
                input.use { source -> destination.outputStream().use { output -> source.copyTo(output) } }
                previewRevision++
                notice = "Custom cover saved"
            } catch (_: Exception) { notice = "Could not save custom cover" }
        }
        coverTarget = null
    }

    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            try {
                val output = context.contentResolver.openOutputStream(uri) ?: error("Cannot write backup")
                output.use { raw ->
                    ZipOutputStream(raw.buffered()).use { zip ->
                        var fileCount = 0
                        folder.listFiles()?.filter { it.isFile }?.forEach { file ->
                            zip.putNextEntry(java.util.zip.ZipEntry("packs/" + file.name))
                            file.inputStream().buffered().use { it.copyTo(zip) }
                            zip.closeEntry()
                            fileCount++
                        }
                        coversDir.listFiles()?.filter { it.isFile }?.forEach { file ->
                            zip.putNextEntry(java.util.zip.ZipEntry("covers/" + file.name))
                            file.inputStream().buffered().use { it.copyTo(zip) }
                            zip.closeEntry()
                            fileCount++
                        }
                        val favs = JSONArray().apply { favorites.sorted().forEach { put(it) } }
                        val metadata = JSONObject()
                            .put("app", "KING GALLERY")
                            .put("format_version", 1)
                            .put("created_at", System.currentTimeMillis())
                            .put("file_count", fileCount)
                            .put("favorites", favs)
                        zip.putNextEntry(java.util.zip.ZipEntry("metadata/backup.json"))
                        zip.write(metadata.toString(2).toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                    }
                }
                notice = "Backup exported successfully"
            } catch (_: Exception) { notice = "Backup failed" }
        }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            var count = 0
            var totalBytes = 0L
            var entryCount = 0
            var restoredFavoriteNames = emptySet<String>()
            val restoredNameMap = mutableMapOf<String, String>()
            val restoredFiles = mutableListOf<File>()
            try {
                val input = context.contentResolver.openInputStream(uri) ?: error("Cannot read backup")
                input.use { raw ->
                    ZipInputStream(raw.buffered()).use { zip ->
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            entryCount++
                            if (entryCount > 5000) error("Backup contains too many files")
                            if (!entry.isDirectory && entry.name == "metadata/backup.json") {
                                val metadataBytes = java.io.ByteArrayOutputStream()
                                val buffer = ByteArray(4096)
                                while (true) {
                                    val read = zip.read(buffer)
                                    if (read <= 0) break
                                    if (metadataBytes.size() + read > 65536) error("Backup metadata is too large")
                                    metadataBytes.write(buffer, 0, read)
                                }
                                val metadata = JSONObject(metadataBytes.toString("UTF-8"))
                                val savedFavorites = metadata.optJSONArray("favorites") ?: JSONArray()
                                restoredFavoriteNames = (0 until savedFavorites.length())
                                    .mapNotNull { savedFavorites.optString(it).takeIf { name -> name.isNotBlank() } }
                                    .toSet()
                            } else {
                                val isCover = entry.name.startsWith("covers/")
                                val isPack = entry.name.startsWith("packs/") || (!entry.name.contains("/") && !entry.name.startsWith("metadata/"))
                                val name = entry.name.substringAfterLast("/")
                                val allowed = if (isCover) name.endsWith(".cover") else isAllowedGalleryFile(name)
                                if (!entry.isDirectory && name.isNotBlank() && name != "." && name != ".." &&
                                    !name.startsWith(".") && (isCover || isPack) && allowed) {
                                    val destinationFolder = if (isCover) coversDir else folder
                                    val target = File(destinationFolder, name)
                                    if (target.canonicalFile.parentFile == destinationFolder.canonicalFile) {
                                        val destination = if (target.exists()) {
                                            File(destinationFolder, System.currentTimeMillis().toString() + "_" + name)
                                        } else target
                                        restoredFiles.add(destination)
                                        destination.outputStream().buffered().use { output ->
                                            val dataBuffer = ByteArray(8192)
                                            while (true) {
                                                val read = zip.read(dataBuffer)
                                                if (read <= 0) break
                                                totalBytes += read
                                                if (totalBytes > 536870912L) error("Backup is larger than 512 MB")
                                                output.write(dataBuffer, 0, read)
                                            }
                                        }
                                        if (!isCover) restoredNameMap[name] = destination.name
                                        count++
                                    }
                                }
                            }
                            zip.closeEntry()
                        }
                    }
                }
                val restoredFavorites = restoredFavoriteNames.mapNotNull { restoredNameMap[it] }.toSet()
                if (restoredFavorites.isNotEmpty()) {
                    favorites = favorites + restoredFavorites
                    prefs.edit().putStringSet("favorites", favorites).apply()
                }
                entries = loadEntries(folder)
                notice = "Restored " + count + " file(s) • " + restoredFavorites.size + " favorite(s)"
            } catch (_: Exception) {
                restoredFiles.forEach { it.delete() }
                notice = "Restore failed: invalid or oversized backup • partial files removed"
            }
        }
    }
    val visible = entries.filter {
        (selected == "All" || it.category == selected) &&
        (!favoritesOnly || it.file.name in favorites) &&
        (it.title.contains(query, ignoreCase = true) || it.extension.contains(query, ignoreCase = true))
    }.let { list -> if (sortNewest) list.sortedByDescending { it.file.lastModified() } else list.sortedBy { it.title.lowercase(Locale.ROOT) } }

    MaterialTheme(colorScheme = darkColorScheme(primary = Emerald, secondary = Emerald, background = Forest, surface = Panel, onPrimary = Forest, onBackground = Color.White, onSurface = Color.White)) {
        Scaffold(
            containerColor = Forest,
            topBar = {
                TopAppBar(
                    title = { Column {
                        Text("KING GALLERY", fontWeight = FontWeight.Black)
                        Text("MINECRAFT BEDROCK LIBRARY • OFFLINE", style = MaterialTheme.typography.labelSmall, color = Muted)
                    } },
                    actions = {
                        IconButton(onClick = { favoritesOnly = !favoritesOnly }) {
                            Icon(if (favoritesOnly) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorites only", tint = Emerald)
                        }
                        IconButton(onClick = { sortNewest = !sortNewest }) { Icon(Icons.Default.Sort, "Change sorting", tint = Emerald) }
                        IconButton(onClick = { gridMode = !gridMode }) { Icon(Icons.Default.GridView, "Grid or list", tint = Emerald) }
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
                    StatCard("SHOWING", visible.size.toString(), Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = { backupPicker.launch("KING-GALLERY-backup.zip") }
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(5.dp))
                        Text("CLOUD / DRIVE BACKUP")
                    }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = { restorePicker.launch(arrayOf("application/zip", "application/octet-stream")) }
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(5.dp))
                        Text("DRIVE RESTORE")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = { driveFolderPicker.launch(driveTreeUri) }) {
                        Text(if (driveTreeUri == null) "CONNECT DRIVE FOLDER" else "CHANGE DRIVE FOLDER")
                    }
                    Button(modifier = Modifier.weight(1f), enabled = driveTreeUri != null, onClick = {
                        val tree = driveTreeUri
                        if (tree != null) scope.launch {
                            notice = "Scanning Drive folder…"
                            val result = withContext(Dispatchers.IO) { syncDriveFolder(context, tree, folder) }
                            entries = loadEntries(folder)
                            notice = result
                        }
                    }) { Text("SCAN DRIVE") }
                }
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = driveTreeUri != null && entries.any { isAllowedGalleryFile(it.file.name) },
                    onClick = { uploadTarget = null; uploadTitle = ""; uploadDescription = ""; showDriveUpload = true }
                ) { Text("UPLOAD WITH OPTIONAL DETAILS") }
                Text(
                    if (driveTreeUri == null) "Select a folder in the Android file picker. If Google Drive is installed, choose its folder provider."
                    else "Scan downloads supported files. Upload is manual: choose a pack, optionally add a title and description, then confirm.",
                    color = Muted, style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search names or file types…", color = Muted) },
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) },
                    singleLine = true, shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Emerald, unfocusedBorderColor = Panel, focusedContainerColor = Panel, unfocusedContainerColor = Panel)
                )
                Spacer(Modifier.height(8.dp))
                Text("SORT: ${if (sortNewest) "Recently added" else "Name A–Z"}   •   ${if (favoritesOnly) "Favourites" else "All items"}", color = Muted, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(categories) { cat -> FilterChip(selected = selected == cat, onClick = { selected = cat }, label = { Text(cat) }) }
                }
                if (notice.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(notice, color = Emerald, style = MaterialTheme.typography.bodySmall)
                }
                if (visible.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.FolderOpen, null, tint = Emerald, modifier = Modifier.size(54.dp))
                            Spacer(Modifier.height(10.dp))
                            Text(if (entries.isEmpty()) "Your gallery is empty" else "No matching files", fontWeight = FontWeight.Bold)
                            Text("Import .mcaddon • .mcpack • .mcworld • .mctemplate • PNG", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    val drawCard: @Composable (GalleryEntry) -> Unit = { item ->
                        GalleryCard(item, context.cacheDir, item.file.name in favorites, previewRevision,
                            onDetails = { detail = item },
                            onOpen = { openInMinecraft(context, item.file) { notice = it } },
                            onFavorite = { toggleFavorite(item) },
                            onRename = { renameTarget = item; renameText = item.title },
                            onShare = { shareFile(context, item.file) },
                            onDelete = { item.file.delete(); entries = loadEntries(folder); notice = "Deleted" })
                    }
                    if (gridMode) {
                        LazyVerticalGrid(columns = GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp)) {
                            gridItems(visible, key = { it.file.absolutePath }) { drawCard(it) }
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp)) {
                            items(visible, key = { it.file.absolutePath }) { drawCard(it) }
                        }
                    }
                }
            }
        }

        if (showDriveUpload) {
            val uploadable = entries.filter { isAllowedGalleryFile(it.file.name) }
            AlertDialog(
                onDismissRequest = { showDriveUpload = false; uploadTarget = null },
                title = { Text("UPLOAD TO DRIVE", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 430.dp)) {
                        Text("Choose one add-on, world, or image to upload.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        LazyColumn(modifier = Modifier.heightIn(max = 170.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(uploadable, key = { it.file.absolutePath }) { item ->
                                Surface(
                                    color = if (uploadTarget?.file == item.file) Panel else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        uploadTarget = item
                                        uploadTitle = item.title
                                        uploadDescription = ""
                                    }
                                ) {
                                    Text(item.file.name, modifier = Modifier.padding(10.dp), color = if (uploadTarget?.file == item.file) Emerald else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                        if (uploadTarget != null) {
                            OutlinedTextField(value = uploadTitle, onValueChange = { uploadTitle = it }, label = { Text("Title (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = uploadDescription, onValueChange = { uploadDescription = it }, label = { Text("Description (optional)") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4)
                        }
                    }
                },
                confirmButton = {
                    TextButton(enabled = uploadTarget != null && driveTreeUri != null, onClick = {
                        val target = uploadTarget
                        val tree = driveTreeUri
                        if (target != null && tree != null) {
                            showDriveUpload = false
                            notice = "Uploading " + target.file.name + "…"
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    uploadDriveFile(context, tree, target.file, uploadTitle.trim(), uploadDescription.trim())
                                }
                                notice = result
                            }
                        }
                    }) { Text("UPLOAD") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { uploadTitle = ""; uploadDescription = "" }) { Text("SKIP DETAILS") }
                        TextButton(onClick = { showDriveUpload = false; uploadTarget = null }) { Text("CANCEL") }
                    }
                }
            )
        }

        detail?.let { item ->
            AlertDialog(
                onDismissRequest = { detail = null },
                title = { Text(item.title, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        val thumb = thumbnailFor(item.file, context.cacheDir)
                        val bmp = remember(thumb?.absolutePath) { thumb?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() } }
                        if (bmp != null) Image(bmp, contentDescription = "Content preview", modifier = Modifier.fillMaxWidth().height(170.dp), contentScale = ContentScale.Fit)
                        Text("Category: ${item.category}")
                        Text("File type: .${item.file.extension}")
                        Text("Size: ${item.size}")
                        Text("Modified: ${java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(item.file.lastModified())}")
                        Text("Location: Private offline app storage", color = Muted, style = MaterialTheme.typography.bodySmall)
                        val manifestReport = remember(item.file.absolutePath, item.file.lastModified()) { manifestDiagnostics(item.file) }
                        if (manifestReport.isNotBlank()) {
                            Text("MANIFEST / DEPENDENCY CHECK", color = Emerald, fontWeight = FontWeight.Bold)
                            Text(manifestReport, color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                        if (thumb == null) Text("No embedded preview image found. You can still open the content in Minecraft.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        if (item.file.extension.equals("png", true)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                TextButton(onClick = { coverTarget = item; coverPicker.launch(arrayOf("image/*")) }) { Text("COVER") }
                                val coverFile = File(coversDir, item.file.name.hashCode().toString() + ".cover")
                                if (coverFile.exists()) TextButton(onClick = { coverFile.delete(); previewRevision++; notice = "Custom cover removed" }) { Text("REMOVE COVER") }
                                TextButton(onClick = { skinViewer = item }) { Text("3D VIEW") }
                                TextButton(onClick = { skinEditorTarget = item.file; detail = null }) { Text("EDIT") }
                            }
                            TextButton(onClick = {
                                val pack = createSkinPack(item.file, folder)
                                if (pack != null) {
                                    entries = loadEntries(folder)
                                    notice = "Skin pack created: " + pack.name
                                    detail = null
                                    openInMinecraft(context, pack) { notice = it }
                                } else {
                                    notice = "Could not create skin pack. Use a valid 64×64 PNG skin."
                                }
                            }) { Text("CREATE MINECRAFT SKIN PACK") }
                        } else {
                            TextButton(onClick = { coverTarget = item; coverPicker.launch(arrayOf("image/*")) }) { Text("SET CUSTOM COVER") }
                            val coverFile = File(coversDir, item.file.name.hashCode().toString() + ".cover")
                            if (coverFile.exists()) TextButton(onClick = { coverFile.delete(); previewRevision++; notice = "Custom cover removed" }) { Text("REMOVE COVER") }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { detail = null }) { Text("CLOSE") } },
                dismissButton = { TextButton(onClick = { detail = null; openInMinecraft(context, item.file) { notice = it } }) { Text("OPEN IN GAME") } }
            )
        }

        if (showNewSkinEditor || skinEditorTarget != null) {
            SkinEditorDialog(
                initialFile = skinEditorTarget,
                outputFolder = folder,
                onDismiss = { showNewSkinEditor = false; skinEditorTarget = null },
                onSaved = { saved ->
                    entries = loadEntries(folder)
                    notice = "Skin saved: ${saved.name}"
                    showNewSkinEditor = false
                    skinEditorTarget = null
                }
            )
        }

        skinViewer?.let { item ->
            val viewer = remember(item.file.absolutePath) { SkinViewer(context, item.file) }
            var slimModel by remember(item.file.absolutePath) { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = { skinViewer = null },
                title = { Text("3D Skin Viewer") },
                text = {
                    Column {
                        AndroidView(factory = { viewer }, modifier = Modifier.fillMaxWidth().height(340.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { slimModel = false; viewer.setSlim(false) }) { Text(if (!slimModel) "✓ STEVE" else "STEVE") }
                            TextButton(onClick = { slimModel = true; viewer.setSlim(true) }) { Text(if (slimModel) "✓ ALEX" else "ALEX") }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            TextButton(onClick = { viewer.zoomOut() }) { Text("− ZOOM") }
                            TextButton(onClick = { viewer.resetView() }) { Text("RESET") }
                            TextButton(onClick = { viewer.zoomIn() }) { Text("+ ZOOM") }
                        }
                        Text("Drag to rotate • Pinch with two fingers to zoom", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = { TextButton(onClick = { skinViewer = null }) { Text("CLOSE") } }
            )
        }

        renameTarget?.let { item ->
            AlertDialog(
                onDismissRequest = { renameTarget = null },
                title = { Text("Rename item") },
                text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true, label = { Text("Name") }) },
                confirmButton = {
                    TextButton(onClick = {
                        val safe = renameText.trim().replace(Regex("[^A-Za-z0-9._ -]"), "_")
                        if (safe.isNotBlank()) {
                            val target = File(folder, safe + "." + item.file.extension)
                            if (!target.exists() && item.file.renameTo(target)) {
                                entries = loadEntries(folder)
                                notice = "Renamed"
                            } else notice = "Could not rename: name may already exist"
                        }
                        renameTarget = null
                    }) { Text("SAVE") }
                },
                dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("CANCEL") } }
            )
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.background(Panel, RoundedCornerShape(14.dp)).padding(11.dp)) {
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
        Text(value, color = Emerald, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun GalleryCard(
    item: GalleryEntry, cacheDir: File, favorite: Boolean, previewRevision: Int,
    onDetails: () -> Unit, onOpen: () -> Unit, onFavorite: () -> Unit, onRename: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit
) {
    val thumbnail = remember(item.file.absolutePath, item.file.lastModified(), previewRevision) { thumbnailFor(item.file, cacheDir) }
    val bitmap = remember(thumbnail?.absolutePath, thumbnail?.lastModified()) { thumbnail?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() } }
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(11.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(66.dp).background(Forest, RoundedCornerShape(12.dp)).clickable { onDetails() }, contentAlignment = Alignment.Center) {
                if (bitmap != null) Image(bitmap, contentDescription = "${item.title} preview", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Text(when (item.category) { "Skins" -> "👤"; "Worlds", "World Templates" -> "🌍"; "Add-ons" -> "🧩"; else -> "📦" }, style = MaterialTheme.typography.headlineSmall)
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f).clickable { onDetails() }) {
                Text(item.title, fontWeight = FontWeight.Bold, maxLines = 1)
                Text("${item.category} • ${item.size}", color = Muted, style = MaterialTheme.typography.bodySmall)
                Text(".${item.file.extension.uppercase(Locale.ROOT)}" + if (thumbnail != null) " • PREVIEW" else "", color = Emerald, style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = onFavorite) { Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite", tint = Emerald) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDetails) { Icon(Icons.Default.Info, null); Spacer(Modifier.width(4.dp)); Text("DETAILS") }
            TextButton(onClick = onRename) { Icon(Icons.Default.Edit, null); Spacer(Modifier.width(4.dp)); Text("EDIT") }
            TextButton(onClick = onOpen) { Icon(Icons.Default.FolderOpen, null, tint = Emerald); Spacer(Modifier.width(4.dp)); Text("OPEN") }
            TextButton(onClick = onShare) { Icon(Icons.Default.Share, null); Text("SHARE") }
            TextButton(onClick = onDelete) { Icon(Icons.Default.Delete, null, tint = Muted) }
        }
    }
}

private fun thumbnailFor(file: File, cacheDir: File): File? {
    if (!file.exists()) return null
    val cover = File(File(file.parentFile?.parentFile, "covers"), file.name.hashCode().toString() + ".cover")
    if (cover.exists() && cover.length() > 0) return cover
    if (file.extension.lowercase(Locale.ROOT) in listOf("png", "jpg", "jpeg", "webp")) return file
    val preferred = when (file.extension.lowercase(Locale.ROOT)) {
        "mcworld", "mctemplate" -> listOf("world_icon.png", "pack_icon.png", "icon.png", "world_icon.jpeg")
        "mcaddon", "mcpack", "zip" -> listOf("pack_icon.png", "icon.png", "world_icon.png")
        else -> return null
    }
    val thumbDir = File(cacheDir, "king_gallery_thumbnails").apply { mkdirs() }
    val cached = File(thumbDir, "${file.name.hashCode()}_${file.lastModified()}.png")
    if (cached.exists() && cached.length() > 0) return cached
    return try {
        ZipFile(file).use { zip ->
            val entries = zip.entries().asSequence().filter { !it.isDirectory }
            val entry = entries.firstOrNull { it.name.substringAfterLast('/').equals("world_icon.png", true) }
                ?: zip.entries().asSequence().firstOrNull { e -> !e.isDirectory && preferred.any { e.name.substringAfterLast('/').equals(it, true) } }
                ?: return@use null
            zip.getInputStream(entry).use { input -> cached.outputStream().use { output -> input.copyTo(output) } }
            if (cached.exists() && cached.length() > 0) cached else null
        }
    } catch (_: Exception) { null }
}

private fun manifestDiagnostics(file: File): String {
    if (file.extension.lowercase(Locale.ROOT) !in listOf("mcaddon", "mcpack", "zip")) return ""
    return try {
        ZipFile(file).use { zip ->
            val found = zip.entries().asSequence().filter { !it.isDirectory && it.name.substringAfterLast("/") == "manifest.json" }.take(8).toList()
            found.map { entry ->
                try {
                    val json = zip.getInputStream(entry).bufferedReader().use { JSONObject(it.readText()) }
                    val header = json.optJSONObject("header")
                    val modules = json.optJSONArray("modules")
                    val dependencies = json.optJSONArray("dependencies")
                    val headerUuid = header?.optString("uuid").orEmpty()
                    val moduleCount = modules?.length() ?: 0
                    val dependencyCount = dependencies?.length() ?: 0
                    val badDependencies = if (dependencies == null) 0 else (0 until dependencies.length()).count { index ->
                        dependencies.optJSONObject(index)?.optString("uuid").isNullOrBlank()
                    }
                    "Manifest OK: UUID " + (if (headerUuid.isBlank()) "missing" else "present") + ", modules " + moduleCount + ", dependencies " + dependencyCount + ", malformed dependencies " + badDependencies
                } catch (_: Exception) { "Invalid manifest.json" }
            }.joinToString("\n")
        }
    } catch (_: Exception) { "" }
}
private fun createSkinPack(skinFile: File, outputFolder: File): File? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(skinFile.absolutePath, bounds)
        if (bounds.outWidth != 64 || bounds.outHeight != 64) return null
        val baseName = skinFile.nameWithoutExtension.replace(Regex("[^A-Za-z0-9_]"), "_").ifBlank { "CustomSkin" }
        var output = File(outputFolder, baseName + "-SkinPack.mcpack")
        var suffix = 2
        while (output.exists()) {
            output = File(outputFolder, baseName + "-SkinPack-" + suffix + ".mcpack")
            suffix++
        }
        val headerUuid = UUID.randomUUID().toString()
        val moduleUuid = UUID.randomUUID().toString()
        val packName = "KING_GALLERY_" + baseName
        val manifest = JSONObject()
            .put("format_version", 2)
            .put("header", JSONObject()
                .put("name", "KING GALLERY - " + baseName)
                .put("description", "Custom skin pack created with KING GALLERY")
                .put("uuid", headerUuid)
                .put("version", JSONArray().put(1).put(0).put(0))
                .put("min_engine_version", JSONArray().put(1).put(20).put(0)))
            .put("modules", JSONArray().put(
                JSONObject()
                    .put("type", "skin_pack")
                    .put("uuid", moduleUuid)
                    .put("version", JSONArray().put(1).put(0).put(0))
            ))
        val skinManifest = JSONObject()
            .put("serialize_name", packName)
            .put("localization_name", packName)
            .put("skins", JSONArray().put(
                JSONObject()
                    .put("localization_name", baseName)
                    .put("geometry", "geometry.humanoid.custom")
                    .put("texture", skinFile.name)
                    .put("type", "free")
            ))
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
            zip.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry("skins.json"))
            zip.write(skinManifest.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry(skinFile.name))
            skinFile.inputStream().buffered().use { it.copyTo(zip) }
            zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry("texts/en_US.lang"))
            zip.write(("skinpack." + packName + "=" + baseName + "\n" +
                "skin." + packName + "." + baseName + "=" + baseName + "\n").toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        output
    } catch (_: Exception) { null }
}

private fun loadEntries(folder: File): List<GalleryEntry> =
    folder.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }?.map { GalleryEntry(it, categoryFor(it)) } ?: emptyList()

private fun categoryFor(file: File): String = when (file.extension.lowercase(Locale.ROOT)) {
    "mcaddon" -> "Add-ons"
    "mcworld" -> "Worlds"
    "mctemplate" -> "World Templates"
    "mcpack" -> detectPackCategory(file)
    "png" -> "Skins"
    "jpg", "jpeg", "webp" -> "Screenshots"
    "zip" -> "Other"
    "mcstructure" -> "Worlds"
    "mcmeta" -> "Other"
    else -> "Other"
}

private fun detectPackCategory(file: File): String {
    return try {
        ZipFile(file).use { zip ->
            val manifest = zip.entries().asSequence().firstOrNull {
                !it.isDirectory && it.name.substringAfterLast("/") == "manifest.json"
            } ?: return "Resource Packs"
            val json = zip.getInputStream(manifest).bufferedReader().use { JSONObject(it.readText()) }
            val modules = json.optJSONArray("modules") ?: return "Resource Packs"
            val types = (0 until modules.length()).mapNotNull { modules.optJSONObject(it)?.optString("type") }
            when {
                "skin_pack" in types -> "Skins"
                "data" in types -> "Behavior Packs"
                "resources" in types -> "Resource Packs"
                else -> "Resource Packs"
            }
        }
    } catch (_: Exception) { "Resource Packs" }
}

private fun isAllowedGalleryFile(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase(Locale.ROOT) in
        setOf("mcaddon", "mcpack", "mcworld", "mctemplate", "png", "jpg", "jpeg", "webp", "mcstructure", "mcmeta", "zip")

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
            "mctemplate" -> "application/x-minecraft-world-template"
            "png" -> "image/png"
            "zip" -> "application/zip"
            else -> "*/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open with Minecraft"))
    } catch (_: Exception) { report("Could not open this file. Check Minecraft is installed and supports this file type.") }
}

private fun shareFile(context: android.content.Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".provider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = if (file.extension.equals("png", true)) "image/png" else "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share ${file.name}"))
    } catch (_: Exception) { }
}


private fun syncDriveFolder(context: android.content.Context, treeUri: Uri, localFolder: File): String {
    return try {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: error("Drive folder unavailable")
        if (!root.isDirectory || !root.canRead()) error("Folder permission missing")
        var downloaded = 0
        var skipped = 0
        var totalBytes = 0L
        val remoteFiles = mutableListOf<DocumentFile>()
        fun collect(dir: DocumentFile, depth: Int) {
            if (depth > 12 || remoteFiles.size >= 1000) return
            dir.listFiles().forEach { item ->
                if (item.isDirectory) collect(item, depth + 1)
                else if (item.isFile && isAllowedGalleryFile(item.name.orEmpty())) remoteFiles.add(item)
            }
        }
        collect(root, 0)
        for (remote in remoteFiles) {
            val name = remote.name.orEmpty().substringAfterLast('/').replace(Regex("[^A-Za-z0-9._ -]"), "_")
            if (name.isBlank() || !isAllowedGalleryFile(name)) { skipped++; continue }
            if (File(localFolder, name).exists()) continue
            val temp = File(localFolder, ".drive-" + UUID.randomUUID() + ".part")
            try {
                val input = context.contentResolver.openInputStream(remote.uri) ?: error("Cannot read Drive file")
                var copied = 0L
                input.use { source -> temp.outputStream().buffered().use { output ->
                    val buffer = ByteArray(32768)
                    while (true) {
                        val n = source.read(buffer)
                        if (n < 0) break
                        copied += n
                        totalBytes += n
                        if (copied > 536870912L || totalBytes > 1073741824L) error("Sync size limit reached")
                        output.write(buffer, 0, n)
                    }
                } }
                if (copied == 0L) error("Empty file")
                var target = File(localFolder, name)
                var suffix = 2
                while (target.exists()) {
                    val ext = name.substringAfterLast('.', "")
                    val base = if (ext.isEmpty()) name else name.removeSuffix(".$ext")
                    target = File(localFolder, "$base ($suffix)" + if (ext.isEmpty()) "" else ".$ext")
                    suffix++
                }
                if (!temp.renameTo(target)) error("Cannot save file")
                downloaded++
            } catch (_: Exception) { temp.delete(); skipped++ }
        }
        "Drive scan complete • Downloaded $downloaded • Skipped $skipped"$skipped"
    } catch (e: Exception) { "Drive sync failed: " + (e.message ?: "check folder permission") }
}

private fun uploadDriveFile(context: android.content.Context, treeUri: Uri, file: File, title: String, description: String): String {
    var created: DocumentFile? = null
    var metadata: DocumentFile? = null
    return try {
        if (!file.isFile || !isAllowedGalleryFile(file.name)) error("Unsupported file")
        if (file.length() > 536870912L) error("File exceeds 512 MB limit")
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: error("Drive folder unavailable")
        if (!root.isDirectory || !root.canWrite()) error("Folder write permission missing")
        if (root.findFile(file.name) != null) error("A file with this name already exists in the folder")
        val mime = if (file.extension.equals("png", true)) "image/png" else "application/octet-stream"
        created = root.createFile(mime, file.name) ?: error("Cannot create destination file")
        val output = context.contentResolver.openOutputStream(created!!.uri) ?: error("Cannot write destination file")
        output.use { sink -> file.inputStream().buffered().use { source -> source.copyTo(sink) } }
        val info = JSONObject()
            .put("file_name", file.name)
            .put("title", title)
            .put("description", description)
            .put("uploaded_at", System.currentTimeMillis())
            .put("app", "KING GALLERY")
        metadata = root.createFile("application/json", file.name + ".kinggallery.json")
        if (metadata != null) {
            context.contentResolver.openOutputStream(metadata!!.uri)?.use { it.write(info.toString(2).toByteArray(Charsets.UTF_8)) }
        }
        "Uploaded " + file.name + if (title.isNotBlank() || description.isNotBlank()) " with details" else " (no details)"
    } catch (e: Exception) {
        try { metadata?.delete() } catch (_: Exception) {}
        try { created?.delete() } catch (_: Exception) {}
        "Upload failed: " + (e.message ?: "check folder permission")
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
    bytes >= 1024L -> "${bytes / 1024} KB"
    else -> "${bytes} B"
}
