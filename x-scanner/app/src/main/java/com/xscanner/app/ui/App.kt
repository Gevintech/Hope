package com.xscanner.app.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.xscanner.app.AppViewModel
import com.xscanner.app.BuildConfig
import com.xscanner.app.Request
import com.xscanner.app.Screen
import java.io.File

@Composable
fun App(vm: AppViewModel) {
    val snackbar = remember { SnackbarHostState() }
    Launchers(vm)
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it) } }

    val plans by vm.premium.plans.collectAsStateWithLifecycle()
    LaunchedEffect(plans.any { it.trialDays > 0 }, vm.hidden) { if (plans.any { it.trialDays > 0 }) vm.suggestTrial() }

    val library by vm.state.collectAsStateWithLifecycle()
    val screen = vm.stack.lastOrNull()
    var tab by rememberSaveable { mutableStateOf(MainTab.HOME) }
    BackHandler(vm.busy != null || screen != null || tab != MainTab.HOME) {
        when {
            vm.busy != null -> Unit // Let the current job finish.
            screen != null -> vm.back()
            else -> tab = MainTab.HOME
        }
    }

    // Closing a document or a result is a natural break. Starting, leaving and returning to the app never are.
    val activity = LocalActivity.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var last by remember { mutableStateOf<Screen?>(null) }
    LaunchedEffect(screen) {
        val closed = last
        last = screen
        val work = closed is Screen.Viewer || closed is Screen.TextResult || closed is Screen.FolderView
        if (screen == null && work && activity != null && lifecycle.currentState == androidx.lifecycle.Lifecycle.State.RESUMED) vm.breather(activity)
    }

    // A document can be deleted while a screen for it is still on the stack.
    val gone = when (screen) {
        is Screen.Viewer -> library.docs.none { it.id == screen.docId }
        is Screen.Arrange -> library.docs.none { it.id == screen.docId }
        is Screen.Sign -> library.docs.none { it.id == screen.docId }
        is Screen.Markup -> library.docs.none { it.id == screen.docId }
        is Screen.PlaceImage -> library.docs.none { it.id == screen.docId }
        is Screen.FolderView -> library.folders.none { it.id == screen.folderId }
        else -> false
    }
    LaunchedEffect(gone, screen) { if (gone) vm.back() }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Under the lock the screens stay composed, which keeps unsaved edits, but can't be read out.
        Box(if (vm.hidden) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            // The tabs stay composed under other screens, which keeps their scroll position.
            MainTabs(vm, library, tab, active = screen == null) { tab = it }
            if (screen != null && !gone) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                when (screen) {
                    is Screen.Viewer -> ViewerScreen(vm, library.docs.first { it.id == screen.docId }, library.folders)
                    is Screen.Arrange -> ArrangeScreen(vm, library.docs.first { it.id == screen.docId })
                    is Screen.Sign -> SignScreen(vm, library.docs.first { it.id == screen.docId })
                    is Screen.Markup -> MarkupScreen(vm, library.docs.first { it.id == screen.docId }, screen.start)
                    is Screen.PlaceImage -> PlaceImageScreen(vm, library.docs.first { it.id == screen.docId }, screen.image)
                    is Screen.FolderView -> FolderScreen(vm, library, library.folders.first { it.id == screen.folderId })
                    is Screen.Pick -> PickScreen(vm, library, screen.tool)
                    is Screen.Crop -> CropScreen(vm, screen.photo)
                    is Screen.Book -> BookScreen(vm, screen.spread)
                    is Screen.IdPhoto -> IdPhotoScreen(vm, screen.photo)
                    is Screen.TextResult -> TextScreen(vm, screen)
                    Screen.Settings -> SettingsScreen(vm)
                    Screen.Premium -> PremiumScreen(vm)
                }
            }
            if (!vm.hidden) Sheets(vm)
        } }
        vm.busy?.let { BusyOverlay(it) }
        if (vm.hidden) LockScreen(vm)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 88.dp))
    }
}

@Composable
private fun BusyOverlay(label: String) = Box(
    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(remember { MutableInteractionSource() }, null) {},
    contentAlignment = Alignment.Center,
) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
            Text(label, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** Turns the view model's requests into activity launches. Lives at the root so results always have a receiver. */
@Composable
private fun Launchers(vm: AppViewModel) {
    val activity = LocalActivity.current ?: return
    var photoPath by rememberSaveable { mutableStateOf<String?>(null) }

    val scanner = rememberLauncherForActivityResult(StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            vm.scanned(GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pages.orEmpty().map { it.imageUri })
        }
    }
    val camera = rememberLauncherForActivityResult(TakePicture()) { ok ->
        val photo = photoPath?.let(::File)
        photoPath = null
        if (ok && photo != null) vm.photoForCrop(photo) else { photo?.delete(); vm.cameraClosed() }
    }
    val images = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { vm.imagesPicked(it) }
    val photo = rememberLauncherForActivityResult(PickVisualMedia()) { vm.photoPicked(it) }
    val pdfs = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) vm.pdfsPicked(it) }
    val saveCopy = rememberLauncherForActivityResult(CreateDocument("application/pdf")) { vm.copyLocationPicked(it) }
    val saveBackup = rememberLauncherForActivityResult(CreateDocument("application/zip")) { vm.backupLocationPicked(it) }

    val allowCamera = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        if (ok) vm.takePhoto() else { photoPath = null; vm.say("Allow the camera in your phone's settings to scan"); vm.cameraClosed() }
    }

    fun plainCamera() {
        val file = File(File(activity.cacheDir, "camera").apply { mkdirs() }, "${System.currentTimeMillis()}.jpg")
        photoPath = file.path
        val uri: Uri = FileProvider.getUriForFile(activity, "${BuildConfig.APPLICATION_ID}.files", file)
        // Android refuses the camera app to apps that declare the permission but don't hold it.
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return allowCamera.launch(Manifest.permission.CAMERA)
        try { camera.launch(uri) } catch (e: ActivityNotFoundException) { vm.say("This device has no camera app") }
    }

    LaunchedEffect(Unit) {
        vm.requests.collect { request ->
            try {
                when (request) {
                    is Request.Scan -> {
                        val options = GmsDocumentScannerOptions.Builder()
                            .setPageLimit(request.pageLimit)
                            .setGalleryImportAllowed(true)
                            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                            .build()
                        GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                            // Tied to the activity: an answer that comes after it has closed is dropped.
                            .addOnSuccessListener(activity) { scanner.launch(IntentSenderRequest.Builder(it).build()) }
                            .addOnFailureListener(activity) { plainCamera() } // No Google Play services, or too little memory.
                    }
                    Request.Camera -> plainCamera()
                    Request.PickImages -> images.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                    Request.PickPhoto -> photo.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                    Request.PickPdfs -> pdfs.launch(arrayOf("application/pdf"))
                    is Request.SaveCopy -> saveCopy.launch(request.name)
                    is Request.SaveBackup -> saveBackup.launch(request.name)
                    is Request.Start -> activity.startActivity(request.intent)
                }
            } catch (e: ActivityNotFoundException) {
                vm.say("No app on this device can do that")
            } catch (e: SecurityException) {
                vm.say("Your phone didn't allow that")
            }
        }
    }
}
