package com.xscanner.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xscanner.app.AppViewModel
import com.xscanner.app.Tool
import com.xscanner.app.data.Doc
import com.xscanner.app.pages
import com.xscanner.app.size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Bar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) = TopAppBar(
    title = { Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
    actions = actions,
    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
)

/** Tools per row: fewer on narrow screens or with large text, so names don't break mid-word. */
@Composable
fun tileColumns() = LocalConfiguration.current.let { it.screenWidthDp / it.fontScale }.let { if (it >= 310) 4 else if (it >= 230) 3 else 2 }

@Composable
fun ToolTile(tool: Tool, locked: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = tool.label, onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Box(Modifier.size(54.dp).background(tool.tint.copy(alpha = 0.13f), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                Icon(tool.icon, null, Modifier.size(26.dp), tint = tool.tint)
            }
            if (tool.pro && locked) {
                Box(Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).size(20.dp).background(Crown, CircleShape).border(2.dp, MaterialTheme.colorScheme.surfaceContainer, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.WorkspacePremium, "Pro", Modifier.size(12.dp), tint = Color.White)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(tool.label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun rememberThumb(vm: AppViewModel, doc: Doc): Bitmap? = produceState<Bitmap?>(null, doc.id, doc.modified, doc.locked) {
    value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(vm.thumb(doc).path) }
}.value

@Composable
fun Thumb(vm: AppViewModel, doc: Doc, modifier: Modifier) {
    val bitmap = rememberThumb(vm, doc)
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(if (doc.locked) MaterialTheme.colorScheme.surfaceVariant else Color.White)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (doc.locked) Icon(Icons.Rounded.Lock, "Locked", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
    }
}

@Composable
fun docDetails(doc: Doc): String {
    val context = LocalContext.current
    val date = DateUtils.formatDateTime(context, doc.modified, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
    return "$date  ·  ${if (doc.locked) "Locked" else pages(doc.pages)}  ·  ${size(doc.size)}"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocRow(vm: AppViewModel, doc: Doc, selected: Boolean? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (selected == true) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(onLongClick = onLongClick, onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumb(vm, doc, Modifier.size(50.dp, 64.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(doc.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (doc.favorite) Icon(Icons.Rounded.Star, "Favorite", Modifier.padding(start = 6.dp).size(16.dp), tint = Color(0xFFF2A900))
            }
            Spacer(Modifier.height(3.dp))
            Text(docDetails(doc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected != null) Checkbox(selected, null, Modifier.padding(8.dp)) else trailing()
    }
}

@Composable
fun Empty(icon: ImageVector, title: String, detail: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) = Column(
    modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.outline)
    Spacer(Modifier.height(14.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Spacer(Modifier.height(4.dp))
    Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    if (action != null) { Spacer(Modifier.height(16.dp)); action() }
}

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, extra: @Composable () -> Unit = {}, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(name, { name = it.take(100) }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
                extra()
            }
        },
        confirmButton = { TextButton({ onConfirm(name); onDismiss() }, enabled = name.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ConfirmDialog(title: String, detail: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(detail) },
    confirmButton = { TextButton({ onConfirm(); onDismiss() }) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
)
