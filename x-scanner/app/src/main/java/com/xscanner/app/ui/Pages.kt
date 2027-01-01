package com.xscanner.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xscanner.app.AppViewModel
import com.xscanner.app.Screen
import com.xscanner.app.Tool
import com.xscanner.app.data.Doc
import com.xscanner.app.data.Folder
import com.xscanner.app.pdf.PageEdit
import com.xscanner.app.pdf.PageRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import kotlin.concurrent.thread

/** Opens a document for drawing and closes it when the screen goes away or the file changes. */
@Composable
fun rememberPages(vm: AppViewModel, doc: Doc): PageRenderer? {
    var renderer by remember(doc.id, doc.modified) { mutableStateOf<PageRenderer?>(null) }
    DisposableEffect(doc.id, doc.modified) {
        val job = CoroutineScope(Dispatchers.Main.immediate).launch {
            val opened = withContext(Dispatchers.IO) { runCatching { PageRenderer(vm.plain(doc)) }.getOrNull() }
            if (opened == null) { vm.say("This PDF couldn't be displayed"); vm.back() }
            renderer = opened
        }
        onDispose {
            val done = renderer
            renderer = null
            // If opening is still under way, close the renderer as soon as it arrives.
            if (done == null) job.invokeOnCompletion { renderer?.let { r -> thread { r.close() } } } else thread { done.close() }
        }
    }
    return renderer
}

@Composable
fun rememberPage(pages: PageRenderer, index: Int, width: Int): Bitmap? {
    var bitmap by remember(pages, index) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pages, index, width) {
        withContext(Dispatchers.IO) { runCatching { pages.render(index, width) }.getOrNull() }?.let { bitmap = it }
    }
    return bitmap
}

@Composable
fun ViewerScreen(vm: AppViewModel, doc: Doc, folders: List<Folder>) = Column(Modifier.fillMaxSize()) {
    val context = LocalContext.current
    Bar(doc.name, vm::back) {
        IconButton({ vm.share(listOf(doc)) }) { Icon(Icons.Rounded.Share, "Share") }
        IconButton({ printPdf(context, vm.plain(doc), doc.name, doc.pages) }) { Icon(Icons.Rounded.Print, "Print") }
        DocMenu(vm, doc, folders)
    }
    val pages = rememberPages(vm, doc)
    Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (pages == null) CircularProgressIndicator(Modifier.align(Alignment.Center)) else PageList(pages)
    }
    var adding by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).navigationBarsPadding().padding(8.dp)) {
            Box {
                Action("Add page", Icons.Rounded.AddAPhoto) { adding = true }
                DropdownMenu(adding, { adding = false }) {
                    DropdownMenuItem({ Text("Scan") }, { adding = false; vm.scan(into = doc) }, leadingIcon = { Icon(Icons.Rounded.PhotoCamera, null) })
                    DropdownMenuItem({ Text("From gallery") }, { adding = false; vm.addImages(doc) }, leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, null) })
                }
            }
            Action("Pages", Icons.Rounded.GridView) { vm.open(Screen.Arrange(doc.id)) }
            listOf(Tool.DIGITAL, Tool.SIGN, Tool.ADD_TEXT, Tool.MARKUP, Tool.HIDE, Tool.ADD_IMAGE, Tool.OCR, Tool.ENHANCE, Tool.COMPRESS, Tool.WATERMARK, if (doc.locked) Tool.UNLOCK else Tool.LOCK, Tool.PDF_TO_WORD, Tool.PDF_TO_IMAGE, Tool.SPLIT, Tool.PAGE_NUMBERS)
                .forEach { t -> Action(t.label, t.icon) { vm.use(t, doc) } }
        }
    }
}

@Composable
private fun Action(label: String, icon: ImageVector, onClick: () -> Unit) = Column(
    Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).widthIn(min = 72.dp).padding(horizontal = 8.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(4.dp))
    Text(label, style = MaterialTheme.typography.labelMedium)
}

