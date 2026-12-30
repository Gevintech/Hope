package com.xscanner.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xscanner.app.AppViewModel
import com.xscanner.app.BuildConfig
import com.xscanner.app.Screen
import com.xscanner.app.Section
import com.xscanner.app.Sheet
import com.xscanner.app.Tool
import com.xscanner.app.ads.REWARD_MINUTES
import com.xscanner.app.data.Doc
import com.xscanner.app.parsePages
import com.xscanner.app.pages
import com.xscanner.app.pdf.Filter
import com.xscanner.app.pdf.PageSize

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheets(vm: AppViewModel) {
    val sheet = vm.sheet ?: return
    if (vm.busy != null && sheet !is Sheet.Done) return
    ModalBottomSheet({ vm.sheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            when (sheet) {
                is Sheet.Pro -> ProSheet(vm, sheet.tool)
                is Sheet.Password -> PasswordSheet(vm, sheet)
                is Sheet.Options -> OptionsSheet(vm, sheet.tool, sheet.doc, sheet.offered)
                Sheet.Scan -> ScanSheet(vm)
                Sheet.UnfinishedBook -> BookSheet(vm)
                is Sheet.Done -> DoneSheet(vm, sheet)
            }
        }
    }
}

@Composable
private fun Title(title: String, detail: String? = null) {
    Text(title, style = MaterialTheme.typography.titleLarge)
    if (detail != null) Text(detail, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(18.dp))
}

@Composable
private fun MainButton(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().padding(top = 20.dp).height(52.dp), enabled = enabled, shape = RoundedCornerShape(16.dp)) { Text(label) }

