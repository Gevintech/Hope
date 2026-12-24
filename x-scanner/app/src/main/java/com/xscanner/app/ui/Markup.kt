package com.xscanner.app.ui

import android.graphics.PointF
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xscanner.app.AppViewModel
import com.xscanner.app.Tool
import com.xscanner.app.data.Doc
import com.xscanner.app.pdf.Mark
import com.xscanner.app.pdf.MarkPainter

private enum class Pen(val label: String, val hint: String) {
    TEXT("Text", "Tap the page to add text. Drag text to move it, tap it to change it."),
    DRAW("Pen", "Draw on the page."),
    HIGHLIGHT("Highlight", "Drag across text to highlight it."),
    HIDE("Hide", "Drag a box over anything private. It's removed from the saved copy."),
}

private val Inks = listOf(Color(0xFF111827) to "Black", Color(0xFF1140B8) to "Blue", Color(0xFFD02020) to "Red", Color(0xFF15803D) to "Green")
private val Highlights = listOf(Color(0xFFFFD400) to "Yellow", Color(0xFF4ADE80) to "Green", Color(0xFFFF7AB6) to "Pink", Color(0xFF56B8FF) to "Blue")

@Composable
fun MarkupScreen(vm: AppViewModel, doc: Doc, start: Tool) = Column(Modifier.fillMaxSize()) {
    val pages = rememberPages(vm, doc)
    var marks by remember { mutableStateOf(emptyList<Mark>()) }
    var history by remember { mutableStateOf(emptyList<List<Mark>>()) }
    var live by remember { mutableStateOf<Mark?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var pen by remember { mutableStateOf(when (start) { Tool.ADD_TEXT -> Pen.TEXT; Tool.HIDE -> Pen.HIDE; else -> Pen.HIGHLIGHT }) }
    var ink by remember { mutableStateOf(Inks[0].first) }
    var glow by remember { mutableStateOf(Highlights[0].first) }
    var size by remember { mutableFloatStateOf(0.35f) }
    var writingAt by remember { mutableStateOf<PointF?>(null) }
    var editing by remember { mutableStateOf<Mark.Label?>(null) }
    var leaving by remember { mutableStateOf(false) }

    fun change(next: List<Mark>) { history = history + listOf(marks); marks = next }
    val leave = { if (marks.isEmpty()) vm.back() else leaving = true }
    BackHandler(marks.isNotEmpty() && vm.busy == null) { leaving = true }
    if (leaving) ConfirmDialog("Discard changes?", "What you added to this file won't be saved.", "Discard", { leaving = false }) { vm.back() }

    writingAt?.let { at ->
        TextDialog("", { writingAt = null }) { change(marks + Mark.Label(index, it, at.x, at.y, 0.02f + size * 0.06f, ink.toArgb())) }
    }
    editing?.let { label ->
        TextDialog(label.text, { editing = null }) { text ->
            change(if (text.isBlank()) marks - label else marks.map { if (it === label) label.copy(text = text) else it })
        }
    }

    Bar("Edit", leave) {
        IconButton({ marks = history.last(); history = history.dropLast(1) }, enabled = history.isNotEmpty()) { Icon(Icons.AutoMirrored.Rounded.Undo, "Undo") }
        Button({ vm.annotate(doc, marks) }, Modifier.padding(end = 12.dp), enabled = marks.isNotEmpty()) { Text("Save") }
    }
    Text(pen.hint, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2)
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp), Alignment.Center) {
        if (pages == null) { CircularProgressIndicator(); return@BoxWithConstraints }
        val ratio = pages.ratios[index]
        val w = minOf(maxWidth, maxHeight * ratio)
        Box(Modifier.size(w, w / ratio).background(Color.White)) {
            rememberPage(pages, index, 1400)?.let { Image(it.asImageBitmap(), "Page ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            Canvas(
                Modifier.fillMaxSize().semantics { contentDescription = pen.hint }.pointerInput(index, pen) {
                    val pw = this.size.width.toFloat()
                    val ph = this.size.height.toFloat()
                    fun at(o: Offset) = PointF((o.x / pw).coerceIn(0f, 1f), (o.y / ph).coerceIn(0f, 1f))
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val p = at(down.position)
                        if (pen == Pen.TEXT) {
                            val grabbed = marks.filterIsInstance<Mark.Label>().lastOrNull {
                                it.page == index && MarkPainter.bounds(it, pw, ph).apply { inset(-24f, -24f) }.contains(down.position.x, down.position.y)
                            }
                            var moved = grabbed
                            var travelled = false
                            val finished = drag(down.id) {
                                it.consume()
                                val d = it.position - down.position
                                if (d.getDistance() > viewConfiguration.touchSlop) travelled = true
                                if (grabbed != null && travelled) {
                                    moved = grabbed.copy(x = (grabbed.x + d.x / pw).coerceIn(0f, 0.97f), y = (grabbed.y + d.y / ph).coerceIn(0f, 0.97f))
                                    live = moved
                                    editing = null
                                }
                            }
                            if (finished) when {
                                grabbed == null -> if (!travelled) writingAt = p
                                !travelled -> editing = grabbed
                                else -> change(marks.map { if (it === grabbed) moved!! else it })
                            }
                            live = null
                            return@awaitEachGesture
                        }
                        live = when (pen) {
                            Pen.HIDE -> Mark.Hide(index, p.x, p.y, p.x, p.y)
                            Pen.HIGHLIGHT -> Mark.Stroke(index, listOf(p), glow.toArgb(), 0.016f + size * 0.05f, true)
                            else -> Mark.Stroke(index, listOf(p), ink.toArgb(), 0.002f + size * 0.014f, false)
                        }
                        drag(down.id) {
                            it.consume()
                            val q = at(it.position)
                            live = when (val m = live) {
                                is Mark.Hide -> m.copy(x2 = q.x, y2 = q.y)
                                is Mark.Stroke -> m.copy(points = m.points + q)
                                else -> m
                            }
                        }
                        live?.let { m -> if (m !is Mark.Hide || (m.rect.width() > 0.01f && m.rect.height() > 0.004f)) change(marks + m) }
                        live = null
                    }
                },
            ) {
                val canvas = drawContext.canvas.nativeCanvas
                val dragged = live as? Mark.Label
                marks.forEach { m ->
                    // While text is being moved, only its new position is shown.
                    val replaced = dragged != null && m is Mark.Label && m.text == dragged.text && m.size == dragged.size && m.color == dragged.color && m.page == dragged.page
                    if (m.page == index && !replaced) MarkPainter.draw(canvas, m, this.size.width, this.size.height)
                }
                live?.let { MarkPainter.draw(canvas, it, this.size.width, this.size.height) }
            }
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
            if (pen != Pen.HIDE) Row(verticalAlignment = Alignment.CenterVertically) {
                if (pen == Pen.HIGHLIGHT) Highlights.forEach { (c, n) -> Swatch(c, n, glow == c) { glow = c } } else Inks.forEach { (c, n) -> Swatch(c, n, ink == c) { ink = c } }
                Slider(size, { size = it }, Modifier.weight(1f).padding(horizontal = 12.dp).semantics { contentDescription = "Size" })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pen.entries.forEach { t -> FilterChip(pen == t, { pen = t }, { Text(t.label) }) }
                }
            }
            if (pages != null && pages.pageCount > 1) Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                IconButton({ index-- }, enabled = index > 0) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous page") }
                Text("Page ${index + 1} of ${pages.pageCount}", style = MaterialTheme.typography.labelLarge)
                IconButton({ index++ }, enabled = index < pages.pageCount - 1) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next page") }
            }
        }
    }
}

@Composable
private fun TextDialog(initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.isEmpty()) "Add text" else "Change text") },
        text = { OutlinedTextField(text, { text = it.take(500) }, Modifier.fillMaxWidth(), label = { Text("Text") }) },
        confirmButton = { TextButton({ onDone(text.trim()); onDismiss() }, enabled = text.isNotBlank() || initial.isNotEmpty()) { Text(if (initial.isNotEmpty() && text.isBlank()) "Remove" else "Done") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
