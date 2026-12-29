@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.darlex.workspace.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.Settings
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import android.util.Log
import androidx.lifecycle.LifecycleOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.TaskSoundController
import app.darlex.workspace.TaskSoundEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.concurrent.ExecutionException
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/**
 * Solar 2.7.2 — custom in-app camera screen ("The screen for taking a photo should not be from
 * the operating system, but from the user interface, and the design should match the user
 * interface.").
 *
 * Everything is drawn in Solar's flat, borderless, shadow-free rounded language:
 *  - edge-to-edge `pal.bg` canvas with status/navigation insets respected;
 *  - floating top bar: Close circle (Solar ×), centered status capsule ("Camera" / "Preview" /
 *    "Front" / "Flash on"), right Flash pill (Off → Auto → On, hidden when there is no flash);
 *  - large 28 dp rounded viewfinder card hosting CameraX `PreviewView` (FILL_CENTER) with
 *    pinch-to-zoom and tap-to-focus coral reticle that fades out in a coroutine;
 *  - floating bottom bar: Gallery circle (closes the camera and opens Solar's photo picker),
 *    coral #FF6D4D tactile shutter inside a flat outer ring, Switch camera circle;
 *  - in-app review in the very same 28 dp card: the captured JPEG is rotated by EXIF
 *    orientation (and mirrored for front-camera preview), and the bottom bar swaps to flat
 *    gray "Retake" + solid coral "Use photo" pills. "Use photo" hands the JPEG to the existing
 *    Solar attachment pipeline (`ImageIo.importImageFile` → `vm.addImageAttachment`) and
 *    closes with zero toast/notice popup;
 *  - calm flat cards for permission (request → denied: Try again / Open settings / Close) and
 *    camera errors (Upload photo shortcut + Try again) instead of crashing;
 *  - lifecycle-safe CameraX binding on `LocalLifecycleOwner`, unbind + temp-file cleanup on
 *    dispose, and Back handling (review → live, live/fallback → close).
 *
 * No system camera intent launcher is used anywhere: the OS camera app never opens.
 */
