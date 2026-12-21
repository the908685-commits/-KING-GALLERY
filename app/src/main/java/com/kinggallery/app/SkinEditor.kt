package com.kinggallery.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import java.io.File

private val skinPalette = listOf(
    0xFF171717, 0xFFFFFFFF, 0xFF9E9E9E, 0xFF795548, 0xFFFFCC99, 0xFFFFB6C1,
    0xFFE53935, 0xFFFF9800, 0xFFFFEB3B, 0xFF8BC34A, 0xFF00C853, 0xFF00BCD4,
    0xFF2196F3, 0xFF3F51B5, 0xFF9C27B0, 0xFFE91E63, 0xFF8D6E63, 0xFF607D8B,
    0xFF263238, 0xFF1B5E20, 0xFF0D47A1, 0xFF4A148C, 0xFFB71C1C, 0xFFFFD7B5
).map { Color(it) }

@Composable
fun SkinEditorDialog(
    initialFile: File?,
    outputFolder: File,
    onDismiss: () -> Unit,
    onSaved: (File) -> Unit
) {
    val bitmap = remember(initialFile?.absolutePath) {
        val loaded = initialFile?.let { BitmapFactory.decodeFile(it.absolutePath) }
        if (loaded == null) Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        else if (loaded.width == 64 && loaded.height == 64) loaded.copy(Bitmap.Config.ARGB_8888, true)
        else Bitmap.createScaledBitmap(loaded, 64, 64, false).also { loaded.recycle() }
    }
    var revision by remember { mutableIntStateOf(0) }
    var selectedColor by remember { mutableStateOf(skinPalette[4]) }
    var eraseMode by remember { mutableStateOf(false) }
    var fileName by remember(initialFile?.name) {
        mutableStateOf(initialFile?.nameWithoutExtension?.plus("-edited") ?: "My-Custom-Skin")
    }
    var errorText by remember { mutableStateOf("") }
    val undoStack = remember { androidx.compose.runtime.mutableStateListOf<Bitmap>() }
    val redoStack = remember { androidx.compose.runtime.mutableStateListOf<Bitmap>() }

    fun pushUndoSnapshot() {
        undoStack.add(bitmap.copy(Bitmap.Config.ARGB_8888, true))
        if (undoStack.size > 20) undoStack.removeAt(0).recycle()
        redoStack.forEach { it.recycle() }
        redoStack.clear()
    }

    fun restoreSnapshot(snapshot: Bitmap) {
        android.graphics.Canvas(bitmap).drawBitmap(snapshot, 0f, 0f, null)
        snapshot.recycle()
        revision++
    }

    fun paintAt(position: Offset, width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        val x = (position.x / width * 64f).toInt().coerceIn(0, 63)
        val y = (position.y / height * 64f).toInt().coerceIn(0, 63)
        bitmap.setPixel(x, y, if (eraseMode) android.graphics.Color.TRANSPARENT else android.graphics.Color.argb(
            (selectedColor.alpha * 255).toInt(),
            (selectedColor.red * 255).toInt(),
            (selectedColor.green * 255).toInt(),
            (selectedColor.blue * 255).toInt()
        ))
        revision++
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialFile == null) "Create Custom Skin" else "Edit Skin", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text("64 × 64 pixel skin texture", color = Color(0xFF9CB8AC), style = MaterialTheme.typography.bodySmall)
                key(revision) {
                    Canvas(
                        Modifier.fillMaxWidth().aspectRatio(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF26352F))
                            .pointerInput(bitmap, eraseMode, selectedColor) {
                                detectDragGestures(
                                    onDragStart = { pushUndoSnapshot(); paintAt(it, size.width.toFloat(), size.height.toFloat()) },
                                    onDrag = { change, _ ->
                                        paintAt(change.position, size.width.toFloat(), size.height.toFloat())
                                    }
                                )
                            }
                    ) {
                        val image = bitmap.asImageBitmap()
                        drawImage(
                            image = image,
                            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                            filterQuality = FilterQuality.None
                        )
                        val cellW = size.width / 64f
                        val cellH = size.height / 64f
                        val gridColor = Color.White.copy(alpha = 0.10f)
                        for (i in 0..64) {
                            drawLine(gridColor, Offset(i * cellW, 0f), Offset(i * cellW, size.height), 0.5f)
                            drawLine(gridColor, Offset(0f, i * cellH), Offset(size.width, i * cellH), 0.5f)
                        }
                    }
                }
                Text("Palette", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    skinPalette.forEach { color ->
                        Surface(
                            modifier = Modifier.size(32.dp),
                            shape = RoundedCornerShape(8.dp),
                            color = color,
                            border = if (!eraseMode && selectedColor == color) androidx.compose.foundation.BorderStroke(3.dp, Color.White)
                                else androidx.compose.foundation.BorderStroke(1.dp, Color.Gray),
                            onClick = { selectedColor = color; eraseMode = false }
                        ) {}
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = !eraseMode, onClick = { eraseMode = false }, label = { Text("Pencil") })
                    FilterChip(selected = eraseMode, onClick = { eraseMode = true }, label = { Text("Eraser") })
                    TextButton(enabled = undoStack.isNotEmpty(), onClick = {
                        redoStack.add(bitmap.copy(Bitmap.Config.ARGB_8888, true))
                        restoreSnapshot(undoStack.removeAt(undoStack.lastIndex))
                    }) { Text("UNDO") }
                    TextButton(enabled = redoStack.isNotEmpty(), onClick = {
                        undoStack.add(bitmap.copy(Bitmap.Config.ARGB_8888, true))
                        restoreSnapshot(redoStack.removeAt(redoStack.lastIndex))
                    }) { Text("REDO") }
                    TextButton(onClick = {
                        pushUndoSnapshot()
                        bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
                        revision++
                    }) { Text("CLEAR") }
                }
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    singleLine = true,
                    label = { Text("Skin file name") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText.isNotBlank()) Text(errorText, color = MaterialTheme.colorScheme.error)
                Text("Draw directly on the texture. Saved as a PNG in your offline gallery.", color = Color(0xFF9CB8AC), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val safe = fileName.trim().replace(Regex("[^A-Za-z0-9._ -]"), "_").trim('.')
                if (safe.isBlank()) {
                    errorText = "Enter a file name."
                } else {
                    val destination = File(outputFolder, "$safe.png")
                    if (destination.exists() && destination.absolutePath != initialFile?.absolutePath) {
                        errorText = "A skin with this name already exists."
                    } else {
                        try {
                            outputFolder.mkdirs()
                            destination.outputStream().use { stream ->
                                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) error("PNG save failed")
                            }
                            onSaved(destination)
                        } catch (_: Exception) {
                            errorText = "Could not save this skin."
                        }
                    }
                }
            }) { Text("SAVE SKIN") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("CANCEL") } }
    )
}