@Composable
private fun ScanSheet(vm: AppViewModel) {
    val locked = !proOpen(vm)
    val columns = tileColumns()
    Title("What are you scanning?")
    Tool.entries.filter { it.section == Section.SCAN && it != Tool.OCR }.chunked(columns).forEach { row ->
        Row {
            row.forEach { t -> ToolTile(t, locked, Modifier.weight(1f)) { vm.sheet = null; vm.use(t) } }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    Text("Full book and Many pages keep the camera open, so you can photograph hundreds of pages in one go.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) {
        OutlinedButton({ vm.sheet = null; vm.use(Tool.IMAGE_TO_PDF) }, Modifier.weight(1f).heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) { Text("From gallery") }
        OutlinedButton({ vm.sheet = null; vm.importPdfs() }, Modifier.weight(1f).heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) { Text("Import PDF") }
    }
}

@Composable
private fun BookSheet(vm: AppViewModel) {
    val count by vm.book.pages.collectAsStateWithLifecycle()
    var sure by remember { mutableStateOf(false) }
    Title("Unfinished scan", "${pages(count)} so far. They stay here until you save or delete them.")
    MainButton("Save as PDF") { vm.finishBook() }
    OutlinedButton(vm::resumeBook, Modifier.fillMaxWidth().padding(top = 10.dp).height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("Keep scanning") }
    TextButton({ if (sure) vm.discardBook() else sure = true }, Modifier.fillMaxWidth().padding(top = 4.dp), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
        Text(if (sure) "Tap again to delete ${pages(count)}" else "Delete these pages")
    }
}

@Composable
private fun ProSheet(vm: AppViewModel, tool: Tool?) {
    val activity = LocalActivity.current
    val minutes = proMinutes(vm)
    val plans by vm.premium.plans.collectAsStateWithLifecycle()
    val trial = plans.find { it.trialDays > 0 }
    if (minutes > 0) Title("Pro tools are open", "$minutes minutes left. Watch another ad to go back to $REWARD_MINUTES minutes.")
    else Title(if (tool != null) "${tool.label} is a Pro tool" else "Open Pro tools", if (plans.isEmpty()) "Watch one short ad and every Pro tool is yours for $REWARD_MINUTES minutes." else "Go Premium, or watch one short ad for $REWARD_MINUTES minutes.")
    if (plans.isNotEmpty()) {
        Button({ vm.sheet = null; vm.open(Screen.Premium) }, Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (trial != null) "Try Premium free for ${trial.trialDays} days" else "See Premium plans")
                if (trial != null) Text("${trial.nothing} today, then ${trial.price} a ${if (trial.yearly) "year" else "month"}", style = MaterialTheme.typography.bodySmall)
            }
        }
        OutlinedButton({ activity?.let(vm::watchAd) }, Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 16.dp).heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) {
            Icon(Icons.Rounded.PlayCircle, null)
            Text("Watch an ad", Modifier.padding(start = 10.dp))
        }
    }
    // One column on narrow screens or with large text, so names don't break mid-word.
    val columns = LocalConfiguration.current.let { if (it.screenWidthDp / it.fontScale >= 340) 2 else 1 }
    Tool.entries.filter { it.pro }.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            row.forEach { t ->
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Icon(t.icon, null, Modifier.size(20.dp), tint = t.tint)
                    Text(t.label, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    if (plans.isEmpty()) Button(
        { activity?.let(vm::watchAd) }, Modifier.fillMaxWidth().padding(top = 20.dp).height(52.dp), shape = RoundedCornerShape(16.dp),
    ) {
        Icon(Icons.Rounded.PlayCircle, null)
        Text("Watch ad", Modifier.padding(start = 10.dp))
    }
    TextButton({ vm.sheet = null }, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text("Not now") }
}

@Composable
private fun PasswordField(value: String, label: String, error: String? = null, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth().padding(bottom = 8.dp), label = { Text(label) }, singleLine = true, isError = error != null,
        supportingText = error?.let { { Text(it) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = { IconButton({ visible = !visible }) { Icon(if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (visible) "Hide password" else "Show password") } },
    )
}

@Composable
private fun PasswordSheet(vm: AppViewModel, sheet: Sheet.Password) {
    var password by remember { mutableStateOf("") }
    Title("Enter password", "${sheet.doc.name} is locked.")
    PasswordField(password, "Password", if (sheet.wrong) "That password doesn't open this file" else null) { password = it }
    MainButton("Open", password.isNotEmpty()) { vm.tryPassword(sheet, password) }
}

@Composable
private fun OptionsSheet(vm: AppViewModel, tool: Tool, doc: Doc, offered: Boolean) {
    fun run(action: () -> Unit) { vm.sheet = null; action() }
    when (tool) {
        Tool.LOCK -> {
            var a by remember { mutableStateOf("") }
            var b by remember { mutableStateOf("") }
            Title("Lock PDF", "Nobody can reset this password, including us. Keep it somewhere safe.")
            PasswordField(a, "Password") { a = it }
            PasswordField(b, "Repeat password", if (b.isNotEmpty() && !a.startsWith(b)) "The passwords don't match" else null) { b = it }
            MainButton("Lock", a.isNotEmpty() && a == b) { run { vm.lock(doc, a) } }
        }
        Tool.SPLIT -> {
            var text by remember { mutableStateOf("") }
            val valid = if (doc.pages > 0) parsePages(text, doc.pages) else parsePages(text, 9999)
            Title("Split PDF", if (doc.pages > 0) "${doc.name} has ${pages(doc.pages)}." else null)
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Pages to extract") }, placeholder = { Text("1-3, 5") }, singleLine = true,
                isError = text.isNotBlank() && valid == null, supportingText = { Text(if (text.isNotBlank() && valid == null) "Use page numbers like 1-3, 5" else "These pages become a new PDF.") },
            )
            MainButton("Extract pages", valid != null) { run { vm.extract(doc, valid!!) } }
            OutlinedButton({ run { vm.splitEvery(doc) } }, Modifier.fillMaxWidth().padding(top = 10.dp).height(52.dp), enabled = doc.pages != 1, shape = RoundedCornerShape(16.dp)) { Text("One file per page") }
        }
        Tool.COMPRESS -> {
            val levels = listOf(Triple("Light", "Best quality, good for printing", 2200 to 78), Triple("Balanced", "Clear on any screen", 1600 to 62), Triple("Smallest", "For email and upload limits", 1100 to 45))
            var level by remember { mutableIntStateOf(1) }
            Title("Compress", "Pictures get smaller. Text stays sharp.")
            levels.forEachIndexed { i, (name, detail, _) -> Choice(name, detail, level == i) { level = i } }
            MainButton("Compress") { run { levels[level].third.let { (side, quality) -> vm.compress(doc, side, quality) } } }
        }
        Tool.WATERMARK -> {
            val colors = listOf(Color(0xFF6B7280) to "Gray", Color(0xFFD32F2F) to "Red", Color(0xFF1557C0) to "Blue")
            var text by remember { mutableStateOf("CONFIDENTIAL") }
            var opacity by remember { mutableFloatStateOf(0.25f) }
            var color by remember { mutableStateOf(colors[0].first) }
            var tiled by remember { mutableStateOf(false) }
            Title("Watermark", "Added to every page.")
            OutlinedTextField(text, { text = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Text") }, singleLine = true)
            Text("Strength", Modifier.padding(top = 14.dp), style = MaterialTheme.typography.labelLarge)
            Slider(opacity, { opacity = it }, valueRange = 0.08f..0.7f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                colors.forEach { (c, name) -> Swatch(c, name, color == c) { color = c } }
                Spacer(Modifier.weight(1f))
                FilterChip(tiled, { tiled = !tiled }, { Text("Repeat across page") })
            }
            MainButton("Add watermark", text.isNotBlank()) { run { vm.watermark(doc, text, opacity, color.toArgb(), tiled) } }
        }
        Tool.DIGITAL -> {
            Title("Make a digital copy?", "Printed words become sharp, real text on white paper. Photos, signatures and stamps stay as pictures. Words that aren't clear enough also stay as they are.")
            Row(Modifier.fillMaxWidth().padding(top = 8.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)).padding(14.dp)) {
                Icon(Icons.Rounded.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Your scan is kept. Compare names, numbers and dates with it, because a word can be misread.", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
            }
            MainButton("Make digital copy") { run { if (offered) vm.digitalAfterScan(doc) else vm.digital(doc) } }
            TextButton({ vm.sheet = null }, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text("Keep as a picture") }
        }
        Tool.ENHANCE -> {
            var filter by remember { mutableStateOf(Filter.MAGIC) }
            Title("Enhance scan", "Evens out shadows and whitens the paper.")
            Choice(Filter.MAGIC.label, "Bright paper, strong colors", filter == Filter.MAGIC) { filter = Filter.MAGIC }
            Choice(Filter.GRAY.label, "Soft tones, no color", filter == Filter.GRAY) { filter = Filter.GRAY }
            Choice(Filter.BW.label, "Crisp text, best for faxes and print", filter == Filter.BW) { filter = Filter.BW }
            PictureNote()
            MainButton("Enhance") { run { vm.enhance(doc, filter) } }
        }
        Tool.REMOVE_INK -> {
            Title("Remove handwriting", "Erases blue, red and green pen and keeps black print. Pencil and black pen look like print, so they stay. Color pictures and logos will fade too.")
            PictureNote()
            MainButton("Remove handwriting") { run { vm.removeInk(doc) } }
        }
        Tool.REMOVE_MARK -> {
            Title("Remove watermark", "Clears pale marks behind dark text. Best on text pages: light pictures will fade too. Use it on documents you own or may edit.")
            PictureNote()
            MainButton("Remove watermark") { run { vm.removeMarks(doc) } }
        }
        else -> Unit
    }
}

@Composable
private fun PictureNote() = Row(
    Modifier.fillMaxWidth().padding(top = 8.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)).padding(14.dp),
) {
    Icon(Icons.Rounded.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("Saves a new file made of pictures, so text in it can't be selected.", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun Choice(title: String, detail: String, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .selectable(on, role = Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(on, null)
    Column(Modifier.padding(start = 14.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DoneSheet(vm: AppViewModel, sheet: Sheet.Done) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Icon(Icons.Rounded.CheckCircle, null, Modifier.size(52.dp), tint = Color(0xFF17A857))
    Text(sheet.title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Text(sheet.detail, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    if (sheet.docs.size == 1) MainButton("Open") { vm.sheet = null; vm.openDoc(sheet.docs[0]) }
    OutlinedButton({ vm.sheet = null; vm.share(sheet.docs) }, Modifier.fillMaxWidth().padding(top = 10.dp).height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("Share") }
    TextButton({ vm.sheet = null }, Modifier.padding(top = 4.dp)) { Text("Done") }
}
