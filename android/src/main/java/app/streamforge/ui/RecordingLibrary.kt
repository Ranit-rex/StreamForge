package app.streamforge.ui

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RecordingLibrary() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val files = remember { mutableStateListOf<File>() }
    var busy by remember { mutableStateOf(false) }

    fun refresh() {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        files.clear()
        files.addAll(
            dir.listFiles()?.filter { it.isFile && it.extension.equals("mp4", true) }
                ?.sortedByDescending { it.lastModified() } ?: emptyList()
        )
    }

    val serviceStatus = app.streamforge.stream.StreamService.status.collectAsState().value
    LaunchedEffect(serviceStatus) { refresh() }

    var deleteTarget by remember { mutableStateOf<File?>(null) }

    var playing by remember { mutableStateOf<File?>(null) }
    playing?.let { file -> InAppVideoPlayer(file) { playing = null } }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete this recording?") },
            text = { Text("${target.nameWithoutExtension} will be removed from this phone. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { target.delete(); deleteTarget = null; refresh() }) { Text("Delete", color = CastDooPalette.Danger) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Keep") } }
        )
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Recordings", color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (files.isEmpty()) "Nothing saved yet" else "${files.size} ${if (files.size == 1) "video" else "videos"} on this phone",
                    color = CastDooPalette.Muted, fontSize = 13.sp
                )
            }
            IconButton(onClick = { refresh() }) { Icon(Icons.Outlined.Refresh, contentDescription = "Refresh recordings", tint = CastDooPalette.Muted) }
        }
        if (files.isEmpty()) {
            Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.VideoLibrary, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(34.dp))
                    Text("No recordings yet", color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Tap Record in Studio to capture your screen without going live.",
                        color = CastDooPalette.Muted, fontSize = 13.sp, textAlign = TextAlign.Center
                    )
                }
            }
        }
        files.forEach { file ->
            val play = { playing = file }
            Surface(
                color = CastDooPalette.Surface,
                shape = RoundedCornerShape(22.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(
                            Modifier.size(58.dp).clip(RoundedCornerShape(18.dp))
                                .background(Brush.linearGradient(listOf(CastDooPalette.AccentAlt, CastDooPalette.Accent, CastDooPalette.AccentPink)))
                                .castDooPress(cue = CastDooCue.Select) { play() },
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Outlined.PlayArrow, contentDescription = "Play ${file.nameWithoutExtension}", tint = CastDooPalette.LightSurface, modifier = Modifier.size(32.dp)) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(file.nameWithoutExtension, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${String.format(Locale.US, "%.1f", file.length() / 1048576.0)} MB · ${SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(file.lastModified()))}",
                                color = CastDooPalette.Muted, fontSize = 13.sp
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) { exportRecordingToGallery(context, file) }
                                    busy = false
                                    Toast.makeText(context, if (result != null) "Saved to Movies / CastDoo" else "Export failed", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f).height(44.dp),
                            shape = RoundedCornerShape(22.dp)
                        ) { Text(if (busy) "Exporting…" else "Save to gallery", fontSize = 13.sp) }
                        TextButton(onClick = { deleteTarget = file }, modifier = Modifier.height(44.dp)) {
                            Text("Delete", color = CastDooPalette.Danger, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

private fun exportRecordingToGallery(context: android.content.Context, file: File): Uri? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CastDoo")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            } ?: throw IllegalStateException("Cannot open gallery output")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            uri
        } catch (error: Exception) {
            context.contentResolver.delete(uri, null, null)
            throw error
        }
    } else {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            "CastDoo"
        ).apply { mkdirs() }
        val destination = File(dir, file.name)
        file.copyTo(destination, true)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DATA, destination.absolutePath)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        }
        context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
    }
}.getOrNull()

/** Full-screen player so recordings open inside CastDoo instead of another app. */
@androidx.compose.runtime.Composable
private fun InAppVideoPlayer(file: File, onClose: () -> Unit) {
    val context = LocalContext.current
    val player = androidx.compose.runtime.remember(file) {
        androidx.media3.exoplayer.ExoPlayer.Builder(context.applicationContext).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(android.net.Uri.fromFile(file)))
            prepare()
            playWhenReady = true
        }
    }
    androidx.compose.runtime.DisposableEffect(player) { onDispose { player.release() } }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            androidx.compose.ui.viewinterop.AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    androidx.media3.ui.PlayerView(viewContext).apply { useController = true; this.player = player }
                }
            )
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = "Close player", tint = androidx.compose.ui.graphics.Color.White)
            }
        }
    }
}
