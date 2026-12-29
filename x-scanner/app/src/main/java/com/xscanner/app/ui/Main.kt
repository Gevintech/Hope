package com.xscanner.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xscanner.app.AppViewModel
import com.xscanner.app.Screen
import com.xscanner.app.Section
import com.xscanner.app.Sheet
import com.xscanner.app.Tool
import com.xscanner.app.data.Doc
import com.xscanner.app.data.Folder
import com.xscanner.app.data.LibraryState
import kotlinx.coroutines.delay

enum class MainTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home), FILES("Files", Icons.Rounded.Folder), TOOLS("Tools", Icons.Rounded.Widgets)
}

val FolderColors = listOf(0xFF2B87F5, 0xFFE8B400, 0xFF36A852, 0xFFF0575D, 0xFF8562E8, 0xFF10A6A0).map { Color(it) }

/** Minutes of Pro left, refreshed while on screen. Zero when Pro is off. */
@Composable
fun proMinutes(vm: AppViewModel): Int {
    val until by vm.rewards.proUntil.collectAsStateWithLifecycle()
    fun left() = if (vm.rewards.isPro) ((until - System.currentTimeMillis() + 59_999) / 60_000).toInt() else 0
    val minutes by produceState(left(), until) { while (true) { value = left(); delay(5_000) } }
    return minutes
}

@Composable
fun MainTabs(vm: AppViewModel, library: LibraryState, tab: MainTab, active: Boolean, onTab: (MainTab) -> Unit) {
    var searching by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Header(vm, onSearch = { onTab(MainTab.FILES); searching = true })
            when (tab) {
                MainTab.HOME -> HomeTab(vm, library, onTab)
                MainTab.FILES -> FilesTab(vm, library, searching, active) { searching = it }
                MainTab.TOOLS -> ToolsTab(vm)
            }
        }
        BottomNav(tab, onTab, Modifier.align(Alignment.BottomCenter)) { vm.use(Tool.SCAN_DOC) }
    }
}

@Composable
private fun Header(vm: AppViewModel, onSearch: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(buildAnnotatedString {
        withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("X") }
        append(" Scanner")
    }, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 1, autoSize = TextAutoSize.StepBased(10.sp, MaterialTheme.typography.headlineSmall.fontSize))
    val minutes = proMinutes(vm)
    Row(
        Modifier.clip(CircleShape).background(Crown.copy(alpha = 0.14f)).clickable { vm.sheet = Sheet.Pro(null) }
            .semantics { contentDescription = if (minutes > 0) "Pro tools open, $minutes minutes left" else "Open Pro tools" }
            .heightIn(min = 40.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.WorkspacePremium, null, Modifier.size(20.dp), tint = Crown)
        Text(if (minutes > 0) "$minutes min" else "Pro", Modifier.padding(start = 5.dp), style = MaterialTheme.typography.labelLarge)
    }
    IconButton(onSearch) { Icon(Icons.Rounded.Search, "Search files") }
    IconButton({ vm.open(Screen.Settings) }) { Icon(Icons.Rounded.Settings, "Settings") }
}

@Composable
private fun BottomNav(tab: MainTab, onTab: (MainTab) -> Unit, modifier: Modifier, onScan: () -> Unit) = Row(
    modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Row(
        Modifier.weight(1f).shadow(10.dp, CircleShape, spotColor = Color(0x552A4A80)).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape).padding(5.dp),
    ) {
        MainTab.entries.forEach { t ->
            val on = t == tab
            val color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            Column(
                Modifier.weight(1f).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .selectable(on, role = Role.Tab) { onTab(t) }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(t.icon, null, Modifier.size(22.dp), tint = color)
                Text(t.label, style = MaterialTheme.typography.labelSmall, color = color)
            }
        }
    }
    Spacer(Modifier.width(14.dp))
    FloatingActionButton(onScan, Modifier.size(62.dp), shape = CircleShape, containerColor = MaterialTheme.colorScheme.primary) {
        Icon(Icons.Rounded.PhotoCamera, "Scan a document", Modifier.size(27.dp))
    }
}

private val navSpace = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 130.dp)