@Composable
fun InAppCameraScreen(
    vm: DarlexViewModel,
    onClose: () -> Unit,
    onOpenGallery: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // ----- state --------------------------------------------------------------
    var state by remember {
        mutableStateOf(
            CameraEntry.initialState(
                hasCameraPermission = hasCameraPermission(ctx),
                hasAnyCamera = hasAnyCamera(ctx)
            )
        )
    }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var captureError by remember { mutableStateOf<String?>(null) }
    var pendingPhoto by remember { mutableStateOf<File?>(null) }
    var capturedWithFront by remember { mutableStateOf(false) }
    var reviewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var importing by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var reticleTick by remember { mutableIntStateOf(0) }
    val reticleAlpha = remember { Animatable(0f) }
    val reticleHalfPx = with(density) { 28.dp.toPx() }

    // ----- permission ---------------------------------------------------------
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        state = state.onPermissionResult(granted)
    }
    LaunchedEffect(state.phase) {
        if (state.phase == CameraPhase.PERMISSION) {
            try {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            } catch (_: Throwable) {
                state = state.onPermissionResult(false)
            }
        }
    }
    // Coming back from Android Settings: if the permission was switched on, go live at once.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = hasCameraPermission(ctx)
                if (granted && (state.phase == CameraPhase.PERMISSION || state.phase == CameraPhase.PERMISSION_DENIED)) {
                    state = state.onPermissionResult(true)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // ----- stale temp capture sweep + cleanup on dispose -----------------------
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { cleanStaleCaptures(File(ctx.cacheDir, "camera_photos")) }
    }
    DisposableEffect(Unit) {
        onDispose {
            try { cameraProvider?.unbindAll() } catch (_: Throwable) {}
            try { pendingPhoto?.delete() } catch (_: Throwable) {}
        }
    }

    // ----- CameraX binding (lifecycle-safe, fully guarded) --------------------
    LaunchedEffect(state.phase, state.lens, previewView) {
        val pv = previewView
        if (state.phase != CameraPhase.LIVE || pv == null) {
            if (state.phase != CameraPhase.LIVE) {
                try { cameraProvider?.unbindAll() } catch (_: Throwable) {}
                camera = null
                imageCapture = null
            }
            return@LaunchedEffect
        }
        try {
            val provider = cameraProvider ?: awaitCameraProvider(ctx).also { cameraProvider = it }
            val binding = bindPreferredCamera(
                provider = provider,
                lifecycleOwner = lifecycleOwner,
                previewView = pv,
                lens = state.lens,
                flash = state.flash
            )
            camera = binding.camera
            imageCapture = binding.imageCapture
            val flashOk = runCatching { binding.camera.cameraInfo.hasFlashUnit() }.getOrDefault(false)
            state = state.withCapabilities(
                hasFlash = flashOk,
                hasFrontCamera = binding.hasFront,
                hasBackCamera = binding.hasBack,
                activeLens = binding.lens
            )
        } catch (e: CancellationException) {
            // v2.7.3 — a key change / dispose cancels this effect mid-bind. That is not a camera
            // failure: rethrow so a cancelled bind can never flip the screen to "Camera unavailable".
            throw e
        } catch (e: Throwable) {
            // v2.7.3 — never swallow the real cause: log it and show a short cause line on the card.
            val detail = if (e is NoUsableCameraException && e.cause == null) "" else CameraErrorText.describe(e)
            try { Log.e("SolarCamera", "Camera start failed: $detail", e) } catch (_: Throwable) {}
            val base = if (e is NoUsableCameraException) {
                e.message ?: "No camera was found on this device."
            } else {
                "Couldn't start the camera on this device."
            }
            state = state.onCameraError(base, detail)
        }
    }
    // Flash changes while live apply to the existing capture use case.
    LaunchedEffect(state.flash, imageCapture) {
        val cap = imageCapture ?: return@LaunchedEffect
        if (state.phase == CameraPhase.LIVE) {
            try { cap.flashMode = flashModeInt(state.flash) } catch (_: Throwable) {}
        }
    }

    // ----- review bitmap (EXIF-rotated, front preview mirrored) ---------------
    LaunchedEffect(state.phase, pendingPhoto) {
        val f = pendingPhoto
        if (state.phase == CameraPhase.REVIEW && f != null) {
            reviewBitmap = withContext(Dispatchers.IO) { decodeReviewBitmap(f, mirror = capturedWithFront) }
            if (reviewBitmap == null) captureError = "Couldn't load that photo. Try again."
        } else if (state.phase != CameraPhase.REVIEW) {
            reviewBitmap = null
        }
    }
    // Gentle focus-reticle fade after a tap.
    LaunchedEffect(reticleTick) {
        if (focusPoint == null) return@LaunchedEffect
        reticleAlpha.snapTo(1f)
        reticleAlpha.animateTo(0f, animationSpec = tween(900, easing = LinearEasing))
        focusPoint = null
    }

    // ----- actions ------------------------------------------------------------
    fun cleanupLocalFlags() {
        captureError = null
        capturing = false
    }

    fun closeCamera() {
        try { pendingPhoto?.delete() } catch (_: Throwable) {}
        pendingPhoto = null
        cleanupLocalFlags()
        onClose()
    }

    fun retake() {
        try { pendingPhoto?.delete() } catch (_: Throwable) {}
        pendingPhoto = null
        reviewBitmap = null
        cleanupLocalFlags()
        state = state.onRetake()
    }

    fun launchCapture() {
        if (capturing || state.phase != CameraPhase.LIVE) return
        val capture = imageCapture
        if (capture == null) {
            captureError = "Camera is still starting. Try again in a moment."
            return
        }
        capturing = true
        captureError = null
        // v2.9.10 — soft shutter cue on the actual capture (OFF by default).
        TaskSoundController.play(ctx, TaskSoundEvent.CAMERA_SHUTTER)
        val dir = File(ctx.cacheDir, "camera_photos").apply { runCatching { mkdirs() } }
        val outFile = File(dir, "photo_" + System.currentTimeMillis() + ".jpg")
        val options = ImageCapture.OutputFileOptions.Builder(outFile).build()
        try {
            capture.takePicture(options, ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    capturing = false
                    pendingPhoto = outFile
                    capturedWithFront = state.lens == CameraLens.FRONT
                    state = state.onShutter()
                }

                override fun onError(exception: ImageCaptureException) {
                    capturing = false
                    runCatching { outFile.delete() }
                    try { Log.e("SolarCamera", "Capture failed: ${CameraErrorText.describe(exception)}", exception) } catch (_: Throwable) {}
                    captureError = "Couldn't take that photo. Try again."
                }
            })
        } catch (_: Throwable) {
            capturing = false
            runCatching { outFile.delete() }
            captureError = "Couldn't take that photo. Try again."
        }
    }

    fun usePhoto() {
        val f = pendingPhoto ?: return
        if (importing) return
        importing = true
        captureError = null
        scope.launch {
            vm.setReviewingFiles(true)
            try {
                val img = withContext(Dispatchers.IO) {
                    val name = "Photo_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
                    val res = ImageIo.importImageFile(ctx, f, name)
                    runCatching { f.delete() }
                    res
                }
                if (img != null) {
                    vm.addImageAttachment(img)
                    pendingPhoto = null
                    reviewBitmap = null
                    cleanupLocalFlags()
                    onClose()
                } else {
                    importing = false
                    captureError = "Couldn't save that photo. Try again."
                }
            } finally {
                vm.setReviewingFiles(false)
            }
        }
    }

    fun onFocusTap(offset: Offset) {
        val cam = camera ?: return
        val pv = previewView ?: return
        try {
            val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
            cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
        } catch (_: Throwable) {}
        focusPoint = offset
        reticleTick++
    }

    fun onZoom(zoom: Float) {
        val cam = camera ?: return
        if (zoom == 1f) return
        try {
            val zs = cam.cameraInfo.zoomState.value
            val cur = zs?.zoomRatio ?: 1f
            val minR = zs?.minZoomRatio ?: 1f
            val maxR = zs?.maxZoomRatio ?: 1f
            cam.cameraControl.setZoomRatio((cur * zoom).coerceIn(minR, maxR))
        } catch (_: Throwable) {}
    }

    // System Back: review → live viewfinder; live / permission / error → close.
    BackHandler(enabled = true) {
        when (state.onBack()) {
            CameraBackAction.RETAKE -> retake()
            CameraBackAction.CLOSE -> closeCamera()
        }
    }

    // ----- UI -----------------------------------------------------------------
    val cardColor = if (pal.isLight) Color(pal.bgTertiary) else Color(pal.bgElevated)
    val capsuleColor = if (pal.isLight) Color(pal.bgTertiary) else Color(pal.bgElevated)

    Box(modifier = modifier.fillMaxSize().background(Color(pal.bg))) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            // ---- Top floating header: Close · status capsule · Flash pill ------
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .height(48.dp)
            ) {
                FloatingCircleButton(
                    icon = DarlexIcons.Close,
                    desc = "Close camera",
                    size = 48.dp,
                    iconSize = 22.dp,
                    modifier = Modifier.align(Alignment.CenterStart),
                    onClick = { TaskSoundController.play(ctx, TaskSoundEvent.TAP); closeCamera() }
                )

                // Centered flat status capsule — same capsule family as Solar's chat header.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 220.dp)
                        .background(capsuleColor, RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    val showDot = (state.phase == CameraPhase.LIVE && (state.lens == CameraLens.FRONT || state.flash != FlashMode.OFF || capturing)) ||
                        (state.phase == CameraPhase.REVIEW && importing)
                    if (showDot) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .background(Color(0xFFFF6D4D), CircleShape)
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        state.statusText,
                        color = Color(pal.text),
                        fontSize = fsp(10.5f),
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Right: flash cycle pill (Off → Auto → On) — hidden with no flash unit.
                if (state.phase == CameraPhase.LIVE && state.hasFlash) {
                    val flashOn = state.flash != FlashMode.OFF
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .clip(RoundedCornerShape(50))
                            .background(if (flashOn) Color(pal.accentSoft) else capsuleColor)
                            .clickable { TaskSoundController.play(ctx, TaskSoundEvent.TAP); state = state.cycleFlash() }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        SolarIcon(
                            DarlexIcons.Bolt,
                            null,
                            Modifier.size(16.dp),
                            tint = if (flashOn) Color(0xFFFF6D4D) else Color(pal.text)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            state.flash.label,
                            color = if (flashOn) Color(0xFFFF6D4D) else Color(pal.text),
                            fontSize = fsp(11.5f),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // ---- 28 dp rounded viewfinder / review / fallback card ------------
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(28.dp))
                    .background(cardColor)
            ) {
                when (state.phase) {
                    CameraPhase.LIVE -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            AndroidView(
                                factory = { c ->
                                    PreviewView(c).apply {
                                        scaleType = PreviewView.ScaleType.FILL_CENTER
                                        // COMPATIBLE (TextureView) so Compose's 28 dp rounded clip applies.
                                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                        clipToOutline = true
                                    }.also { previewView = it }
                                },
                                onRelease = { previewView = null },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(camera) {
                                        detectTapGestures(onTap = { offset -> onFocusTap(offset) })
                                    }
                                    .pointerInput(camera) {
                                        detectTransformGestures { _, _, zoom, _ -> onZoom(zoom) }
                                    }
                            )

                            // Coral tap-to-focus reticle ring, fading out gently.
                            val fp = focusPoint
                            if (fp != null) {
                                Box(
                                    modifier = Modifier
                                        .offset {
                                            IntOffset(
                                                (fp.x - reticleHalfPx).roundToInt(),
                                                (fp.y - reticleHalfPx).roundToInt()
                                            )
                                        }
                                        .size(56.dp)
                                        .graphicsLayer { alpha = reticleAlpha.value }
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val strokePx = 2.dp.toPx()
                                        drawCircle(
                                            color = Color(0xFFFF6D4D),
                                            radius = (size.minDimension - strokePx) / 2f,
                                            style = Stroke(width = strokePx)
                                        )
                                    }
                                }
                            }

                            // Inline error pill (no toast): e.g. capture failed.
                            val err = captureError
                            if (err != null) {
                                Text(
                                    err,
                                    color = Color(pal.text),
                                    fontSize = fsp(12f),
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 14.dp)
                                        .background(capsuleColor, RoundedCornerShape(50))
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    CameraPhase.REVIEW -> {
                        val bmp = reviewBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = "Captured photo preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    "Preparing preview…",
                                    color = Color(pal.textMuted),
                                    fontSize = fsp(13f)
                                )
                            }
                        }
                        val err = captureError
                        if (err != null) {
                            Text(
                                err,
                                color = Color(pal.text),
                                fontSize = fsp(12f),
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 14.dp)
                                    .background(capsuleColor, RoundedCornerShape(50))
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }

                    CameraPhase.PERMISSION -> CameraMessageCard(
                        icon = DarlexIcons.Camera,
                        title = "Camera access",
                        message = "Solar needs camera access to take a photo. Allow the camera permission to continue.",
                        modifier = Modifier.fillMaxSize()
                    ) {
                        CameraPillButton(
                            label = "Allow camera",
                            primary = true,
                            modifier = Modifier.widthIn(min = 190.dp).height(50.dp)
                        ) {
                            try {
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            } catch (_: Throwable) {
                                state = state.onPermissionResult(false)
                            }
                        }
                        CameraPillButton(
                            label = "Close",
                            primary = false,
                            modifier = Modifier.widthIn(min = 190.dp).height(50.dp)
                        ) { closeCamera() }
                    }

                    CameraPhase.PERMISSION_DENIED -> CameraMessageCard(
                        icon = DarlexIcons.Camera,
                        title = "Camera access needed",
                        message = "Camera access is off. Allow it in the prompt, or turn it on in Settings to take photos in Solar.",
                        modifier = Modifier.fillMaxSize()
                    ) {
                        CameraPillButton(
                            label = "Try again",
                            primary = true,
                            modifier = Modifier.widthIn(min = 190.dp).height(50.dp)
                        ) { state = state.onRetry() }
                        CameraPillButton(
                            label = "Open settings",
                            primary = false,
                            modifier = Modifier.widthIn(min = 190.dp).height(50.dp)
                        ) { openAppSettings(ctx) }
                        CameraPillButton(
                            label = "Close",
                            primary = false,
                            modifier = Modifier.widthIn(min = 190.dp).height(50.dp)
                        ) { closeCamera() }
                    }

                    CameraPhase.ERROR -> CameraMessageCard(
                        icon = DarlexIcons.Camera,
                        title = "Camera unavailable",
                        message = state.message.ifBlank { "The camera couldn't be started on this device." },
                        detail = state.detail,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        CameraPillButton(
                            label = "Upload photo",
                            primary = true,
                            modifier = Modifier.widthIn(min = 190.dp).height(50.dp)
                        ) { onOpenGallery() }
                        CameraPillButton(
                            label = "Try again",
                            primary = false,
                            modifier = Modifier.widthIn(min = 190.dp).height(50.dp)
                        ) { state = state.onRetry() }
                        CameraPillButton(
                            label = "Close",
                            primary = false,
                            modifier = Modifier.widthIn(min = 190.dp).height(50.dp)
                        ) { closeCamera() }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // ---- Bottom floating controls (96 dp) ------------------------------
            Box(
                modifier = Modifier.fillMaxWidth().height(96.dp),
                contentAlignment = Alignment.Center
            ) {
                when (state.phase) {
                    CameraPhase.LIVE -> Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Left: Gallery — closes the camera and opens Solar's photo picker.
                        FloatingCircleButton(
                            icon = DarlexIcons.Gallery,
                            desc = "Open gallery",
                            size = 54.dp,
                            iconSize = 24.dp,
                            onClick = { TaskSoundController.play(ctx, TaskSoundEvent.TAP); onOpenGallery() }
                        )

                        // Center: tactile coral shutter inside a flat neutral ring.
                        ShutterButton(
                            enabled = !capturing,
                            onClick = { launchCapture() }
                        )

                        // Right: switch lens (rear ↔ front), disabled gracefully on single-camera devices.
                        val canSwitch = state.canSwitchLens
                        FloatingCircleButton(
                            icon = DarlexIcons.Refresh,
                            desc = if (canSwitch) "Switch camera" else "Only one camera available",
                            size = 54.dp,
                            iconSize = 24.dp,
                            container = if (canSwitch) null else Color(pal.bgTertiary).copy(alpha = 0.55f),
                            tint = if (canSwitch) null else Color(pal.textMuted).copy(alpha = 0.4f),
                            onClick = { TaskSoundController.play(ctx, TaskSoundEvent.TAP); if (canSwitch) state = state.toggleLens() }
                        )
                    }

                    CameraPhase.REVIEW -> Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CameraPillButton(
                            label = "Retake",
                            primary = false,
                            enabled = !importing,
                            modifier = Modifier.height(54.dp)
                        ) { retake() }
                        CameraPillButton(
                            label = "Use photo",
                            primary = true,
                            enabled = !importing,
                            modifier = Modifier.height(54.dp)
                        ) { usePhoto() }
                    }

                    // Permission / error phases carry their own pill buttons in the card.
                    CameraPhase.PERMISSION, CameraPhase.PERMISSION_DENIED, CameraPhase.ERROR -> Unit
                }
            }
        }
    }
}

