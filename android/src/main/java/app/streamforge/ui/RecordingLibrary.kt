package app.streamforge.ui

import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    var loading by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<File?>(null) }
    var playing by remember { mutableStateOf<File?>(null) }
    val serviceStatus = app.streamforge.stream.StreamService.status.collectAsState().value

    fun refresh() {
        if (loading) return
        loading = true
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
                val found = dir.listFiles()?.filter { it.isFile && it.extension.equals("mp4", true) }.orEmpty()
                val numberPattern = Regex("""CastDoo Recording No (\\d+)""", RegexOption.IGNORE_CASE)
                var nextNumber = found.mapNotNull { numberPattern.find(it.nameWithoutExtension)?.groupValues?.getOrNull(1)?.toIntOrNull() }.maxOrNull() ?: 0
                found.filter { it.nameWithoutExtension.startsWith("StreamForge_", true) }
                    .sortedBy { it.lastModified() }
                    .forEach { legacy ->
                        nextNumber += 1
                        val renamed = File(dir, "CastDoo Recording No $nextNumber.mp4")
                        if (!renamed.exists()) legacy.renameTo(renamed)
                    }
                dir.listFiles()?.filter { it.isFile && it.extension.equals("mp4", true) }
                    ?.sortedByDescending { it.lastModified() } ?: emptyList()
            }
            files.clear()
            files.addAll(found)
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }
    LaunchedEffect(serviceStatus) { refresh() }
    playing?.let { file -> InAppVideoPlayer(file) { playing = null } }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete recording?") },
            text = { Text("${target.nameWithoutExtension} will be removed from this phone. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    target.delete()
                    deleteTarget = null
                    refresh()
                }) { Text("Delete", color = CastDooPalette.Danger) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Keep") } }
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        run {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Your recordings", color = CastDooPalette.Text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (loading) "Refreshing your library…" else "${files.size} saved ${if (files.size == 1) "video" else "videos"} on this device",
                        color = CastDooPalette.Muted, fontSize = 12.sp
                    )
                }
                IconButton(onClick = { refresh() }, enabled = !loading) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh recordings", tint = CastDooPalette.Accent)
                }
            }
        }
        run {
            Surface(color = CastDooPalette.Ink, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(color = Color.White.copy(alpha = .12f), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Outlined.VideoLibrary, contentDescription = null, tint = Color.White, modifier = Modifier.padding(12.dp).size(23.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Your creator library", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("Play your captures, export them to Gallery or clean up old files.", color = Color.White.copy(alpha = .72f), fontSize = 12.sp, lineHeight = 17.sp)
                    }
                }
            }
        }
        if (files.isEmpty() && !loading) {
            Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(34.dp))
                    Text("No recordings yet", color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("Start a local recording in Studio. Your saved videos will appear here.", color = CastDooPalette.Muted, fontSize = 13.sp, lineHeight = 19.sp)
                }
            }
        }
        files.forEach { file ->
            Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(76.dp, 62.dp).clip(RoundedCornerShape(13.dp)).background(CastDooPalette.Ink),
                            contentAlignment = Alignment.Center
                        ) {
                            IconButton(onClick = { playing = file }) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = "Play recording", tint = Color.White, modifier = Modifier.size(34.dp))
                            }
                            Surface(color = Color.Black.copy(alpha = .58f), shape = RoundedCornerShape(topStart = 7.dp), modifier = Modifier.align(Alignment.BottomEnd)) {
                                Text("MP4", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(file.nameWithoutExtension, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(recordingDateLabel(file.lastModified()), color = CastDooPalette.Muted, fontSize = 11.sp)
                            Text(String.format(Locale.US, "%.1f MB", file.length() / 1048576.0), color = CastDooPalette.Muted, fontSize = 11.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            enabled = !exporting,
                            onClick = {
                                exporting = true
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) { exportRecordingToGallery(context, file) }
                                    exporting = false
                                    Toast.makeText(context, if (result != null) "Saved to Movies / CastDoo" else "Export failed", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text(if (exporting) "Saving…" else "Save to gallery", fontSize = 12.sp) }
                        OutlinedButton(onClick = { playing = file }, modifier = Modifier.height(42.dp), shape = RoundedCornerShape(12.dp)) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                            Text("Play", fontSize = 12.sp)
                        }
                        IconButton(onClick = { deleteTarget = file }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete recording", tint = CastDooPalette.Danger)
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
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        try {
            context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IllegalStateException("Cannot open gallery output")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            uri
        } catch (error: Exception) {
            context.contentResolver.delete(uri, null, null)
            throw error
        }
    } else {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "CastDoo").apply { mkdirs() }
        val destination = File(dir, file.name)
        file.copyTo(destination, true)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DATA, destination.absolutePath)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        }
        context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
    }
}.getOrNull()

@Composable
private fun InAppVideoPlayer(file: File, onClose: () -> Unit) {
    val context = LocalContext.current
    val player = remember(file) {
        androidx.media3.exoplayer.ExoPlayer.Builder(context.applicationContext).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            androidx.compose.ui.viewinterop.AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    androidx.media3.ui.PlayerView(viewContext).apply {
                        useController = true
                        this.player = player
                        resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                        controllerShowTimeoutMs = 3500
                        controllerAutoShow = true
                        setShowBuffering(androidx.media3.ui.PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    }
                }
            )
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = "Close player", tint = Color.White)
            }
        }
    }
}


private fun recordingDateLabel(timestamp: Long): String {
    val formatter = SimpleDateFormat("dd MMM yyyy · hh:mm a", Locale.ENGLISH).apply {
        timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
    }
    return "${formatter.format(Date(timestamp))} IST"
}
