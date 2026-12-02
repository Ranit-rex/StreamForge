package app.streamforge.ui

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as NativeCanvas
import android.graphics.Color as NativeColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint as NativePaint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private data class PhotoTextLayer(
    val id: Long,
    val text: String,
    val color: Int = NativeColor.WHITE,
    val size: Float = 54f,
    val visible: Boolean = true,
    val opacity: Float = 1f
)

private data class PhotoAspect(val label: String, val width: Int, val height: Int) {
    val ratio: Float get() = width.toFloat() / height.toFloat()
}

private val photoAspects = listOf(
    PhotoAspect("16:9", 1280, 720),
    PhotoAspect("9:16", 1080, 1920),
    PhotoAspect("1:1", 1080, 1080),
    PhotoAspect("4:3", 1200, 900),
    PhotoAspect("3:4", 900, 1200),
    PhotoAspect("YouTube", 1280, 720)
)

private val photoEditorBackground = Color(0xFFF5F6FA)
private val photoEditorSurface = Color(0xFFFFFFFF)
private val photoEditorInk = Color(0xFF171923)
private val photoEditorMuted = Color(0xFF747B8C)
private val photoEditorAccent = Color(0xFF6658D3)

/**
 * CastDoo's native, on-device photo and thumbnail editor.
 * The initial editing foundation is non-destructive: source pixels are kept untouched
 * until export, while crop, tonal controls and text layers are stored as editor state.
 */