// ============================================================================
// Components
// ============================================================================

/** Flat gray / solid coral pill button (Retake, Use photo, Try again, …). */
@Composable
private fun CameraPillButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    val fill = if (primary) {
        Color(0xFFFF6D4D)
    } else if (pal.isLight) {
        Color(pal.bgElevated)
    } else {
        Color(pal.bgTertiary)
    }
    val textColor = if (primary) Color.White else Color(pal.text)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (enabled) fill else fill.copy(alpha = 0.55f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 26.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = textColor,
            fontSize = fsp(14.5f),
            fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/** Tactile shutter: solid #FF6D4D inner circle (scales down on press) inside a flat ring. */
@Composable
private fun ShutterButton(
    enabled: Boolean,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val innerScale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.9f else 1f,
        animationSpec = tween(140),
        label = "shutterScale"
    )
    Box(
        modifier = Modifier
            .size(78.dp)
            .clip(CircleShape)
            .background(Color(pal.bgTertiary))
            .semantics { contentDescription = "Take photo" }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .scale(innerScale)
                .clip(CircleShape)
                .background(Color(0xFFFF6D4D).copy(alpha = if (enabled) 1f else 0.55f))
        )
    }
}

/** Calm flat Solar card used for permission and camera-error states. */
@Composable
private fun CameraMessageCard(
    icon: Int,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    detail: String = "",
    actions: @Composable () -> Unit
) {
    val pal = LocalPal.current
    Column(
        modifier = modifier.padding(horizontal = 26.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(Color(pal.accentSoft), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            SolarIcon(icon, null, Modifier.size(28.dp), tint = Color(0xFFFF6D4D))
        }
        Spacer(Modifier.height(16.dp))
        Text(
            title,
            color = Color(pal.text),
            fontSize = fsp(17f),
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            message,
            color = Color(pal.textMuted),
            fontSize = fsp(13f),
            lineHeight = fsp(18f),
            textAlign = TextAlign.Center
        )
        // v2.7.3 — short technical cause line (exception class + message) under the ERROR card.
        if (detail.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                detail,
                color = Color(pal.textMuted).copy(alpha = 0.75f),
                fontSize = fsp(10.5f),
                lineHeight = fsp(14f),
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(20.dp))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            actions()
        }
    }
}