@Composable
private fun HomeTab(vm: AppViewModel, library: LibraryState, onTab: (MainTab) -> Unit) {
    val columns = tileColumns()
    val quick = listOf(Tool.SCAN_DOC, Tool.ID_CARD, Tool.IMAGE_TO_PDF, Tool.OCR, Tool.MERGE, Tool.SIGN, Tool.COMPRESS)
    val locked = proMinutes(vm) == 0
    val recent = remember(library.docs) { library.docs.sortedByDescending { it.modified }.take(8) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = navSpace, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(24.dp)).padding(horizontal = 8.dp, vertical = 10.dp)) {
                // The empty slot after the last tool holds "All tools".
                (quick + null).chunked(columns).forEach { row ->
                    Row {
                        row.forEach { t ->
                            if (t != null) ToolTile(t, locked, Modifier.weight(1f)) { vm.use(t) }
                            else Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { onTab(MainTab.TOOLS) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(54.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.MoreHoriz, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text("All tools", style = MaterialTheme.typography.labelMedium, minLines = 2)
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Recent", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (recent.isNotEmpty()) TextButton({ onTab(MainTab.FILES) }) { Text("See all") }
            }
        }
        if (recent.isEmpty()) item {
            Empty(Icons.Rounded.DocumentScanner, "Scan your first document", "Point the camera at a page and the edges are found for you.") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ vm.use(Tool.SCAN_DOC) }) { Text("Scan") }
                    OutlinedButton(vm::importPdfs) { Text("Import PDF") }
                }
            }
        }
        items(recent, key = { it.id }) { doc -> DocRow(vm, doc, onClick = { vm.openDoc(doc) }) { DocMenu(vm, doc, library.folders) } }
    }
}

