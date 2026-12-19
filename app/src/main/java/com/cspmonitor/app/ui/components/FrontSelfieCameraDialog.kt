package com.cspmonitor.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.AccentEmerald
import com.cspmonitor.app.ui.theme.EmeraldPrimary
import com.cspmonitor.app.ui.theme.StatusDanger
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * In-app strict front-camera capture dialog for auditor selfies.
 * Uses Android Camera2 selecting only [CameraCharacteristics.LENS_FACING_FRONT]
 * so system camera apps cannot substitute the rear camera.
 */
@SuppressLint("MissingPermission")
@Composable
fun FrontSelfieCameraDialog(
    targetFile: File,
    targetUri: Uri,
    onCaptured: (File, Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val cameraInfo = remember(context) { findFrontCameraInfo(context) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black
        ) {
            if (cameraInfo == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        AppIcons.Camera,
                        contentDescription = null,
                        tint = StatusDanger,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Front camera unavailable",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Auditor selfie strictly requires a front-facing camera. Rear camera capture is disabled.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(onClick = onDismiss) { Text("Close") }
                }
                return@Surface
            }

            var capturing by remember { mutableStateOf(false) }
            var cameraError by remember { mutableStateOf<String?>(null) }
            val captureTrigger = remember { mutableStateOf<(() -> Unit)?>(null) }

            DisposableEffect(cameraInfo.cameraId) {
                onDispose {
                    captureTrigger.value = null
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val textureView = TextureView(ctx)
                        val thread = HandlerThread("FrontSelfieCamera").apply { start() }
                        val handler = Handler(thread.looper)
                        val manager = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                        var openedDevice: CameraDevice? = null
                        var activeSession: CameraCaptureSession? = null
                        var reader: ImageReader? = null

                        fun cleanup() {
                            runCatching { activeSession?.close() }
                            runCatching { openedDevice?.close() }
                            runCatching { reader?.close() }
                            runCatching { thread.quitSafely() }
                            activeSession = null
                            openedDevice = null
                            reader = null
                        }

                        fun configureTransform(viewWidth: Int, viewHeight: Int, previewSize: Size) {
                            if (viewWidth == 0 || viewHeight == 0) return
                            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                            val rotation = wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
                            val matrix = Matrix()
                            val viewRect = android.graphics.RectF(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
                            val bufferRect = android.graphics.RectF(0f, 0f, previewSize.height.toFloat(), previewSize.width.toFloat())
                            val centerX = viewRect.centerX()
                            val centerY = viewRect.centerY()
                            if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
                                bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY())
                                matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)
                                val scale = maxOf(
                                    viewHeight.toFloat() / previewSize.height,
                                    viewWidth.toFloat() / previewSize.width
                                )
                                matrix.postScale(scale, scale, centerX, centerY)
                                matrix.postRotate((90 * (rotation - 2)).toFloat(), centerX, centerY)
                            } else {
                                // Fill view preserving camera aspect without stretching
                                val aspectW = previewSize.height.toFloat()
                                val aspectH = previewSize.width.toFloat()
                                val scale = maxOf(viewWidth / aspectW, viewHeight / aspectH)
                                matrix.setScale(
                                    (aspectW * scale) / viewWidth,
                                    (aspectH * scale) / viewHeight,
                                    centerX,
                                    centerY
                                )
                                if (rotation == Surface.ROTATION_180) {
                                    matrix.postRotate(180f, centerX, centerY)
                                }
                            }
                            // Natural selfie mirror preview
                            matrix.postScale(-1f, 1f, centerX, centerY)
                            textureView.post { textureView.setTransform(matrix) }
                        }

                        fun startCamera(surfaceTexture: SurfaceTexture, w: Int, h: Int) {
                            configureTransform(w, h, cameraInfo.previewSize)
                            surfaceTexture.setDefaultBufferSize(
                                cameraInfo.previewSize.width,
                                cameraInfo.previewSize.height
                            )
                            val previewSurface = Surface(surfaceTexture)
                            val jpegReader = ImageReader.newInstance(
                                cameraInfo.captureSize.width,
                                cameraInfo.captureSize.height,
                                ImageFormat.JPEG,
                                2
                            )
                            reader = jpegReader

                            jpegReader.setOnImageAvailableListener({ r ->
                                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                                try {
                                    val buffer = image.planes[0].buffer
                                    val bytes = ByteArray(buffer.remaining())
                                    buffer.get(bytes)
                                    targetFile.parentFile?.mkdirs()
                                    FileOutputStream(targetFile).use { it.write(bytes) }
                                    textureView.post {
                                        capturing = false
                                        cleanup()
                                        onCaptured(targetFile, targetUri)
                                    }
                                } catch (t: Throwable) {
                                    textureView.post {
                                        capturing = false
                                        cameraError = t.message ?: "Could not save selfie"
                                    }
                                } finally {
                                    image.close()
                                }
                            }, handler)

                            runCatching {
                                manager.openCamera(
                                    cameraInfo.cameraId,
                                    object : CameraDevice.StateCallback() {
                                        override fun onOpened(camera: CameraDevice) {
                                            openedDevice = camera
                                            val previewReq = runCatching {
                                                camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                                    addTarget(previewSurface)
                                                    set(
                                                        CaptureRequest.CONTROL_AF_MODE,
                                                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                                                    )
                                                }
                                            }.getOrNull() ?: return
                                            runCatching {
                                                camera.createCaptureSession(
                                                    listOf(previewSurface, jpegReader.surface),
                                                    object : CameraCaptureSession.StateCallback() {
                                                        override fun onConfigured(session: CameraCaptureSession) {
                                                            activeSession = session
                                                            runCatching {
                                                                session.setRepeatingRequest(
                                                                    previewReq.build(),
                                                                    null,
                                                                    handler
                                                                )
                                                            }
                                                            captureTrigger.value = trigger@{
                                                                val dev = openedDevice ?: return@trigger
                                                                val capReq = runCatching {
                                                                    dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                                                        addTarget(jpegReader.surface)
                                                                        set(
                                                                            CaptureRequest.CONTROL_AF_MODE,
                                                                            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                                                                        )
                                                                        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                                                                        val rot = wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
                                                                        val deviceDegrees = when (rot) {
                                                                            Surface.ROTATION_90 -> 90
                                                                            Surface.ROTATION_180 -> 180
                                                                            Surface.ROTATION_270 -> 270
                                                                            else -> 0
                                                                        }
                                                                        val jpegOrientation =
                                                                            (cameraInfo.sensorOrientation + deviceDegrees + 360) % 360
                                                                        set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                                                                    }
                                                                }.getOrNull()
                                                                if (capReq != null) {
                                                                    runCatching {
                                                                        session.capture(capReq.build(), null, handler)
                                                                    }.onFailure {
                                                                        textureView.post {
                                                                            capturing = false
                                                                            cameraError = it.message ?: "Capture failed"
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }

                                                        override fun onConfigureFailed(session: CameraCaptureSession) {
                                                            textureView.post {
                                                                cameraError = "Could not start front camera preview"
                                                            }
                                                        }
                                                    },
                                                    handler
                                                )
                                            }.onFailure {
                                                textureView.post {
                                                    cameraError = it.message ?: "Front camera unavailable"
                                                }
                                            }
                                        }

                                        override fun onDisconnected(camera: CameraDevice) {
                                            camera.close()
                                            openedDevice = null
                                        }

                                        override fun onError(camera: CameraDevice, error: Int) {
                                            camera.close()
                                            openedDevice = null
                                            textureView.post {
                                                cameraError = "Front camera error ($error)"
                                            }
                                        }
                                    },
                                    handler
                                )
                            }.onFailure {
                                cameraError = it.message ?: "Could not open front camera"
                            }
                        }

                        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                startCamera(st, w, h)
                            }

                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                                configureTransform(w, h, cameraInfo.previewSize)
                            }

                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                cleanup()
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }
                        textureView
                    },
                    onRelease = { view ->
                        view.surfaceTextureListener = null
                    }
                )

                // Top header bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(50)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(AccentEmerald, CircleShape)
                            )
                            Text(
                                "Front Camera · Auditor Selfie",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    FilledTonalIconButton(
                        onClick = onDismiss,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.6f),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(AppIcons.Close, contentDescription = "Close camera")
                    }
                }

                if (cameraError != null) {
                    Surface(
                        color = StatusDanger,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    ) {
                        Text(
                            cameraError.orEmpty(),
                            color = Color.White,
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                // Bottom shutter controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(vertical = 20.dp, horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "Keep your face clearly visible inside the frame",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            enabled = !capturing
                        ) {
                            Text("Cancel", color = Color.White)
                        }
                        Surface(
                            shape = CircleShape,
                            color = Color.White,
                            shadowElevation = 6.dp,
                            modifier = Modifier.size(72.dp),
                            onClick = {
                                if (!capturing && captureTrigger.value != null) {
                                    capturing = true
                                    captureTrigger.value?.invoke()
                                }
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(6.dp)
                                    .background(
                                        if (capturing) Color.Gray else EmeraldPrimary,
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (capturing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(24.dp),
                                        color = Color.White,
                                        strokeWidth = 2.5.dp
                                    )
                                } else {
                                    Icon(
                                        AppIcons.Camera,
                                        contentDescription = "Capture selfie",
                                        tint = Color.White,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(64.dp))
                    }
                }
            }
        }
    }
}