@Composable
fun PhotoEditorPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var sourceName by remember { mutableStateOf("No image selected") }
    var selectedAspect by remember { mutableStateOf(photoAspects.first()) }
    var brightness by remember { mutableFloatStateOf(1f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var activeTool by remember { mutableStateOf("Adjust") }
    var draftText by remember { mutableStateOf("YOUR TITLE") }
    var draftTextColor by remember { mutableIntStateOf(NativeColor.WHITE) }
    var selectedLayerId by remember { mutableStateOf<Long?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Import a photo to create a thumbnail or edit an image.") }
    val layers = remember { mutableStateListOf<PhotoTextLayer>() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            scope.launch {
                status = "Loading image…"
                val decoded = withContext(Dispatchers.IO) {
                    runCatching {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                        var sample = 1
                        while (bounds.outWidth / sample > 2400 || bounds.outHeight / sample > 2400) sample *= 2
                        val options = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1); inPreferredConfig = Bitmap.Config.ARGB_8888 }
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    }.getOrNull()
                }
                if (decoded != null) {
                    source = decoded
                    sourceName = uri.lastPathSegment?.substringAfterLast('/')?.take(28) ?: "Imported image"
                    brightness = 1f
                    contrast = 1f
                    saturation = 1f
                    layers.clear()
                    selectedLayerId = null
                    status = "Image ready · ${decoded.width} × ${decoded.height}"
                } else status = "This image could not be opened. Try another JPG, PNG or WebP."
            }
        }
    }

    fun resetAdjustments() {
        brightness = 1f
        contrast = 1f
        saturation = 1f
    }

    fun addTextLayer() {
        val layer = PhotoTextLayer(System.nanoTime(), draftText.ifBlank { "Your title" }.take(90), color = draftTextColor)
        layers.add(layer)
        selectedLayerId = layer.id
        activeTool = "Layers"
    }

    suspend fun exportImage() {
        val bitmap = source ?: return
        if (exporting) return
        exporting = true
        status = "Rendering full-resolution image…"
        try {
            val result = withContext(Dispatchers.Default) {
                renderPhotoExport(bitmap, selectedAspect, brightness, contrast, saturation, layers.toList())
            }
            val saved = withContext(Dispatchers.IO) {
                savePhotoEditorImage(context, result, selectedAspect.label == "YouTube")
            }
            status = if (saved != null) "Export complete · saved to Pictures/CastDoo" else "Export failed while saving to Gallery."
        } catch (error: Exception) {
            status = "Export failed: ${error.message ?: "please try again"}"
        } finally {
            exporting = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(photoEditorBackground).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Photo & thumbnail editor", color = photoEditorInk, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text("Layers · Crop · Color · Typography", color = photoEditorMuted, fontSize = 11.sp)
            }
            Surface(color = Color(0xFFE9E7FF), shape = RoundedCornerShape(30.dp)) {
                Text("ON DEVICE", color = photoEditorAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
            }
        }

        Surface(color = photoEditorSurface, shape = RoundedCornerShape(20.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE7E9F0)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Canvas", color = photoEditorInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(sourceName, color = photoEditorMuted, fontSize = 10.sp, maxLines = 1)
                    }
                    TextButton(onClick = { picker.launch(arrayOf("image/*")) }) {
                        Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (source == null) "Import" else "Replace")
                    }
                }
                BoxWithConstraints(
                    Modifier.fillMaxWidth().height(250.dp).clip(RoundedCornerShape(13.dp))
                        .background(Color(0xFF20232D)),
                    contentAlignment = Alignment.Center
                ) {
                    val availableRatio = maxWidth.value / maxHeight.value
                    val canvasWidth = if (selectedAspect.ratio >= availableRatio) maxWidth else maxHeight * selectedAspect.ratio
                    val canvasHeight = canvasWidth / selectedAspect.ratio
                    Box(Modifier.width(canvasWidth).height(canvasHeight), contentAlignment = Alignment.Center) {
                    val image = source
                    if (image == null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Image, contentDescription = null, tint = Color(0xFFB8B4F4), modifier = Modifier.size(42.dp))
                            Text("Your canvas starts here", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("Import a photo to begin editing", color = Color(0xFFB8BECA), fontSize = 11.sp)
                        }
                    } else {
                        Image(
                            bitmap = image.asImageBitmap(),
                            contentDescription = "Photo editing canvas",
                            modifier = Modifier.fillMaxSize().padding(8.dp),
                            contentScale = ContentScale.Crop,
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                                androidx.compose.ui.graphics.ColorMatrix(
                                    floatArrayOf(
                                        contrast * saturation, 0f, 0f, 0f, (brightness - 1f) * 255f,
                                        0f, contrast * saturation, 0f, 0f, (brightness - 1f) * 255f,
                                        0f, 0f, contrast * saturation, 0f, (brightness - 1f) * 255f,
                                        0f, 0f, 0f, 1f, 0f
                                    )
                                )
                            )
                        )
                        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            layers.filter { it.visible }.forEach { layer ->
                                Text(layer.text, color = Color(layer.color).copy(alpha = layer.opacity), fontSize = (layer.size / 4f).coerceIn(14f, 34f).sp, fontWeight = FontWeight.Black, maxLines = 2)
                            }
                        }
                    }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(selectedAspect.label, color = photoEditorAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text("Preview · cropped to export ratio", color = photoEditorMuted, fontSize = 9.sp)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    photoAspects.distinctBy { it.label }.forEach { aspect ->
                        val active = aspect.label == selectedAspect.label
                        Surface(
                            color = if (active) Color(0xFFEAE8FF) else Color(0xFFF1F2F6),
                            shape = RoundedCornerShape(10.dp),
                            border = if (active) androidx.compose.foundation.BorderStroke(1.dp, photoEditorAccent) else null,
                            modifier = Modifier.clickable { selectedAspect = aspect }
                        ) {
                            Text(aspect.label, color = if (active) photoEditorAccent else photoEditorMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Adjust", "Crop", "Text", "Layers").forEach { tool ->
                val active = activeTool == tool
                Surface(
                    color = if (active) photoEditorAccent else photoEditorSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = if (active) null else androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE4E6ED)),
                    modifier = Modifier.clickable { activeTool = tool }
                ) {
                    Row(Modifier.padding(horizontal = 15.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        when (tool) {
                            "Crop" -> Icon(Icons.Outlined.Crop, null, tint = if (active) Color.White else photoEditorMuted, modifier = Modifier.size(16.dp))
                            "Text" -> Icon(Icons.Outlined.TextFields, null, tint = if (active) Color.White else photoEditorMuted, modifier = Modifier.size(16.dp))
                            "Layers" -> Icon(Icons.Outlined.Layers, null, tint = if (active) Color.White else photoEditorMuted, modifier = Modifier.size(16.dp))
                            else -> Icon(Icons.Outlined.Refresh, null, tint = if (active) Color.White else photoEditorMuted, modifier = Modifier.size(16.dp))
                        }
                        Text(tool, color = if (active) Color.White else photoEditorInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        Surface(color = photoEditorSurface, shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE7E9F0)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                when (activeTool) {
                    "Adjust" -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Light & color", color = photoEditorInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { resetAdjustments() }, enabled = source != null) { Text("Reset") }
                        }
                        PhotoAdjustSlider("Brightness", brightness, 0.5f..1.5f, "1.0×", source != null && !exporting) { brightness = it }
                        PhotoAdjustSlider("Contrast", contrast, 0.5f..1.8f, "1.0×", source != null && !exporting) { contrast = it }
                        PhotoAdjustSlider("Saturation", saturation, 0f..2f, "1.0×", source != null && !exporting) { saturation = it }
                        Text("Adjustments stay editable until you export.", color = photoEditorMuted, fontSize = 10.sp)
                    }
                    "Crop" -> {
                        Text("Canvas size", color = photoEditorInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("Choose a ready-made ratio for thumbnails, posts, stories and portrait artwork.", color = photoEditorMuted, fontSize = 11.sp)
                        listOf("YouTube thumbnail · 1280 × 720", "Shorts / Reels · 1080 × 1920", "Square post · 1080 × 1080", "Landscape · 1200 × 900", "Portrait · 900 × 1200").forEachIndexed { index, label ->
                            val aspect = photoAspects[index]
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (selectedAspect.label == aspect.label) Color(0xFFF0EEFF) else Color(0xFFF7F8FA))
                                    .clickable { selectedAspect = aspect }.padding(11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(label, color = photoEditorInk, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                if (selectedAspect.label == aspect.label) Text("✓", color = photoEditorAccent, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    "Text" -> {
                        Text("Typography", color = photoEditorInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        OutlinedTextField(value = draftText, onValueChange = { draftText = it.take(90) }, modifier = Modifier.fillMaxWidth(), label = { Text("Thumbnail headline") }, singleLine = false, minLines = 1, maxLines = 2)
                        Text("Text color", color = photoEditorMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(NativeColor.WHITE, NativeColor.YELLOW, NativeColor.RED, NativeColor.CYAN, NativeColor.BLACK).forEach { color ->
                                Box(Modifier.size(34.dp).clip(CircleShape).background(Color(color)).border(1.dp, Color(0xFFBFC4D0), CircleShape).clickable {
                                    draftTextColor = color
                                    addTextLayerWithColor(color, layers, selectedLayerId)
                                })
                            }
                        }
                        Button(onClick = { addTextLayer() }, enabled = source != null && draftText.isNotBlank(), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = photoEditorAccent)) {
                            Icon(Icons.Outlined.Add, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add text layer")
                        }
                    }
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Layer stack", color = photoEditorInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Text("${layers.size} layers", color = photoEditorMuted, fontSize = 10.sp)
                        }
                        if (layers.isEmpty()) {
                            Text("Your text layers will appear here. Add a headline from the Text tool.", color = photoEditorMuted, fontSize = 11.sp)
                        }
                        layers.asReversed().forEach { layer ->
                            val selected = selectedLayerId == layer.id
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp))
                                    .background(if (selected) Color(0xFFF0EEFF) else Color(0xFFF7F8FA))
                                    .clickable { selectedLayerId = layer.id }.padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("T", color = photoEditorAccent, fontWeight = FontWeight.Black)
                                Text(layer.text, color = photoEditorInk, fontSize = 11.sp, maxLines = 1, modifier = Modifier.weight(1f))
                                Text(if (layer.visible) "◉" else "○", color = photoEditorMuted, modifier = Modifier.clickable {
                                    val index = layers.indexOfFirst { it.id == layer.id }
                                    if (index >= 0) layers[index] = layers[index].copy(visible = !layers[index].visible)
                                })
                                IconButton(onClick = {
                                    val index = layers.indexOfFirst { it.id == layer.id }
                                    if (index > 0) { val item = layers.removeAt(index); layers.add(index - 1, item) }
                                }, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.ArrowUpward, null, tint = photoEditorMuted, modifier = Modifier.size(15.dp)) }
                                IconButton(onClick = {
                                    val index = layers.indexOfFirst { it.id == layer.id }
                                    if (index >= 0 && index < layers.lastIndex) { val item = layers.removeAt(index); layers.add(index + 1, item) }
                                }, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.ArrowDownward, null, tint = photoEditorMuted, modifier = Modifier.size(15.dp)) }
                                IconButton(onClick = { layers.removeAll { it.id == layer.id }; if (selectedLayerId == layer.id) selectedLayerId = null }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Outlined.Delete, null, tint = Color(0xFFCC5260), modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                        val selectedIndex = layers.indexOfFirst { it.id == selectedLayerId }
                        if (selectedIndex >= 0) {
                            val selected = layers[selectedIndex]
                            OutlinedTextField(
                                value = selected.text,
                                onValueChange = { layers[selectedIndex] = selected.copy(text = it.take(90)) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Edit selected layer") },
                                singleLine = false,
                                maxLines = 2
                            )
                            PhotoAdjustSlider("Text size", selected.size, 24f..120f, "${selected.size.toInt()} px", true) {
                                layers[selectedIndex] = selected.copy(size = it)
                            }
                        }
                    }
                }
            }
        }

        Button(
            onClick = { scope.launch { exportImage() } },
            enabled = source != null && !exporting,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = photoEditorAccent, disabledContainerColor = Color(0xFFB8B5D8))
        ) {
            if (exporting) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
            else Icon(Icons.Outlined.FileDownload, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (exporting) "Rendering…" else "Export image", fontWeight = FontWeight.Bold)
        }
        Text(status, color = photoEditorMuted, fontSize = 10.sp)
        Text("Original photo stays unchanged. Exported files are saved locally in Pictures/CastDoo.", color = photoEditorMuted, fontSize = 9.sp)
    }
}

@Composable
private fun PhotoAdjustSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    enabled: Boolean,
    onValue: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = photoEditorInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(valueLabel, color = photoEditorMuted, fontSize = 10.sp)
        }
        Slider(value = value, onValueChange = onValue, valueRange = range, enabled = enabled, colors = SliderDefaults.colors(thumbColor = photoEditorAccent, activeTrackColor = photoEditorAccent))
    }
}