// ============================================================================
// Helpers (Android side)
// ============================================================================

private fun hasCameraPermission(ctx: Context): Boolean =
    runCatching {
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

private fun hasAnyCamera(ctx: Context): Boolean =
    runCatching { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }.getOrDefault(true)

private fun flashModeInt(mode: FlashMode): Int = when (mode) {
    FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
    FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
    FlashMode.ON -> ImageCapture.FLASH_MODE_ON
}

private fun openAppSettings(ctx: Context) {
    try {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", ctx.packageName, null)
        )
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    } catch (_: Throwable) {}
}

/** Deletes leftover temp captures older than a day (cacheDir/camera_photos). */
private fun cleanStaleCaptures(dir: File) {
    try {
        if (!dir.exists() || !dir.isDirectory) return
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        dir.listFiles()?.forEach { f ->
            try {
                if (f.isFile && f.lastModified() < cutoff) f.delete()
            } catch (_: Throwable) {}
        }
    } catch (_: Throwable) {}
}

private suspend fun awaitCameraProvider(context: Context): ProcessCameraProvider =
    suspendCancellableCoroutine { cont ->
        try {
            // v2.7.3 — explicit CameraXConfig (Camera2Config.defaultConfig(), no manifest
            // reflection) before the very first getInstance call in this process.
            CameraEngineConfig.ensureConfigured()
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    val provider = future.get()
                    if (cont.isActive) cont.resume(provider)
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resumeWithException(unwrapFutureFailure(t))
                }
            }, ContextCompat.getMainExecutor(context))
        } catch (t: Throwable) {
            if (cont.isActive) cont.resumeWithException(t)
        }
    }