private data class FrontCameraInfo(
    val cameraId: String,
    val sensorOrientation: Int,
    val previewSize: Size,
    val captureSize: Size
)

private fun findFrontCameraInfo(context: Context): FrontCameraInfo? {
    val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
    val ids = runCatching { manager.cameraIdList }.getOrNull() ?: return null
    for (id in ids) {
        val chars = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
        val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: continue
        if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG).orEmpty()
            val previewSizes = map?.getOutputSizes(SurfaceTexture::class.java).orEmpty()
            val captureSize = jpegSizes
                .filter { it.width <= 1920 && it.height <= 1920 }
                .maxByOrNull { it.width * it.height }
                ?: jpegSizes.minByOrNull { it.width * it.height }
                ?: Size(1280, 720)
            val previewSize = previewSizes
                .filter { it.width <= 1920 && it.height <= 1920 }
                .minByOrNull {
                    abs(it.width.toFloat() / it.height - captureSize.width.toFloat() / captureSize.height) +
                        abs(it.width - 1280) / 1000f
                }
                ?: previewSizes.firstOrNull()
                ?: Size(1280, 720)
            val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
            return FrontCameraInfo(
                cameraId = id,
                sensorOrientation = sensorOrientation,
                previewSize = previewSize,
                captureSize = captureSize
            )
        }
    }
    return null
}
