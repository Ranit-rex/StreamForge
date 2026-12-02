package app.streamforge.ui

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as NativeCanvas
import android.graphics.Color as NativeColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint as NativePaint
import android.graphics.Path as NativePath
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Redo
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PsBlack = Color(0xFF17191D)
private val PsPanel = Color(0xFF24272D)
private val PsRaised = Color(0xFF30343C)
private val PsWork = Color(0xFF111317)
private val PsLine = Color(0xFF3A3F48)
private val PsText = Color(0xFFF2F3F5)
private val PsMuted = Color(0xFFA6ACB7)
private val PsBlue = Color(0xFF3987E8)

private data class PsAspect(val label: String, val width: Int, val height: Int) {
    val ratio: Float get() = width.toFloat() / height.toFloat()
}
private val psAspects = listOf(
    PsAspect("16:9", 1280, 720), PsAspect("9:16", 1080, 1920),
    PsAspect("1:1", 1080, 1080), PsAspect("4:3", 1200, 900)
)
private data class PsLayer(
    val id: Long,
    val name: String,
    val bitmap: Bitmap? = null,
    val text: String? = null,
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val blend: String = "Normal"
)
private data class PsStroke(val points: List<Offset>, val color: Color, val width: Float, val erase: Boolean = false)

@Composable
fun PhotoEditorPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val layers = remember { mutableStateListOf<PsLayer>() }
    val strokes = remember { mutableStateListOf<PsStroke>() }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var tool by remember { mutableStateOf("Select") }
    var aspect by remember { mutableStateOf(psAspects.first()) }
    var textDraft by remember { mutableStateOf("Your title") }
    var brushColor by remember { mutableStateOf(Color.White) }
    var brushSize by remember { mutableFloatStateOf(0.012f) }
    var brightness by remember { mutableFloatStateOf(1f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var layersOpen by remember { mutableStateOf(true) }
    var exporting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Import a photo to start.") }
    var lastUndone by remember { mutableStateOf<PsStroke?>(null) }
    var blendMenu by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            status = "Opening image…"
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    if (bounds.outWidth < 1 || bounds.outHeight < 1) null else {
                        var sample = 1
                        while (bounds.outWidth / sample > 1800 || bounds.outHeight / sample > 1800) sample *= 2
                        val options = BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    }
                }.getOrNull()
            }
            if (bitmap == null) status = "Could not open this image. Try JPG, PNG or WebP."
            else {
                val isBackground = layers.none { it.bitmap != null }
                val layer = PsLayer(
                    System.nanoTime(),
                    if (isBackground) "Background" else "Image " + (layers.count { it.bitmap != null } + 1),
                    bitmap = bitmap
                )
                layers.add(layer)
                selectedId = layer.id
                tool = "Select"
                status = "Image ready · " + bitmap.width + " × " + bitmap.height
            }
        }
    }

    fun addTextLayer() {
        if (textDraft.isBlank()) return
        val layer = PsLayer(System.nanoTime(), "Text " + (layers.count { it.text != null } + 1), text = textDraft.trim())
        layers.add(layer)
        selectedId = layer.id
        tool = "Text"
    }

    fun updateSelected(transform: (PsLayer) -> PsLayer) {
        val index = layers.indexOfFirst { it.id == selectedId }
        if (index >= 0) layers[index] = transform(layers[index])
    }

    suspend fun exportImage() {
        if (layers.none { it.bitmap != null }) return
        if (exporting) return
        exporting = true
        status = "Rendering artwork…"
        try {
            val output = withContext(Dispatchers.Default) {
                renderPsImage(layers.toList(), strokes.toList(), aspect, brightness, contrast, saturation)
            }
            val saved = withContext(Dispatchers.IO) { savePsImage(context, output) }
            status = if (saved != null) "Saved in Pictures/CastDoo." else "Could not save the image."
        } catch (e: Exception) {
            status = "Export failed: " + (e.message ?: "try again")
        } finally {
            exporting = false
        }
    }

    val selected = layers.firstOrNull { it.id == selectedId }
    val imageLayers = layers.filter { it.visible && it.bitmap != null }
    val textLayers = layers.filter { it.visible && it.text != null }

    Column(Modifier.fillMaxWidth().background(PsBlack)) {
        Row(
            Modifier.fillMaxWidth().height(46.dp).background(PsPanel).padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { status = "CastDoo Photo Studio" }, contentPadding = PaddingValues(horizontal = 7.dp)) {
                Text("Done", color = PsText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.weight(1f))
            PsAction(Icons.Outlined.Undo, "Undo", strokes.isNotEmpty()) {
                if (strokes.isNotEmpty()) lastUndone = strokes.removeAt(strokes.lastIndex)
            }
            PsAction(Icons.Outlined.Redo, "Redo", lastUndone != null) {
                lastUndone?.let { strokes.add(it); lastUndone = null }
            }
            PsAction(Icons.Outlined.Image, "Import", true) { picker.launch(arrayOf("image/*")) }
            PsAction(Icons.Outlined.Layers, "Layers", true) { layersOpen = !layersOpen }
            PsAction(Icons.Outlined.FileDownload, "Export", imageLayers.isNotEmpty() && !exporting) {
                scope.launch { exportImage() }
            }
        }

        Row(Modifier.fillMaxWidth().height(296.dp).background(PsWork), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.width(46.dp).fillMaxHeight().background(PsPanel).padding(vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                listOf("Select", "Crop", "Adjust", "FX", "Brush", "Eraser", "Text").forEach { name ->
                    PsTool(name, tool == name) { tool = name }
                }
            }

            Box(
                Modifier.weight(1f).fillMaxHeight().padding(8.dp).clip(RoundedCornerShape(3.dp))
                    .background(Color(0xFF252930)),
                contentAlignment = Alignment.Center
            ) {
                if (imageLayers.isEmpty()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Image, null, tint = PsMuted, modifier = Modifier.size(34.dp))
                        Text("Open image", color = PsText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("Create a new composition", color = PsMuted, fontSize = 10.sp)
                        TextButton(onClick = { picker.launch(arrayOf("image/*")) }) {
                            Text("IMPORT PHOTO", color = PsBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val w = if (aspect.ratio > maxWidth.value / maxHeight.value) maxWidth else maxHeight * aspect.ratio
                        val h = w / aspect.ratio
                        Box(Modifier.width(w).height(h).background(Color.Black)) {
                            imageLayers.forEachIndexed { index, layer ->
                                layer.bitmap?.let { bitmap ->
                                    Image(
                                        bitmap.asImageBitmap(), layer.name, Modifier.fillMaxSize(),
                                        contentScale = if (index == 0) ContentScale.Crop else ContentScale.Fit,
                                        alpha = layer.opacity
                                    )
                                }
                            }
                            Canvas(
                                Modifier.fillMaxSize().pointerInput(tool) {
                                    if (tool == "Brush" || tool == "Eraser") {
                                        detectDragGestures(
                                            onDragStart = { point ->
                                                strokes.add(PsStroke(
                                                    listOf(Offset(point.x / size.width, point.y / size.height)),
                                                    brushColor, brushSize, tool == "Eraser"
                                                ))
                                                lastUndone = null
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val previous = strokes.lastOrNull() ?: return@detectDragGestures
                                                strokes[strokes.lastIndex] = previous.copy(
                                                    points = previous.points + Offset(
                                                        (change.position.x / size.width).coerceIn(0f, 1f),
                                                        (change.position.y / size.height).coerceIn(0f, 1f)
                                                    )
                                                )
                                            }
                                        )
                                    }
                                }
                            ) {
                                strokes.forEach { stroke ->
                                    if (stroke.points.isNotEmpty()) {
                                        val path = Path().apply {
                                            moveTo(stroke.points.first().x * size.width, stroke.points.first().y * size.height)
                                            stroke.points.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                                        }
                                        drawPath(
                                            path, if (stroke.erase) Color.Transparent else stroke.color,
                                            style = Stroke(stroke.width * size.width, cap = StrokeCap.Round),
                                            blendMode = if (stroke.erase) BlendMode.Clear else BlendMode.SrcOver
                                        )
                                    }
                                }
                            }
                            Column(
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(7.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                textLayers.forEach { layer ->
                                    Text(layer.text.orEmpty(), color = Color.White.copy(alpha = layer.opacity), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            if (layersOpen) {
                Column(
                    Modifier.width(74.dp).fillMaxHeight().background(PsPanel).padding(5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("LAYERS", color = PsMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Icon(Icons.Outlined.Add, null, tint = PsText, modifier = Modifier.size(15.dp).clickable {
                            picker.launch(arrayOf("image/*"))
                        })
                    }
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        layers.asReversed().forEach { layer ->
                            val active = selectedId == layer.id
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
                                    .background(if (active) Color(0xFF24466C) else PsRaised)
                                    .border(if (active) 1.dp else 0.dp, if (active) PsBlue else PsLine, RoundedCornerShape(4.dp))
                                    .clickable { selectedId = layer.id }.padding(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(Modifier.fillMaxWidth().height(32.dp).background(PsWork), contentAlignment = Alignment.Center) {
                                    if (layer.bitmap != null) Image(layer.bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    else Text("T", color = PsText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        if (layer.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                        "Toggle visibility", tint = PsMuted,
                                        modifier = Modifier.size(13.dp).clickable {
                                            val i = layers.indexOfFirst { it.id == layer.id }
                                            if (i >= 0) layers[i] = layers[i].copy(visible = !layers[i].visible)
                                        }
                                    )
                                    Text(layer.name.take(6), color = PsText, fontSize = 7.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                    Icon(Icons.Outlined.Add, null, tint = PsText, modifier = Modifier.size(19.dp).clickable { addTextLayer() })
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(PsPanel).padding(horizontal = 11.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tool.uppercase(), color = PsText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(status, color = PsMuted, fontSize = 8.sp, maxLines = 1)
            }
            when (tool) {
                "Crop" -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    psAspects.forEach { item -> PsChip(item.label, aspect == item) { aspect = item } }
                }
                "Adjust" -> {
                    PsSlider("Brightness", brightness, 0.5f..1.5f) { brightness = it }
                    PsSlider("Contrast", contrast, 0.5f..1.8f) { contrast = it }
                    PsSlider("Saturation", saturation, 0f..2f) { saturation = it }
                }
                "FX" -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PsChip("Reset", false) { brightness = 1f; contrast = 1f; saturation = 1f }
                    PsChip("B&W", false) { saturation = 0f }
                    PsChip("Warm", false) { brightness = 1.08f; saturation = 1.18f }
                    PsChip("Cool", false) { brightness = 0.98f; saturation = 0.86f }
                    PsChip("Punch", false) { contrast = 1.35f; saturation = 1.25f }
                }
                "Text" -> {
                    OutlinedTextField(
                        textDraft, { textDraft = it.take(100) }, Modifier.fillMaxWidth(),
                        label = { Text("Text layer") }, singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = PsText, unfocusedTextColor = PsText,
                            focusedBorderColor = PsBlue, unfocusedBorderColor = PsLine,
                            focusedLabelColor = PsBlue, unfocusedLabelColor = PsMuted
                        )
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Button(onClick = { addTextLayer() }, enabled = textDraft.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = PsBlue)) {
                            Icon(Icons.Outlined.Add, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add text layer", fontSize = 11.sp)
                        }
                        if (selected?.text != null) OutlinedButton(onClick = { updateSelected { it.copy(text = textDraft) } }) {
                            Text("Update", fontSize = 11.sp)
                        }
                    }
                }
                "Brush", "Eraser" -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Size", color = PsMuted, fontSize = 9.sp)
                        Slider(brushSize, { brushSize = it }, valueRange = 0.004f..0.05f, modifier = Modifier.weight(1f))
                        Text((brushSize * 1000).toInt().toString(), color = PsText, fontSize = 9.sp)
                    }
                    if (tool == "Brush") Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf(Color.White, Color(0xFFFFD54F), Color(0xFFFF5252), Color(0xFF48C8FF), Color.Black).forEach { swatch ->
                            Box(Modifier.size(24.dp).clip(RoundedCornerShape(4.dp)).background(swatch)
                                .border(if (brushColor == swatch) 2.dp else 1.dp, if (brushColor == swatch) PsBlue else PsLine, RoundedCornerShape(4.dp))
                                .clickable { brushColor = swatch })
                        }
                    }
                }
                else -> {
                    if (selected != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Opacity", color = PsMuted, fontSize = 9.sp)
                            Slider(selected.opacity, { value -> updateSelected { it.copy(opacity = value) } }, modifier = Modifier.weight(1f))
                            Text((selected.opacity * 100).toInt().toString() + "%", color = PsText, fontSize = 9.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Blend", color = PsMuted, fontSize = 9.sp)
                            Box {
                                PsChip(selected.blend, false) { blendMenu = true }
                                DropdownMenu(blendMenu, { blendMenu = false }) {
                                    listOf("Normal", "Multiply", "Screen", "Overlay").forEach { mode ->
                                        DropdownMenuItem(text = { Text(mode) }, onClick = {
                                            updateSelected { it.copy(blend = mode) }
                                            blendMenu = false
                                        })
                                    }
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = {
                                val i = layers.indexOfFirst { it.id == selected.id }
                                if (i > 0) { val item = layers.removeAt(i); layers.add(i - 1, item) }
                            }) { Icon(Icons.Outlined.ArrowDownward, null, tint = PsText) }
                            IconButton(onClick = {
                                val i = layers.indexOfFirst { it.id == selected.id }
                                if (i >= 0 && i < layers.lastIndex) { val item = layers.removeAt(i); layers.add(i + 1, item) }
                            }) { Icon(Icons.Outlined.ArrowUpward, null, tint = PsText) }
                            IconButton(onClick = {
                                val i = layers.indexOfFirst { it.id == selected.id }
                                if (i >= 0) { layers.removeAt(i); selectedId = layers.lastOrNull()?.id }
                            }) { Icon(Icons.Outlined.Delete, null, tint = Color(0xFFFF6B70)) }
                        }
                    } else Text("Select a layer to edit opacity, blend mode and order.", color = PsMuted, fontSize = 9.sp)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().background(PsPanel).padding(horizontal = 11.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("CASTDOO · PHOTO STUDIO", color = PsMuted, fontSize = 8.sp, letterSpacing = 1.sp)
            Spacer(Modifier.weight(1f))
            if (exporting) CircularProgressIndicator(Modifier.size(14.dp), color = PsBlue, strokeWidth = 2.dp)
            else TextButton(onClick = { scope.launch { exportImage() } }, enabled = imageLayers.isNotEmpty()) {
                Icon(Icons.Outlined.Check, null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Export PNG", fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun PsAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp)) {
        Icon(icon, label, tint = if (enabled) PsText else PsMuted.copy(alpha = 0.35f), modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun PsTool(label: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(40.dp).height(36.dp).clip(RoundedCornerShape(4.dp))
            .background(if (active) Color(0xFF24466C) else Color.Transparent)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(label.take(1), color = if (active) Color.White else PsMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(label, color = if (active) Color.White else PsMuted, fontSize = 6.sp)
    }
}

@Composable
private fun PsChip(label: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (active) Color(0xFF24466C) else PsRaised,
        shape = RoundedCornerShape(4.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (active) PsBlue else PsLine),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(label, color = PsText, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp))
    }
}

@Composable
private fun PsSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = PsMuted, fontSize = 9.sp, modifier = Modifier.width(66.dp))
        Slider(value, onChange, valueRange = range, modifier = Modifier.weight(1f))
        Text(String.format("%.2f", value), color = PsText, fontSize = 9.sp, modifier = Modifier.width(32.dp))
    }
}

private fun renderPsImage(
    layers: List<PsLayer>,
    strokes: List<PsStroke>,
    aspect: PsAspect,
    brightness: Float,
    contrast: Float,
    saturation: Float
): Bitmap {
    val output = Bitmap.createBitmap(aspect.width, aspect.height, Bitmap.Config.ARGB_8888)
    val canvas = NativeCanvas(output)
    val matrix = ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 2f)) }
    val c = contrast.coerceIn(0.5f, 1.8f)
    val b = (brightness.coerceIn(0.5f, 1.5f) - 1f) * 255f
    matrix.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, b, 0f, c, 0f, 0f, b, 0f, 0f, c, 0f, b, 0f, 0f, 0f, 1f, 0f)))
    val rect = android.graphics.Rect(0, 0, aspect.width, aspect.height)
    layers.filter { it.visible && it.bitmap != null }.forEachIndexed { index, layer ->
        val mode = when (layer.blend) {
            "Multiply" -> PorterDuff.Mode.MULTIPLY
            "Screen" -> PorterDuff.Mode.SCREEN
            "Overlay" -> PorterDuff.Mode.OVERLAY
            else -> null
        }
        val paint = NativePaint(NativePaint.ANTI_ALIAS_FLAG or NativePaint.FILTER_BITMAP_FLAG).apply {
            alpha = (layer.opacity.coerceIn(0f, 1f) * 255).toInt()
            if (index == 0) colorFilter = ColorMatrixColorFilter(matrix)
            if (mode != null) xfermode = PorterDuffXfermode(mode)
        }
        canvas.drawBitmap(layer.bitmap!!, null, rect, paint)
    }
    val textPaint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
        color = NativeColor.WHITE
        textAlign = NativePaint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        textSize = aspect.width * 0.06f
        setShadowLayer(5f, 1f, 2f, NativeColor.BLACK)
    }
    layers.filter { it.visible && it.text != null }.forEachIndexed { index, layer ->
        textPaint.alpha = (layer.opacity.coerceIn(0f, 1f) * 255).toInt()
        layer.text.orEmpty().split("\n").take(3).forEachIndexed { line, value ->
            canvas.drawText(value.take(36), aspect.width / 2f, aspect.height * (0.72f + line * 0.075f + index * 0.025f), textPaint)
        }
    }
    strokes.forEach { stroke ->
        if (stroke.points.isNotEmpty()) {
            val path = NativePath().apply {
                moveTo(stroke.points.first().x * aspect.width, stroke.points.first().y * aspect.height)
                stroke.points.drop(1).forEach { lineTo(it.x * aspect.width, it.y * aspect.height) }
            }
            val paint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
                style = NativePaint.Style.STROKE
                strokeCap = NativePaint.Cap.ROUND
                strokeJoin = NativePaint.Join.ROUND
                strokeWidth = stroke.width * aspect.width
                color = if (stroke.erase) NativeColor.TRANSPARENT else stroke.color.toArgb()
                xfermode = if (stroke.erase) PorterDuffXfermode(PorterDuff.Mode.CLEAR) else null
            }
            canvas.drawPath(path, paint)
        }
    }
    return output
}

private fun savePsImage(context: android.content.Context, bitmap: Bitmap): Uri? {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "CastDoo_Artwork_" + System.currentTimeMillis() + ".png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CastDoo")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    return try {
        context.contentResolver.openOutputStream(uri)?.use {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) error("PNG encoding failed")
        } ?: error("Gallery output unavailable")
        if (Build.VERSION.SDK_INT >= 29) {
            val complete = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            context.contentResolver.update(uri, complete, null, null)
        }
        bitmap.recycle()
        uri
    } catch (e: Exception) {
        context.contentResolver.delete(uri, null, null)
        bitmap.recycle()
        throw e
    }
}