private fun addTextLayerWithColor(color: Int, layers: MutableList<PhotoTextLayer>, selectedLayerId: Long?) {
    val index = layers.indexOfFirst { it.id == selectedLayerId }
    if (index >= 0) layers[index] = layers[index].copy(color = color)
}

private fun renderPhotoExport(
    source: Bitmap,
    aspect: PhotoAspect,
    brightness: Float,
    contrast: Float,
    saturation: Float,
    layers: List<PhotoTextLayer>
): Bitmap {
    val targetRatio = aspect.ratio
    val sourceRatio = source.width.toFloat() / source.height.toFloat()
    val cropWidth: Int
    val cropHeight: Int
    if (sourceRatio > targetRatio) {
        cropHeight = source.height
        cropWidth = (source.height * targetRatio).toInt().coerceIn(1, source.width)
    } else {
        cropWidth = source.width
        cropHeight = (source.width / targetRatio).toInt().coerceIn(1, source.height)
    }
    val left = (source.width - cropWidth) / 2
    val top = (source.height - cropHeight) / 2
    val cropped = Bitmap.createBitmap(source, left, top, cropWidth, cropHeight)
    val output = Bitmap.createBitmap(aspect.width, aspect.height, Bitmap.Config.ARGB_8888)
    val canvas = NativeCanvas(output)
    val colorMatrix = ColorMatrix().apply { setToSaturation(saturation.coerceIn(0f, 2f)) }
    val c = contrast.coerceIn(0.5f, 1.8f)
    val b = (brightness.coerceIn(0.5f, 1.5f) - 1f) * 255f
    colorMatrix.postConcat(ColorMatrix(floatArrayOf(
        c, 0f, 0f, 0f, b,
        0f, c, 0f, 0f, b,
        0f, 0f, c, 0f, b,
        0f, 0f, 0f, 1f, 0f
    )))
    val imagePaint = NativePaint(NativePaint.ANTI_ALIAS_FLAG or NativePaint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(colorMatrix)
    }
    canvas.drawBitmap(cropped, null, android.graphics.Rect(0, 0, aspect.width, aspect.height), imagePaint)
    val textPaint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
        textAlign = NativePaint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        style = NativePaint.Style.STROKE
        strokeJoin = NativePaint.Join.ROUND
        strokeWidth = max(3f, aspect.width * 0.004f)
        color = NativeColor.BLACK
    }
    val visibleLayers = layers.filter { it.visible }
    visibleLayers.forEachIndexed { index, layer ->
        val centerY = aspect.height * (0.68f - (visibleLayers.size - index - 1) * 0.10f)
        val textSize = layer.size * (aspect.width / 1080f)
        textPaint.textSize = textSize
        textPaint.alpha = (layer.opacity.coerceIn(0f, 1f) * 255).toInt()
        val fill = NativePaint(textPaint).apply { style = NativePaint.Style.FILL; color = layer.color }
        val lines = layer.text.split("\n").take(2)
        val lineHeight = textSize * 1.08f
        val startY = centerY - (lines.size - 1) * lineHeight / 2f
        lines.forEachIndexed { lineIndex, line ->
            val fitted = fitPhotoText(line, textPaint, aspect.width * 0.90f)
            val y = startY + lineIndex * lineHeight
            canvas.drawText(fitted, aspect.width / 2f, y, textPaint)
            canvas.drawText(fitted, aspect.width / 2f, y, fill)
        }
    }
    if (cropped !== source) cropped.recycle()
    return output
}

private fun fitPhotoText(text: String, paint: NativePaint, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    var end = text.length
    while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) end--
    return text.substring(0, end) + "…"
}

private fun savePhotoEditorImage(context: android.content.Context, bitmap: Bitmap, thumbnail: Boolean): Uri? {
    val name = "CastDoo_${if (thumbnail) "Thumbnail" else "Photo"}_${System.currentTimeMillis()}.png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CastDoo")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    return try {
        context.contentResolver.openOutputStream(uri)?.use { output ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) throw IllegalStateException("Image encoder failed")
        } ?: throw IllegalStateException("Gallery output unavailable")
        if (Build.VERSION.SDK_INT >= 29) {
            val complete = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            context.contentResolver.update(uri, complete, null, null)
        }
        bitmap.recycle()
        uri
    } catch (error: Exception) {
        context.contentResolver.delete(uri, null, null)
        bitmap.recycle()
        throw error
    }
}
