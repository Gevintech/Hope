package com.xscanner.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.MediaActionSound
import android.net.Uri
import android.util.Log
import android.util.Size
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.xscanner.app.AppViewModel
import com.xscanner.app.data.BookOptions
import com.xscanner.app.data.BookScan
import com.xscanner.app.pages
import kotlinx.coroutines.delay

/** Seconds between photos when the camera shoots by itself. */
private val Intervals = listOf(0, 3, 5, 8)

/** A camera that keeps going: one tap, or no tap at all, for each page or spread. */
@Composable
fun BookScreen(vm: AppViewModel, startWithSpread: Boolean) {
    val activity = LocalActivity.current ?: return
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        allowed = ok
        // Android stops showing the question after a second refusal; only its own settings can undo that.
        refused = !ok && !activity.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
    }
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(state) { if (state == Lifecycle.State.RESUMED) allowed = ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
    if (allowed) return Shooting(vm, startWithSpread)
    Column(Modifier.fillMaxSize()) {
        Bar("Scan many pages", vm::back)
        Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Allow the camera to scan pages one after another. Photos stay on this phone.", Modifier.padding(top = 16.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            Button({
                if (refused) activity.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
                else ask.launch(Manifest.permission.CAMERA)
            }, Modifier.padding(top = 20.dp)) { Text(if (refused) "Open phone settings" else "Allow camera") }
        }
    }
}

@Composable
private fun Shooting(vm: AppViewModel, startWithSpread: Boolean) {
    val activity = LocalActivity.current!!
    val owner = LocalLifecycleOwner.current
    val count by vm.book.pages.collectAsStateWithLifecycle()
    var spread by rememberSaveable { mutableStateOf(startWithSpread) }
    var clean by rememberSaveable { mutableStateOf(true) }
    var interval by rememberSaveable { mutableIntStateOf(0) }
    var torch by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var taking by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    val sound = remember { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) } }
    val view = remember { PreviewView(activity).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val fourByThree = remember { AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY }
    val capture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            // 12 megapixels is plenty for print. Some phones would otherwise deliver 50 or more.
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(fourByThree).setResolutionStrategy(ResolutionStrategy(Size(4032, 3024), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
            .build()
    }

    DisposableEffect(Unit) {
        val before = activity.requestedOrientation
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity.requestedOrientation = before
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            sound.release()
        }
    }
    LaunchedEffect(owner) {
        var provider: ProcessCameraProvider? = null
        try {
            provider = ProcessCameraProvider.awaitInstance(activity)
            val preview = Preview.Builder().setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(fourByThree).build()).build()
            preview.surfaceProvider = view.surfaceProvider
            provider.unbindAll()
            camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
            kotlinx.coroutines.awaitCancellation()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Book", "Camera didn't start", e)
            vm.say("The camera couldn't be opened. Close other camera apps and try again.")
        } finally {
            provider?.unbindAll()
        }
    }

    fun shoot() {
        if (taking || camera == null || vm.busy != null) return
        taking = true
        val file = vm.book.newPhoto()
        val options = BookOptions(spread, clean)
        capture.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(activity), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                taking = false
                flash = true
                runCatching { sound.play(MediaActionSound.SHUTTER_CLICK) }
                vm.pageTaken(file, options)
            }

            override fun onError(e: ImageCaptureException) {
                Log.w("Book", "Photo failed", e)
                taking = false
                interval = 0
                file.delete()
                vm.say("That photo couldn't be saved. Is storage full?")
            }
        })
    }
    LaunchedEffect(flash) { if (flash) { delay(110); flash = false } }

    // Hands-free: count down, shoot, and give the reader time to turn the page.
    val lifecycle by owner.lifecycle.currentStateAsState()
    val running = interval > 0 && camera != null && lifecycle == Lifecycle.State.RESUMED && vm.sheet == null && vm.busy == null && !vm.hidden
    LaunchedEffect(running, interval) {
        countdown = 0
        while (running) {
            for (s in interval downTo 1) { countdown = s; delay(1000) }
            countdown = 0
            shoot()
            while (taking) delay(50)
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(vm::back) { Icon(Icons.Rounded.Close, "Close") }
                Text(if (count == 0) "Scan many pages" else pages(count), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                if (camera?.cameraInfo?.hasFlashUnit() == true) IconButton({ torch = !torch; camera?.cameraControl?.enableTorch(torch) }) { Icon(if (torch) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff, if (torch) "Turn light off" else "Turn light on") }
                else Spacer(Modifier.size(48.dp))
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                // Large screens may ignore the request for portrait, and then the picture is wide too.
                val ratio = if (activity.resources.configuration.screenWidthDp > activity.resources.configuration.screenHeightDp) 4f / 3 else 3f / 4
                val w = minOf(maxWidth, maxHeight * ratio)
                Box(Modifier.size(w, w / ratio)) {
                    AndroidView({ view.apply {
                        setOnTouchListener { v, e ->
                            if (e.action == MotionEvent.ACTION_UP) {
                                camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(meteringPointFactory.createPoint(e.x, e.y)).build())
                                v.performClick()
                            }
                            true
                        }
                    } }, Modifier.fillMaxSize())
                    Guide(spread, ratio < 1)
                    if (countdown > 0) Text("$countdown", Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.45f), CircleShape).padding(horizontal = 26.dp, vertical = 14.dp), style = MaterialTheme.typography.headlineSmall)
                    if (flash) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.7f)))
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
                Toggle("Two pages", spread) { spread = !spread }
                Toggle(if (interval == 0) "Hands-free" else "Every $interval s", interval > 0) { interval = Intervals[(Intervals.indexOf(interval) + 1) % Intervals.size] }
                Toggle("Clean up", clean) { clean = !clean }
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    IconButton(vm.book::undo, enabled = count > 0 && !taking) { Icon(Icons.AutoMirrored.Rounded.Undo, "Remove last photo", tint = if (count > 0) Color.White else Color.Gray) }
                }
                Box(
                    Modifier.size(74.dp).clip(CircleShape).clickable(role = Role.Button, onClick = ::shoot).semantics { contentDescription = "Take photo" }
                        .border(4.dp, Color.White, CircleShape).padding(8.dp).background(if (taking) Color.Gray else Color.White, CircleShape),
                )
                Box(Modifier.weight(1f), Alignment.CenterEnd) {
                    Button({ interval = 0; vm.finishBook() }, enabled = count > 0 && !taking, colors = ButtonDefaults.buttonColors(disabledContainerColor = Color.DarkGray, disabledContentColor = Color.LightGray)) { Text("Done") }
                }
            }
        }
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, onClick: () -> Unit) = FilterChip(
    on, onClick, { Text(label) },
    colors = FilterChipDefaults.filterChipColors(labelColor = Color.White, selectedContainerColor = Color.White, selectedLabelColor = Color.Black),
)