@Composable
private fun ToolsTab(vm: AppViewModel) {
    val columns = tileColumns()
    val locked = proMinutes(vm) == 0
    LazyColumn(Modifier.fillMaxSize(), contentPadding = navSpace, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(Section.entries.toList()) { section ->
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(24.dp)).padding(horizontal = 8.dp, vertical = 14.dp)) {
                Text(section.title, Modifier.padding(start = 12.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium)
                Tool.entries.filter { it.section == section }.chunked(columns).forEach { row ->
                    Row {
                        row.forEach { t -> ToolTile(t, locked, Modifier.weight(1f)) { vm.use(t) } }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

private enum class FileTab(val label: String) { ALL("All files"), FOLDERS("Folders"), FAVORITES("Favorites") }
enum class Sort(val label: String, val by: Comparator<Doc>) {
    NEWEST("Newest first", compareByDescending { it.modified }),
    OLDEST("Oldest first", compareBy { it.modified }),
    NAME("Name", compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }),
    SIZE("Largest first", compareByDescending { it.size }),
}

@Composable
private fun FilesTab(vm: AppViewModel, library: LibraryState, searching: Boolean, active: Boolean, onSearching: (Boolean) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(FileTab.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    if (searching) {
        BackHandler(active) { onSearching(false); query = "" }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).focusRequester(focus),
            placeholder = { Text("Search by name") }, singleLine = true, shape = CircleShape,
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { IconButton({ onSearching(false); query = "" }) { Icon(Icons.Rounded.Close, "Close search") } },
        )
        val hits = library.docs.filter { it.name.contains(query.trim(), ignoreCase = true) }
        DocList(vm, hits, library.folders, "Nothing found", "Try another word from the file name.")
        return
    }
    PrimaryTabRow(tab.ordinal, containerColor = Color.Transparent, divider = {}) {
        FileTab.entries.forEach { t -> Tab(t == tab, { tab = t }, text = { Text(t.label, maxLines = 1) }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    when (tab) {
        FileTab.ALL -> DocList(vm, library.docs, library.folders, "No files yet", "Scan something or import a PDF to get started.")
        FileTab.FAVORITES -> DocList(vm, library.docs.filter { it.favorite }, library.folders, "No favorites yet", "Star a file from its menu to keep it here.")
        FileTab.FOLDERS -> FolderGrid(vm, library)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocList(vm: AppViewModel, docs: List<Doc>, folders: List<Folder>, emptyTitle: String, emptyDetail: String, folderId: String? = null) {
    var sort by rememberSaveable { mutableStateOf(Sort.NEWEST) }
    var grid by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var moving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val sorted = remember(docs, sort) { docs.sortedWith(sort.by) }
    val chosen = sorted.filter { it.id in selection }
    fun toggle(d: Doc) { selection = if (d.id in selection) selection - d.id else selection + d.id }
    fun tap(d: Doc) = if (selection.isEmpty()) vm.openDoc(d) else toggle(d)

    BackHandler(chosen.isNotEmpty()) { selection = emptySet() }
    if (moving) MoveDialog(folders, { moving = false }) { vm.move(chosen, it); selection = emptySet() }
    if (deleting) ConfirmDialog("Delete ${if (chosen.size == 1) "this file" else "${chosen.size} files"}?", "This can't be undone.", "Delete", { deleting = false }) { vm.delete(chosen); selection = emptySet() }

    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (chosen.isNotEmpty()) {
                IconButton({ selection = emptySet() }) { Icon(Icons.Rounded.Close, "Clear selection") }
                Text("${chosen.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                IconButton({ vm.share(chosen) }) { Icon(Icons.Rounded.Share, "Share") }
                IconButton({ moving = true }) { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, "Move to folder") }
                IconButton({ deleting = true }) { Icon(Icons.Rounded.Delete, "Delete") }
            } else {
                Text(if (docs.size == 1) "1 file" else "${docs.size} files", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                IconButton(vm::importPdfs) { Icon(Icons.Rounded.FileOpen, "Import PDF") }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Sort") }
                    DropdownMenu(menu, { menu = false }) {
                        Sort.entries.forEach { s -> DropdownMenuItem({ Text(s.label) }, { sort = s; menu = false }, trailingIcon = { if (s == sort) Icon(Icons.Rounded.Check, "Selected") }) }
                    }
                }
                IconButton({ grid = !grid }) { Icon(if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, if (grid) "Show as list" else "Show as grid") }
            }
        }
        if (docs.isEmpty()) Empty(Icons.Rounded.Description, emptyTitle, emptyDetail) {
            if (folderId != null) Button({ vm.scan(folderId = folderId) }) { Text("Scan into this folder") }
        }
        else LazyVerticalGrid(
            if (grid) GridCells.Adaptive(150.dp) else GridCells.Fixed(1), Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 0.dp, 20.dp, 130.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(sorted, key = { it.id }) { doc ->
                val selected = if (selection.isEmpty()) null else doc.id in selection
                if (!grid) DocRow(vm, doc, selected, { toggle(doc) }, { tap(doc) }) { DocMenu(vm, doc, folders) }
                else Column(
                    Modifier.clip(RoundedCornerShape(18.dp)).background(if (selected == true) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                        .combinedClickable(onLongClick = { toggle(doc) }) { tap(doc) }.padding(10.dp),
                ) {
                    Thumb(vm, doc, Modifier.fillMaxWidth().aspectRatio(0.85f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(doc.name, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (selected != null) Checkbox(selected, null, Modifier.padding(12.dp)) else DocMenu(vm, doc, folders)
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderGrid(vm: AppViewModel, library: LibraryState) {
    var editing by remember { mutableStateOf<Folder?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Folder?>(null) }
    if (creating) FolderDialog(null, { creating = false }) { n, c -> vm.saveFolder(null, n, c) }
    editing?.let { f -> FolderDialog(f, { editing = null }) { n, c -> vm.saveFolder(f, n, c) } }
    deleting?.let { f -> ConfirmDialog("Delete ${f.name}?", "The files inside move to All files. None are deleted.", "Delete folder", { deleting = null }) { vm.deleteFolder(f) } }

    LazyVerticalGrid(
        GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 16.dp, 20.dp, 130.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Button({ creating = true }, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Rounded.CreateNewFolder, null)
                Text("New folder", Modifier.padding(start = 10.dp))
            }
        }
        if (library.folders.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Empty(Icons.Rounded.FolderOpen, "Keep things together", "Make folders for work, receipts, IDs or anything else.")
        }
        items(library.folders, key = { it.id }) { folder ->
            val color = FolderColors[folder.color.mod(FolderColors.size)]
            val count = library.docs.count { it.folderId == folder.id }
            var menu by remember { mutableStateOf(false) }
            Column(
                Modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).background(color.copy(alpha = 0.08f))
                    .clickable { vm.open(Screen.FolderView(folder.id)) }.padding(start = 16.dp, bottom = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, null, Modifier.weight(1f).wrapContentWidth(Alignment.Start).padding(top = 10.dp).size(50.dp), tint = color)
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Options for ${folder.name}") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Edit") }, { menu = false; editing = folder })
                            DropdownMenuItem({ Text("Delete") }, { menu = false; deleting = folder })
                        }
                    }
                }
                Text(folder.name, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (count == 1) "1 file" else "$count files", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun FolderScreen(vm: AppViewModel, library: LibraryState, folder: Folder) = Column(Modifier.fillMaxSize()) {
    Bar(folder.name, vm::back) { IconButton({ vm.scan(folderId = folder.id) }) { Icon(Icons.Rounded.PhotoCamera, "Scan into this folder") } }
    DocList(vm, library.docs.filter { it.folderId == folder.id }, library.folders, "This folder is empty", "Scan straight into it, or move files here from their menu.", folder.id)
}

@Composable
private fun FolderDialog(folder: Folder?, onDismiss: () -> Unit, onSave: (String, Int) -> Unit) {
    var color by remember { mutableIntStateOf(folder?.color ?: 0) }
    NameDialog(if (folder == null) "New folder" else "Edit folder", folder?.name.orEmpty(), if (folder == null) "Create" else "Save", onDismiss, extra = {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            FolderColors.forEachIndexed { i, c ->
                Box(
                    Modifier.size(38.dp).clip(CircleShape).selectable(color == i, role = Role.RadioButton) { color = i }
                        .semantics { contentDescription = listOf("Blue", "Yellow", "Green", "Red", "Purple", "Teal")[i] }
                        .border(2.dp, if (color == i) c else Color.Transparent, CircleShape).padding(5.dp).background(c, CircleShape),
                )
            }
        }
    }) { onSave(it, color) }
}

@Composable
fun MoveDialog(folders: List<Folder>, onDismiss: () -> Unit, onMove: (String?) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Move to") },
    text = {
        LazyColumn {
            item { MoveRow("All files (no folder)", MaterialTheme.colorScheme.outline) { onMove(null); onDismiss() } }
            items(folders) { f -> MoveRow(f.name, FolderColors[f.color.mod(FolderColors.size)]) { onMove(f.id); onDismiss() } }
        }
    },
    confirmButton = { TextButton(onDismiss) { Text("Cancel") } },
)

@Composable
private fun MoveRow(name: String, color: Color, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(Icons.Rounded.Folder, null, tint = color)
    Text(name, Modifier.padding(start = 14.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
fun DocMenu(vm: AppViewModel, doc: Doc, folders: List<Folder>) {
    var open by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    if (renaming) NameDialog("Rename", doc.name, "Rename", { renaming = false }) { vm.rename(doc, it) }
    if (moving) MoveDialog(folders, { moving = false }) { vm.move(listOf(doc), it) }
    if (deleting) ConfirmDialog("Delete ${doc.name}?", "This can't be undone.", "Delete", { deleting = false }) { vm.delete(listOf(doc)) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, "Options for ${doc.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        DropdownMenu(open, { open = false }) {
            @Composable fun entry(label: String, icon: ImageVector, action: () -> Unit) =
                DropdownMenuItem({ Text(label) }, { open = false; action() }, leadingIcon = { Icon(icon, null) })
            entry("Share", Icons.Rounded.Share) { vm.share(listOf(doc)) }
            entry("Save to phone", Icons.Rounded.SaveAlt) { vm.saveCopy(doc) }
            entry(if (doc.favorite) "Remove favorite" else "Add to favorites", Icons.Rounded.Star) { vm.toggleFavorite(doc) }
            entry("Rename", Icons.Rounded.Edit) { renaming = true }
            entry("Move to folder", Icons.AutoMirrored.Rounded.DriveFileMove) { moving = true }
            entry("Delete", Icons.Rounded.Delete) { deleting = true }
        }
    }
}

/** Chooses the input for a tool: one document, or several in order for merging. */
@Composable
fun PickScreen(vm: AppViewModel, library: LibraryState, tool: Tool) {
    val many = tool == Tool.MERGE
    var picked by remember { mutableStateOf(emptyList<String>()) }
    val docs = remember(library.docs) { library.docs.sortedByDescending { it.modified } }
    Column(Modifier.fillMaxSize()) {
        Bar(tool.label, vm::back) {
            if (tool == Tool.OCR) TextButton(vm::readPhoto) { Text("From photo") }
            TextButton(vm::importPdfs) { Text("Import PDF") }
        }
        Text(
            if (many) "Choose files in the order you want them joined." else "Choose a file.",
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
        )
        if (docs.isEmpty()) Empty(Icons.Rounded.Description, "No files yet", "Import a PDF from your phone, or scan a page first.") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(vm::importPdfs) { Text("Import PDF") }
                OutlinedButton({ vm.scan() }) { Text("Scan") }
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(20.dp, 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(docs, key = { it.id }) { doc ->
                val at = picked.indexOf(doc.id)
                DocRow(vm, doc, onClick = {
                    if (!many) vm.choose(tool, listOf(doc)) else picked = if (at >= 0) picked - doc.id else picked + doc.id
                }) {
                    if (many) Box(
                        Modifier.size(28.dp).background(if (at >= 0) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
                            .border(2.dp, if (at >= 0) Color.Transparent else MaterialTheme.colorScheme.outline, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { if (at >= 0) Text("${at + 1}", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
        if (many) Button(
            { vm.choose(tool, picked.mapNotNull { id -> docs.find { it.id == id } }) }, Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp).height(52.dp), enabled = picked.size >= 2,
        ) { Text(if (picked.size < 2) "Choose at least 2 files" else "Merge ${picked.size} files") }
    }
}
