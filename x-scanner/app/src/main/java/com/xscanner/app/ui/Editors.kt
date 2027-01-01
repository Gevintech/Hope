package com.xscanner.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.PointF
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.xscanner.app.AppViewModel
import com.xscanner.app.Screen
import com.xscanner.app.data.Doc
import com.xscanner.app.pdf.Filter
import com.xscanner.app.pdf.ImageOps
import com.xscanner.app.pdf.PageRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

// ---- signing --------------------------------------------------------------------------------

@Composable
fun SignScreen(vm: AppViewModel, doc: Doc) {
    val context = LocalContext.current
    val saved = remember { File(context.filesDir, "signature.png") }
    var signature by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(Unit) { signature = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(saved.path) } }
    var drawing by remember { mutableStateOf(!saved.exists()) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        val current = signature
        if (drawing || current == null) {
            Bar("Your signature", { if (current != null) drawing = false else vm.back() })
            SignaturePad(Modifier.weight(1f)) { bitmap ->
                signature = bitmap
                drawing = false
                scope.launch(Dispatchers.IO) { saved.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }
        } else {
            val pages = rememberPages(vm, doc)
            if (pages == null) Bar("Place signature", vm::back) else PlaceSignature(vm, doc, pages, current) { drawing = true }
        }
    }
}