/** The frame pages must fit in. For a spread held upright, the phone is turned with its top to the left. */
@Composable
private fun Guide(spread: Boolean, tall: Boolean) = Box(Modifier.fillMaxSize()) {
    Canvas(Modifier.fillMaxSize()) {
        val m = BookScan.MARGIN
        val dash = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))
        // White on a dark edge, so the frame shows on white paper too.
        listOf(Color.Black.copy(alpha = 0.55f) to 5.dp.toPx(), Color.White to 2.dp.toPx()).forEach { (color, width) ->
            drawRect(color, Offset(size.width * m, size.height * m), androidx.compose.ui.geometry.Size(size.width * (1 - 2 * m), size.height * (1 - 2 * m)), style = Stroke(width))
            if (spread) {
                if (tall) drawLine(color, Offset(size.width * m, size.height / 2), Offset(size.width * (1 - m), size.height / 2), width, pathEffect = dash)
                else drawLine(color, Offset(size.width / 2, size.height * m), Offset(size.width / 2, size.height * (1 - m)), width, pathEffect = dash)
            }
        }
    }
    if (spread) {
        val pages = listOf("Left page", "Right page")
        if (tall) Column(Modifier.fillMaxSize()) { pages.forEach { Tag(it, Modifier.weight(1f).fillMaxWidth(), 90f) } }
        else Row(Modifier.fillMaxSize()) { pages.forEach { Tag(it, Modifier.weight(1f).fillMaxHeight(), 0f) } }
    }
}

@Composable
private fun Tag(text: String, modifier: Modifier, turn: Float) = Box(modifier, Alignment.Center) {
    Text(text, Modifier.rotate(turn).background(Color.Black.copy(alpha = 0.4f), CircleShape).padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
}