/** Scrolling pages. Pinch or double tap to zoom. */
@Composable
private fun PageList(pages: PageRenderer) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val list = rememberLazyListState()
    val sideways = rememberScrollState()
    var zoom by remember { mutableFloatStateOf(1f) }
    val viewport = constraints.maxWidth
    val renderWidth = (viewport * if (zoom > 1.5f) 2 else 1).coerceAtMost(2400)

    fun zoomTo(target: Float, at: Offset) {
        val next = target.coerceIn(1f, 4f)
        val k = next / zoom
        zoom = next
        // Keep the point under the fingers in place.
        sideways.dispatchRawDelta((sideways.value + at.x) * (k - 1))
        list.dispatchRawDelta((list.firstVisibleItemScrollOffset + at.y) * (k - 1))
    }

    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            val change = event.calculateZoom()
                            if (change != 1f) zoomTo(zoom * change, event.calculateCentroid())
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoomTo(if (zoom > 1.1f) 1f else 2.5f, it) }) }
            .horizontalScroll(sideways, enabled = zoom > 1f),
    ) {
        LazyColumn(
            Modifier.width(with(LocalDensity.current) { (viewport * zoom).toDp() }).fillMaxHeight(), list,
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(pages.pageCount) { i ->
                Box(Modifier.fillMaxWidth().aspectRatio(pages.ratios[i]).clip(RoundedCornerShape(4.dp)).background(Color.White)) {
                    rememberPage(pages, i, renderWidth)?.let { Image(it.asImageBitmap(), "Page ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                }
            }
        }
    }
    val current by remember { derivedStateOf { list.firstVisibleItemIndex + 1 } }
    if (pages.pageCount > 1) Text(
        "$current / ${pages.pageCount}",
        Modifier.align(Alignment.TopEnd).padding(18.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
        color = Color.White, style = MaterialTheme.typography.labelMedium,
    )
}

/** Drag to reorder; tap to select, then turn or delete. */
@Composable
fun ArrangeScreen(vm: AppViewModel, doc: Doc) = Column(Modifier.fillMaxSize()) {
    val pages = rememberPages(vm, doc)
    var order by remember(pages) { mutableStateOf(pages?.let { p -> List(p.pageCount) { PageEdit(it) } }.orEmpty()) }
    var selected by remember { mutableStateOf(emptySet<Int>()) } // by source page
    val changed = pages != null && order != List(pages.pageCount) { PageEdit(it) }
    var leaving by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(changed && vm.busy == null) { leaving = true }
    if (leaving) ConfirmDialog("Discard changes?", "The page changes you made here won't be saved.", "Discard", { leaving = false }) { vm.back() }

    Bar("Edit pages", { if (changed) leaving = true else vm.back() }) {
        Button({ vm.arrange(doc, order) }, Modifier.padding(end = 12.dp), enabled = changed) { Text("Save") }
    }
    Text(
        if (selected.isEmpty()) "Hold and drag to reorder. Tap pages to turn or delete them." else "${selected.size} selected",
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (pages == null) { Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { CircularProgressIndicator() }; return@Column }
    val grid = rememberLazyGridState()
    val haptics = LocalHapticFeedback.current
    val reorder = rememberReorderableLazyGridState(grid) { from, to -> order = order.toMutableList().apply { add(to.index, removeAt(from.index)) } }
    LazyVerticalGrid(
        GridCells.Adaptive(90.dp), Modifier.weight(1f).fillMaxWidth(), grid, contentPadding = PaddingValues(20.dp, 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(order, key = { it.source }) { edit ->
            ReorderableItem(reorder, key = edit.source) { dragging ->
                val on = edit.source in selected
                Column(
                    Modifier.longPressDraggableHandle(onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) })
                        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { selected = if (on) selected - edit.source else selected + edit.source },
                ) {
                    Surface(
                        Modifier.fillMaxWidth().aspectRatio(0.74f), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant,
                        shadowElevation = if (dragging) 12.dp else 1.dp, border = if (on) androidx.compose.foundation.BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
                    ) {
                        Box(Modifier.padding(6.dp), Alignment.Center) {
                            rememberPage(pages, edit.source, 300)?.let { Image(it.asImageBitmap(), "Page ${edit.source + 1}", Modifier.fillMaxSize().rotate(edit.rotation.toFloat())) }
                            Text(
                                "${order.indexOf(edit) + 1}", Modifier.align(Alignment.TopEnd).background(MaterialTheme.colorScheme.primary, CircleShape).padding(horizontal = 9.dp, vertical = 4.dp),
                                color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        }
    }
    if (selected.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Action("Turn right", Icons.AutoMirrored.Rounded.RotateRight) { order = order.map { if (it.source in selected) it.copy(rotation = (it.rotation + 90) % 360) else it } }
            Action("Delete", Icons.Rounded.Delete) {
                if (selected.size >= order.size) vm.say("A PDF needs at least one page")
                else { order = order.filter { it.source !in selected }; selected = emptySet() }
            }
            Action("Clear", Icons.Rounded.Close) { selected = emptySet() }
        }
    }
}