@Composable
private fun SignaturePad(modifier: Modifier, onDone: (Bitmap) -> Unit) = Column(modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp)) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    val inks = listOf(Color(0xFF111827) to "Black", Color(0xFF1140B8) to "Blue", Color(0xFFB91C1C) to "Red")
    var ink by remember { mutableStateOf(inks[0].first) }
    val width = with(LocalDensity.current) { 4.dp.toPx() }
    Text("Sign with your finger. It stays on this phone for next time.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(14.dp))
    Box(
        Modifier.fillMaxWidth().weight(1f, fill = false).height(320.dp).clip(RoundedCornerShape(20.dp)).background(Color.White)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
            .semantics { contentDescription = "Signature area" }
            .pointerInput(Unit) {
                // Recorded from the first touch, without waiting for a drag, so dots and stroke starts are kept.
                fun inside(o: Offset) = Offset(o.x.coerceIn(0f, size.width.toFloat()), o.y.coerceIn(0f, size.height.toFloat()))
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    strokes.add(listOf(inside(down.position)))
                    drag(down.id) { it.consume(); strokes[strokes.lastIndex] = strokes.last() + inside(it.position) }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawLine(Color(0xFFD5DCE8), Offset(24.dp.toPx(), size.height * 0.72f), Offset(size.width - 24.dp.toPx(), size.height * 0.72f), 1.5.dp.toPx())
            strokes.forEach { drawPath(smooth(it), ink, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        inks.forEach { (c, name) -> Swatch(c, name, ink == c) { ink = c } }
        Spacer(Modifier.weight(1f))
        TextButton({ strokes.clear() }, enabled = strokes.isNotEmpty()) { Text("Clear") }
    }
    Button({ onDone(draw(strokes, width, ink)) }, Modifier.fillMaxWidth().height(52.dp), enabled = strokes.any { it.size > 1 }) { Text("Use signature") }
}

@Composable
fun Swatch(color: Color, name: String, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).clip(CircleShape).selectable(on, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = name }
        .border(2.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape).padding(7.dp).background(color, CircleShape),
)

/** Curves through the midpoints, so fast strokes don't look like polygons. */
private fun smooth(p: List<Offset>) = Path().apply {
    moveTo(p[0].x, p[0].y)
    for (i in 1 until p.size) quadraticTo(p[i - 1].x, p[i - 1].y, (p[i - 1].x + p[i].x) / 2, (p[i - 1].y + p[i].y) / 2)
    lineTo(p.last().x, p.last().y)
}

private fun draw(strokes: List<List<Offset>>, width: Float, ink: Color): Bitmap {
    val all = strokes.flatten()
    val origin = Offset(all.minOf { it.x } - width, all.minOf { it.y } - width)
    val w = (all.maxOf { it.x } - origin.x + width).roundToInt().coerceAtLeast(1)
    val h = (all.maxOf { it.y } - origin.y + width).roundToInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink.toArgb(); style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    val native = android.graphics.Canvas(bitmap)
    strokes.forEach { s ->
        val path = android.graphics.Path()
        val p = s.map { it - origin }
        path.moveTo(p[0].x, p[0].y)
        for (i in 1 until p.size) path.quadTo(p[i - 1].x, p[i - 1].y, (p[i - 1].x + p[i].x) / 2, (p[i - 1].y + p[i].y) / 2)
        path.lineTo(p.last().x, p.last().y)
        native.drawPath(path, paint)
    }
    return bitmap
}

@Composable
private fun ColumnScope.PlaceSignature(vm: AppViewModel, doc: Doc, pages: PageRenderer, signature: Bitmap, onRedraw: (() -> Unit)?) {
    val isPicture = onRedraw == null
    var index by remember { mutableIntStateOf(if (isPicture) 0 else pages.pageCount - 1) }
    val ratio = pages.ratios[index]
    val aspect = signature.width.toFloat() / signature.height
    // Position and width as fractions of the page.
    var width by remember { mutableFloatStateOf(if (isPicture) 0.5f else 0.36f) }
    var at by remember { mutableStateOf(if (isPicture) Offset(0.25f, 0.3f) else Offset(0.55f, 0.78f)) }
    fun heightFor(w: Float) = w * ratio / aspect
    fun clamp() {
        val largest = minOf(1f, aspect / ratio)
        width = width.coerceIn(minOf(0.08f, largest), largest)
        at = Offset(at.x.coerceIn(0f, 1f - width), at.y.coerceIn(0f, (1f - heightFor(width)).coerceAtLeast(0f)))
    }
    LaunchedEffect(index, signature) { clamp() }

    Bar(if (isPicture) "Place image" else "Place signature", vm::back) {
        Button({ vm.sign(doc, index, signature, at.x, at.y, width, heightFor(width), isPicture) }, Modifier.padding(end = 12.dp)) { Text("Save") }
    }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(20.dp), Alignment.Center) {
        val fitWidth = minOf(maxWidth, maxHeight * ratio)
        Box(Modifier.size(fitWidth, fitWidth / ratio).background(Color.White)) {
            rememberPage(pages, index, 1200)?.let { Image(it.asImageBitmap(), "Page ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            val density = LocalDensity.current
            val pw = with(density) { fitWidth.toPx() }
            val ph = pw / ratio
            Box(
                Modifier.offset { IntOffset((at.x * pw).roundToInt(), (at.y * ph).roundToInt()) }
                    .size(fitWidth * width, fitWidth / ratio * heightFor(width))
                    .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
                    .pointerInput(pw, ph) { detectDragGestures { c, d -> c.consume(); at += Offset(d.x / pw, d.y / ph); clamp() } },
            ) { Image(signature.asImageBitmap(), if (isPicture) "Image. Drag to move." else "Signature. Drag to move.", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            Box(
                Modifier.offset { IntOffset(((at.x + width) * pw - 22.dp.toPx()).roundToInt(), ((at.y + heightFor(width)) * ph - 22.dp.toPx()).roundToInt()) }
                    .size(44.dp).pointerInput(pw) { detectDragGestures { c, d -> c.consume(); width += d.x / pw; clamp() } },
                Alignment.Center,
            ) {
                Icon(Icons.Rounded.OpenInFull, "Drag to resize", Modifier.size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape).padding(5.dp).graphicsLayer { scaleX = -1f }, tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onRedraw != null) TextButton(onRedraw) { Text("New signature") }
        Spacer(Modifier.weight(1f))
        IconButton({ index-- }, enabled = index > 0) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous page") }
        Text("${index + 1} / ${pages.pageCount}", style = MaterialTheme.typography.labelLarge)
        IconButton({ index++ }, enabled = index < pages.pageCount - 1) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next page") }
    }
}

@Composable
fun PlaceImageScreen(vm: AppViewModel, doc: Doc, image: File) = Column(Modifier.fillMaxSize()) {
    val picture = rememberPhoto(vm, image)
    val pages = rememberPages(vm, doc)
    if (picture == null || pages == null) Bar("Place image", vm::back) else PlaceSignature(vm, doc, pages, picture, null)
}

// ---- manual crop ------------------------------------------------------------------------------

@Composable
private fun rememberPhoto(vm: AppViewModel, file: File): Bitmap? {
    val context = LocalContext.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file) {
        val loaded = withContext(Dispatchers.IO) { runCatching { ImageOps.decode(context.contentResolver, Uri.fromFile(file), 1600) }.getOrNull() }
        if (loaded == null) { vm.say("That photo couldn't be opened"); vm.back() }
        bitmap = loaded
    }
    return bitmap
}

@Composable
fun CropScreen(vm: AppViewModel, photo: File) = Column(Modifier.fillMaxSize()) {
    val bitmap = rememberPhoto(vm, photo)
    val corners = remember { mutableStateListOf(Offset(.06f, .06f), Offset(.94f, .06f), Offset(.94f, .94f), Offset(.06f, .94f)) }
    var filter by remember { mutableStateOf<Filter?>(vm.scanFilter ?: Filter.MAGIC) }
    fun save(another: Boolean) = vm.cropped(photo, corners.map { PointF(it.x, it.y) }, filter, another)
    Bar(if (vm.pagesTaken > 0) "Page ${vm.pagesTaken + 1}" else "Adjust corners", vm::back) {
        if (vm.canTakeMore) TextButton({ save(another = true) }, enabled = bitmap != null) { Text("Add page") }
        Button({ save(another = false) }, Modifier.padding(end = 12.dp), enabled = bitmap != null) { Text("Save") }
    }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(28.dp), Alignment.Center) {
        if (bitmap == null) { CircularProgressIndicator(); return@BoxWithConstraints }
        val ratio = bitmap.width.toFloat() / bitmap.height
        val w = minOf(maxWidth, maxHeight * ratio)
        val line = MaterialTheme.colorScheme.primary
        Box(Modifier.size(w, w / ratio)) {
            Image(bitmap.asImageBitmap(), "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Canvas(
                Modifier.fillMaxSize().semantics { contentDescription = "Page corners. Drag to adjust." }.pointerInput(Unit) {
                    var held = 0
                    detectDragGestures(
                        onDragStart = { p -> held = corners.indices.minBy { i -> hypot(corners[i].x * size.width - p.x, corners[i].y * size.height - p.y) } },
                        onDrag = { c, d ->
                            c.consume()
                            val o = corners[held]
                            corners[held] = Offset((o.x + d.x / size.width).coerceIn(0f, 1f), (o.y + d.y / size.height).coerceIn(0f, 1f))
                        },
                    )
                },
            ) {
                val p = corners.map { Offset(it.x * size.width, it.y * size.height) }
                val path = Path().apply { moveTo(p[0].x, p[0].y); p.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                drawPath(path, line.copy(alpha = 0.16f))
                drawPath(path, line, style = Stroke(2.dp.toPx()))
                p.forEach { drawCircle(Color.White, 12.dp.toPx(), it); drawCircle(line, 12.dp.toPx(), it, style = Stroke(3.dp.toPx())) }
            }
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(filter == null, { filter = null }, { Text("Original") })
        Filter.entries.forEach { f -> FilterChip(filter == f, { filter = f }, { Text(f.label) }) }
    }
}

// ---- ID photo ---------------------------------------------------------------------------------

private enum class PhotoSize(val label: String, val w: Float, val h: Float) {
    EU("35 × 45 mm", 35f, 45f), US("2 × 2 in", 50.8f, 50.8f), CN("33 × 48 mm", 33f, 48f), SMALL("25 × 35 mm", 25f, 35f)
}

@Composable
fun IdPhotoScreen(vm: AppViewModel, photo: File) = Column(Modifier.fillMaxSize()) {
    val bitmap = rememberPhoto(vm, photo)
    var size by remember { mutableStateOf(PhotoSize.EU) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) } // of the picture's centre, in frame widths
    val ratio = size.w / size.h

    /** Picture size in frame widths when it just covers the frame. */
    fun cover(b: Bitmap): Size {
        val r = b.width.toFloat() / b.height
        val w = max(1f, r / ratio)
        return Size(w, w / r)
    }
    fun settle(b: Bitmap) {
        val s = cover(b) * zoom
        pan = Offset(pan.x.coerceIn(-(s.width - 1) / 2, (s.width - 1) / 2), pan.y.coerceIn(-(s.height - 1 / ratio) / 2, (s.height - 1 / ratio) / 2))
    }
    fun export(b: Bitmap): Bitmap {
        val w = (size.w * 24).roundToInt() // about 600 dpi
        val h = (size.h * 24).roundToInt()
        val s = cover(b) * zoom
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val left = w / 2f + (pan.x - s.width / 2) * w
        val top = h / 2f + (pan.y - s.height / 2) * w
        android.graphics.Canvas(out).drawBitmap(b, null, android.graphics.RectF(left, top, left + s.width * w, top + s.height * w), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    Bar("ID photo", vm::back) {
        Button({ bitmap?.let { vm.idPhoto(export(it), size.w, size.h) } }, Modifier.padding(end = 12.dp), enabled = bitmap != null) { Text("Make sheet") }
    }
    Text("Pinch and drag so the face fills the oval.", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(28.dp), Alignment.Center) {
        if (bitmap == null) { CircularProgressIndicator(); return@BoxWithConstraints }
        val w = minOf(maxWidth, maxHeight * ratio)
        val s = cover(bitmap) * zoom
        Box(
            Modifier.size(w, w / ratio).clip(RoundedCornerShape(6.dp)).clipToBounds().background(Color.White).pointerInput(size, bitmap) {
                detectTransformGestures { _, d, z, _ ->
                    zoom = (zoom * z).coerceIn(1f, 6f)
                    pan += Offset(d.x / this.size.width, d.y / this.size.width)
                    settle(bitmap)
                }
            },
            Alignment.Center,
        ) {
            Image(
                bitmap.asImageBitmap(), "Your photo", contentScale = ContentScale.FillBounds,
                modifier = Modifier.requiredSize(w * s.width, w * s.height).graphicsLayer { translationX = pan.x * w.toPx(); translationY = pan.y * w.toPx() },
            )
            Canvas(Modifier.fillMaxSize()) {
                val oh = this.size.height * 0.74f
                val ow = oh * 0.74f
                drawOval(Color.White, Offset((this.size.width - ow) / 2, this.size.height * 0.1f), Size(ow, oh), style = Stroke(2.dp.toPx()))
            }
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PhotoSize.entries.forEach { p -> FilterChip(size == p, { size = p; zoom = 1f; pan = Offset.Zero }, { Text(p.label) }) }
    }
}

// ---- recognised text --------------------------------------------------------------------------

@Composable
fun TextScreen(vm: AppViewModel, result: Screen.TextResult) = Column(Modifier.fillMaxSize()) {
    val all = remember(result) { result.pages.joinToString("\n\n").trim() }
    val context = LocalContext.current
    Bar("Extracted text", vm::back) {
        IconButton({ vm.shareText(all) }) { Icon(Icons.Rounded.Share, "Share text") }
    }
    SelectionContainer(Modifier.weight(1f)) {
        Text(all, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), style = MaterialTheme.typography.bodyLarge)
    }
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton({ vm.shareWordFile(result.name, result.pages) }, Modifier.weight(1f).height(50.dp)) { Text("Word file") }
        Button({
            context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Text", all))
            if (android.os.Build.VERSION.SDK_INT < 33) vm.say("Copied") // Newer versions show their own message.
        }, Modifier.weight(1f).height(50.dp)) { Text("Copy all") }
    }
}