/** Strips the java.util.concurrent.ExecutionException wrapper so the real CameraX cause is kept. */
private fun unwrapFutureFailure(t: Throwable): Throwable =
    if (t is ExecutionException && t.cause != null) t.cause as Throwable else t

/** What CameraX actually bound to: the camera, its ImageCapture use case and the lens used. */
private class CameraBinding(
    val camera: Camera,
    val imageCapture: ImageCapture,
    val hasFront: Boolean,
    val hasBack: Boolean,
    val lens: CameraLens
)

/** CameraX reported no bindable camera at all (distinct from a start/bind exception). */
private class NoUsableCameraException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * v2.7.3 — binds Preview + ImageCapture to the best camera the provider exposes.
 *
 * 2.7.2 pre-checked `hasCamera(DEFAULT_BACK/FRONT)` and bound a single hard-coded selector; any
 * oddity in lens-facing metadata (or CameraX completing init with a partial camera set after a
 * transient "0 cameras" report) made `hasCamera` return false or `bindToLifecycle` throw, and the
 * catch-all turned that into "Camera unavailable". Now the requested lens is tried first, then the
 * other default selector, then every camera the provider exposes addressed by its own selector.
 */
private fun bindPreferredCamera(
    provider: ProcessCameraProvider,
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    lens: CameraLens,
    flash: FlashMode
): CameraBinding {
    val hasBack = runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)
    val hasFront = runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)

    val candidates = ArrayList<Pair<CameraLens, CameraSelector>>()
    fun add(candidateLens: CameraLens, selector: CameraSelector) {
        if (candidates.none { it.second == selector }) candidates.add(candidateLens to selector)
    }
    if (lens == CameraLens.FRONT) {
        if (hasFront) add(CameraLens.FRONT, CameraSelector.DEFAULT_FRONT_CAMERA)
        if (hasBack) add(CameraLens.BACK, CameraSelector.DEFAULT_BACK_CAMERA)
    } else {
        if (hasBack) add(CameraLens.BACK, CameraSelector.DEFAULT_BACK_CAMERA)
        if (hasFront) add(CameraLens.FRONT, CameraSelector.DEFAULT_FRONT_CAMERA)
    }

    // Last resort: every camera CameraX knows about, addressed directly by its own selector.
    val infos = runCatching { provider.availableCameraInfos }.getOrDefault(emptyList())
    var lensFacingFront = false
    var lensFacingBack = false
    for (info in infos) {
        val facing = runCatching { info.lensFacing }.getOrNull()
        if (facing == CameraSelector.LENS_FACING_FRONT) lensFacingFront = true
        if (facing == CameraSelector.LENS_FACING_BACK) lensFacingBack = true
        val sel = runCatching { info.cameraSelector }.getOrNull() ?: continue
        val candidateLens = if (facing == CameraSelector.LENS_FACING_FRONT) CameraLens.FRONT else CameraLens.BACK
        add(candidateLens, sel)
    }
    if (candidates.isEmpty()) throw NoUsableCameraException("No camera was found on this device.")

    var lastError: Throwable? = null
    for ((candidateLens, selector) in candidates) {
        try {
            provider.unbindAll()
            // A fresh Preview + ImageCapture pair per attempt: a use case can only be bound once.
            val preview = Preview.Builder().build()
            preview.setSurfaceProvider(previewView.surfaceProvider)
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setFlashMode(flashModeInt(flash))
                .setTargetRotation(previewView.display?.rotation ?: Surface.ROTATION_0)
                .build()
            val bound = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
            return CameraBinding(
                camera = bound,
                imageCapture = capture,
                hasFront = hasFront || lensFacingFront || candidateLens == CameraLens.FRONT,
                hasBack = hasBack || lensFacingBack || candidateLens == CameraLens.BACK,
                lens = candidateLens
            )
        } catch (e: IllegalArgumentException) {
            // "Provided camera selector unable to resolve a camera for the given use case":
            // try the next candidate camera instead of giving up on the first one.
            lastError = e
        }
    }
    throw NoUsableCameraException("No camera was found on this device.", lastError)
}

/**
 * Decodes the freshly captured JPEG for the in-app review card: downsampled, rotated by EXIF
 * orientation, and mirrored horizontally when captured with the front camera (preview only —
 * the saved file stays the real capture exactly like a stock camera).
 */
private fun decodeReviewBitmap(file: File, mirror: Boolean, reqSize: Int = 1080): ImageBitmap? {
    return try {
        if (!file.exists() || file.length() == 0L) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        val half = (reqSize / 2).coerceAtLeast(64)
        while (bounds.outWidth / (sample * 2) >= half && bounds.outHeight / (sample * 2) >= half) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val exif = runCatching { ExifInterface(file.absolutePath) }.getOrNull()
        val orientation = runCatching {
            exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
        }
        if (mirror) m.postScale(-1f, 1f)
        val out: Bitmap = if (!m.isIdentity) {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else decoded
        out.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}
