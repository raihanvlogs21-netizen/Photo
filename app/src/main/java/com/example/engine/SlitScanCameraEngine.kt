package com.example.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import com.example.data.model.CameraCapabilityInfo
import com.example.data.model.FpsTarget
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class LiveCaptureStats(
    val isPreviewReady: Boolean = false,
    val isRecording: Boolean = false,
    val elapsedMs: Double = 0.0,
    val columnCount: Int = 0,
    val measuredFps: Double = 0.0,
    val activeFpsMode: FpsTarget = FpsTarget.FPS_60,
    val isLineWatchArmed: Boolean = false,
    val isLineCalibrating: Boolean = false,
    val lineActivity: Float = 0f,
    val isObjectOnLine: Boolean = false,
    val errorMessage: String? = null
)

data class CenterLineTriggerEvent(
    val rawFrame: RawYuvSnapshot,
    val elapsedMs: Double,
    val wallClockMillis: Long,
    val columnIndex: Int
)

class RawYuvSnapshot(
    val width: Int,
    val height: Int,
    val yBytes: ByteArray,
    val uBytes: ByteArray,
    val vBytes: ByteArray,
    val yRowStride: Int,
    val yPixStride: Int,
    val uvRowStride: Int,
    val uvPixStride: Int,
    val relRotation: Int
) {
    fun toBitmap(): Bitmap {
        val step = if (maxOf(width, height) > 1280) 2 else 1
        val sampledW = (width / step).coerceAtLeast(1)
        val sampledH = (height / step).coerceAtLeast(1)
        val dstW = if (relRotation == 90 || relRotation == 270) sampledH else sampledW
        val dstH = if (relRotation == 90 || relRotation == 270) sampledW else sampledH
        val pixels = IntArray(dstW * dstH)

        for (sy in 0 until sampledH) {
            val y = (sy * step).coerceAtMost(height - 1)
            val uvRowBase = (y shr 1) * uvRowStride
            val yRowBase = y * yRowStride
            for (sx in 0 until sampledW) {
                val x = (sx * step).coerceAtMost(width - 1)
                val yOffset = yRowBase + x * yPixStride
                val uvOffset = uvRowBase + (x shr 1) * uvPixStride

                val yVal = if (yOffset < yBytes.size) yBytes[yOffset].toInt() and 0xFF else 0
                val uVal = if (uvOffset < uBytes.size) (uBytes[uvOffset].toInt() and 0xFF) - 128 else 0
                val vVal = if (uvOffset < vBytes.size) (vBytes[uvOffset].toInt() and 0xFF) - 128 else 0

                val r = (yVal + ((1404 * vVal) shr 10)).coerceIn(0, 255)
                val g = (yVal - ((346 * uVal + 715 * vVal) shr 10)).coerceIn(0, 255)
                val b = (yVal + ((1774 * uVal) shr 10)).coerceIn(0, 255)
                val argb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

                val dstX: Int
                val dstY: Int
                when (relRotation) {
                    90 -> {
                        dstX = sampledH - 1 - sy
                        dstY = sx
                    }
                    270 -> {
                        dstX = sy
                        dstY = sampledW - 1 - sx
                    }
                    180 -> {
                        dstX = sampledW - 1 - sx
                        dstY = sampledH - 1 - sy
                    }
                    else -> {
                        dstX = sx
                        dstY = sy
                    }
                }
                pixels[dstY * dstW + dstX] = argb
            }
        }

        return Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, dstW, 0, 0, dstW, dstH)
        }
    }
}

data class CompletedSlitCapture(
    val bitmap: Bitmap,
    val columnTimesMs: List<Double>,
    val actualFps: Double,
    val slitWidthPx: Int
)

class SlitScanCameraEngine(private val context: Context) {

    companion object {
        private const val TAG = "SlitScanCameraEngine"
        private const val MAX_COLUMNS = 7200
        private const val TARGET_STRIP_HEIGHT = 720
    }

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private val _capabilities = MutableStateFlow(CameraCapabilityInfo())
    val capabilities: StateFlow<CameraCapabilityInfo> = _capabilities.asStateFlow()

    private val _stats = MutableStateFlow(LiveCaptureStats())
    val stats: StateFlow<LiveCaptureStats> = _stats.asStateFlow()

    private val _liveStripPreview = MutableStateFlow<Bitmap?>(null)
    val liveStripPreview: StateFlow<Bitmap?> = _liveStripPreview.asStateFlow()

    private val _centerLineTriggers = MutableSharedFlow<CenterLineTriggerEvent>(extraBufferCapacity = 16)
    val centerLineTriggers: SharedFlow<CenterLineTriggerEvent> = _centerLineTriggers.asSharedFlow()

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var currentPreviewTexture: SurfaceTexture? = null

    private var selectedFpsTarget: FpsTarget = FpsTarget.FPS_120
    private var selectedSlitWidthPx = AtomicInteger(2)
    private var displayRotationDegrees = AtomicInteger(0)

    private val isRecording = AtomicBoolean(false)
    private val isLineWatchArmed = AtomicBoolean(false)
    private val autoLineDuringRecord = AtomicBoolean(true)
    @Volatile private var lineSensitivity: Float = 0.65f
    private val lineDetector = CenterLineObjectDetector()

    private val t0Nanos = AtomicLong(0L)
    private val lineWatchT0Nanos = AtomicLong(0L)
    private var lastFrameNanos = 0L
    private var lastPreviewEmitMs = 0L

    private val columnsLock = Any()
    private val capturedColumns = ArrayList<IntArray>(1024)
    private val capturedTimestampsMs = ArrayList<Double>(1024)
    private var capturedStripHeight = TARGET_STRIP_HEIGHT

    private var activeCameraId: String = "0"
    private var sensorOrientation = 90
    private var timestampSourceRealtime = true

    fun probeCapabilities(): CameraCapabilityInfo {
        return try {
            val cameraIds = cameraManager.cameraIdList
            if (cameraIds.isEmpty()) {
                return CameraCapabilityInfo().also { _capabilities.value = it }
            }
            val backId = cameraIds.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: cameraIds.first()

            activeCameraId = backId
            val chars = cameraManager.getCameraCharacteristics(backId)
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val tsSource = chars.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE)
            timestampSourceRealtime = (tsSource == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME)

            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val aeRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()

            var supports60 = aeRanges.any { it.upper >= 60 }
            var supports120 = false
            var supports240 = false
            var maxFps = if (supports60) 60 else 30
            var chosenSize = Size(1280, 720)

            if (map != null) {
                val hsSizes = map.highSpeedVideoSizes.orEmpty()
                for (sz in hsSizes) {
                    val ranges = map.getHighSpeedVideoFpsRangesFor(sz).orEmpty()
                    if (ranges.any { it.upper >= 240 }) {
                        supports240 = true
                        supports120 = true
                        supports60 = true
                        maxFps = 240
                        if (sz.width <= 1920 && sz.height <= 1080) {
                            chosenSize = sz
                        }
                    } else if (ranges.any { it.upper >= 120 }) {
                        supports120 = true
                        supports60 = true
                        if (maxFps < 120) maxFps = 120
                        if (!supports240 && sz.width <= 1920 && sz.height <= 1080) {
                            chosenSize = sz
                        }
                    }
                }
                if (!supports120 && !supports240) {
                    val yuvSizes = map.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
                    chosenSize = yuvSizes
                        .filter { it.width in 640..1280 && it.height in 480..720 }
                        .maxByOrNull { it.width * it.height }
                        ?: yuvSizes.firstOrNull()
                        ?: Size(1280, 720)
                }
            }

            CameraCapabilityInfo(
                cameraId = backId,
                sensorOrientation = sensorOrientation,
                supports60Fps = supports60,
                supports120Fps = supports120,
                supports240Fps = supports240,
                maxSupportedFps = maxFps,
                previewWidth = chosenSize.width,
                previewHeight = chosenSize.height,
                timestampSourceRealtime = timestampSourceRealtime
            ).also { _capabilities.value = it }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to probe camera capabilities", e)
            CameraCapabilityInfo().also { _capabilities.value = it }
        }
    }

    fun setDisplayRotation(degrees: Int) {
        displayRotationDegrees.set(degrees)
    }

    fun setSlitWidthPx(widthPx: Int) {
        selectedSlitWidthPx.set(widthPx.coerceIn(1, 4))
    }

    fun setAutoLineDuringRecord(enabled: Boolean, sensitivity: Float) {
        autoLineDuringRecord.set(enabled)
        lineSensitivity = sensitivity.coerceIn(0.15f, 0.95f)
    }

    fun setLineWatchArmed(armed: Boolean, sensitivity: Float, startClockReset: Boolean = true) {
        lineSensitivity = sensitivity.coerceIn(0.15f, 0.95f)
        if (armed) {
            lineDetector.reset()
            if (startClockReset) {
                lineWatchT0Nanos.set(currentClockNanos())
            }
            isLineWatchArmed.set(true)
            _stats.value = _stats.value.copy(
                isLineWatchArmed = true,
                isLineCalibrating = true,
                lineActivity = 0f,
                isObjectOnLine = false
            )
        } else {
            isLineWatchArmed.set(false)
            _stats.value = _stats.value.copy(
                isLineWatchArmed = false,
                isLineCalibrating = false,
                lineActivity = 0f,
                isObjectOnLine = false
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun startCamera(
        surfaceTexture: SurfaceTexture,
        fpsTarget: FpsTarget
    ) {
        selectedFpsTarget = fpsTarget
        currentPreviewTexture = surfaceTexture

        val caps = probeCapabilities()
        startBackgroundThread()

        closeSessionOnly()
        closeCameraOnly()

        try {
            cameraManager.openCamera(
                caps.cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        cameraDevice = camera
                        createCaptureSessionForFps(camera, surfaceTexture, fpsTarget)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        cameraDevice = null
                        _stats.value = _stats.value.copy(isPreviewReady = false)
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        cameraDevice = null
                        _stats.value = _stats.value.copy(
                            isPreviewReady = false,
                            errorMessage = "Camera error ($error)"
                        )
                    }
                },
                cameraHandler
            )
        } catch (e: SecurityException) {
            _stats.value = _stats.value.copy(
                isPreviewReady = false,
                errorMessage = "Camera permission required"
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open camera", e)
            _stats.value = _stats.value.copy(
                isPreviewReady = false,
                errorMessage = e.message ?: "Unable to open camera"
            )
        }
    }

    fun switchFps(fpsTarget: FpsTarget) {
        selectedFpsTarget = fpsTarget
        val texture = currentPreviewTexture ?: return
        val device = cameraDevice ?: return
        if (isRecording.get()) return
        closeSessionOnly()
        createCaptureSessionForFps(device, texture, fpsTarget)
    }

    private fun createCaptureSessionForFps(
        camera: CameraDevice,
        surfaceTexture: SurfaceTexture,
        fpsTarget: FpsTarget
    ) {
        try {
            val chars = cameraManager.getCameraCharacteristics(camera.id)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val useHighSpeed = fpsTarget.fps >= 120 && map != null && hasHighSpeedConfig(map, fpsTarget.fps)

            if (useHighSpeed && map != null) {
                val (hsSize, hsRange) = findBestHighSpeedConfig(map, fpsTarget.fps)
                if (hsSize != null && hsRange != null) {
                    configureHighSpeedSession(camera, surfaceTexture, hsSize, hsRange, fpsTarget)
                    return
                }
            }

            configureStandardSession(camera, surfaceTexture, map, chars, fpsTarget)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating capture session", e)
            _stats.value = _stats.value.copy(
                isPreviewReady = false,
                errorMessage = e.message ?: "Camera session failed"
            )
        }
    }

    private fun hasHighSpeedConfig(map: StreamConfigurationMap, targetFps: Int): Boolean {
        return map.highSpeedVideoSizes.orEmpty().any { sz ->
            map.getHighSpeedVideoFpsRangesFor(sz).orEmpty().any { it.upper >= targetFps }
        }
    }

    private fun findBestHighSpeedConfig(
        map: StreamConfigurationMap,
        targetFps: Int
    ): Pair<Size?, Range<Int>?> {
        val candidates = map.highSpeedVideoSizes.orEmpty()
            .filter { sz ->
                map.getHighSpeedVideoFpsRangesFor(sz).orEmpty().any { it.upper >= targetFps }
            }
            .sortedBy { kotlin.math.abs(it.width - 1280) + kotlin.math.abs(it.height - 720) }

        val bestSize = candidates.firstOrNull() ?: return null to null
        val ranges = map.getHighSpeedVideoFpsRangesFor(bestSize).orEmpty()
        val fixedRange = ranges.firstOrNull { it.lower == targetFps && it.upper == targetFps }
            ?: ranges.firstOrNull { it.upper >= targetFps }
        return bestSize to fixedRange
    }

    private fun configureHighSpeedSession(
        camera: CameraDevice,
        surfaceTexture: SurfaceTexture,
        size: Size,
        fpsRange: Range<Int>,
        fpsTarget: FpsTarget
    ) {
        surfaceTexture.setDefaultBufferSize(size.width, size.height)
        val preview = Surface(surfaceTexture)
        previewSurface = preview

        val maxImages = (fpsRange.upper / 30).coerceIn(6, 12)
        val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, maxImages)
        reader.setOnImageAvailableListener({ r -> processAvailableImage(r) }, cameraHandler)
        imageReader = reader

        val outputs = listOf(preview, reader.surface)
        val stateCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (cameraDevice == null) return
                captureSession = session
                try {
                    val hsSession = session as? CameraConstrainedHighSpeedCaptureSession
                    val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                        addTarget(preview)
                        addTarget(reader.surface)
                        set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                    }
                    if (hsSession != null) {
                        val burst = hsSession.createHighSpeedRequestList(builder.build())
                        hsSession.setRepeatingBurst(burst, null, cameraHandler)
                    } else {
                        session.setRepeatingRequest(builder.build(), null, cameraHandler)
                    }
                    _stats.value = _stats.value.copy(
                        isPreviewReady = true,
                        activeFpsMode = fpsTarget,
                        errorMessage = null
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "High-speed burst failed, falling back to standard session", e)
                    fallbackToStandard(camera, surfaceTexture)
                }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                Log.w(TAG, "High-speed session configure failed, falling back to standard session")
                fallbackToStandard(camera, surfaceTexture)
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val outputConfigs = outputs.map { OutputConfiguration(it) }
                val executor = java.util.concurrent.Executor { cmd -> cameraHandler?.post(cmd) }
                val config = SessionConfiguration(
                    SessionConfiguration.SESSION_HIGH_SPEED,
                    outputConfigs,
                    executor,
                    stateCallback
                )
                camera.createCaptureSession(config)
            } else {
                @Suppress("DEPRECATION")
                camera.createConstrainedHighSpeedCaptureSession(outputs, stateCallback, cameraHandler)
            }
        } catch (e: Exception) {
            Log.w(TAG, "High-speed session unsupported on device, using standard session", e)
            fallbackToStandard(camera, surfaceTexture)
        }
    }

    private fun fallbackToStandard(camera: CameraDevice, surfaceTexture: SurfaceTexture) {
        closeSessionOnly()
        val chars = cameraManager.getCameraCharacteristics(camera.id)
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        configureStandardSession(camera, surfaceTexture, map, chars, FpsTarget.FPS_60)
    }

    private fun configureStandardSession(
        camera: CameraDevice,
        surfaceTexture: SurfaceTexture,
        map: StreamConfigurationMap?,
        chars: CameraCharacteristics,
        fpsTarget: FpsTarget
    ) {
        val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
        val size = sizes
            .filter { it.width in 640..1280 && it.height in 480..720 }
            .maxByOrNull { it.width * it.height }
            ?: sizes.firstOrNull { it.width <= 1280 }
            ?: Size(640, 480)

        surfaceTexture.setDefaultBufferSize(size.width, size.height)
        val preview = Surface(surfaceTexture)
        previewSurface = preview

        val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 6)
        reader.setOnImageAvailableListener({ r -> processAvailableImage(r) }, cameraHandler)
        imageReader = reader

        val availableRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
        val desiredUpper = fpsTarget.fps.coerceAtMost(60)
        val chosenRange = availableRanges
            .filter { it.upper <= desiredUpper }
            .maxWithOrNull(compareBy<Range<Int>> { it.upper }.thenBy { it.lower })
            ?: availableRanges.maxByOrNull { it.upper }

        val outputs = listOf(preview, reader.surface)
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (cameraDevice == null) return
                captureSession = session
                try {
                    val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(preview)
                        addTarget(reader.surface)
                        chosenRange?.let { set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                    }
                    session.setRepeatingRequest(builder.build(), null, cameraHandler)
                    val effectiveMode = if ((chosenRange?.upper ?: 30) >= 60) FpsTarget.FPS_60 else fpsTarget
                    _stats.value = _stats.value.copy(
                        isPreviewReady = true,
                        activeFpsMode = effectiveMode,
                        errorMessage = null
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "Standard session request failed", e)
                    _stats.value = _stats.value.copy(
                        isPreviewReady = false,
                        errorMessage = e.message ?: "Preview failed"
                    )
                }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                _stats.value = _stats.value.copy(
                    isPreviewReady = false,
                    errorMessage = "Camera session configuration failed"
                )
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val outputConfigs = outputs.map { OutputConfiguration(it) }
            val executor = java.util.concurrent.Executor { cmd -> cameraHandler?.post(cmd) }
            val config = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                outputConfigs,
                executor,
                callback
            )
            camera.createCaptureSession(config)
        } else {
            @Suppress("DEPRECATION")
            camera.createCaptureSession(outputs, callback, cameraHandler)
        }
    }

    private fun currentClockNanos(): Long {
        return if (timestampSourceRealtime) {
            SystemClock.elapsedRealtimeNanos()
        } else {
            SystemClock.uptimeMillis() * 1_000_000L
        }
    }

    fun startRecording(clockOffsetMs: Double = 0.0, t0ElapsedRealtimeNanos: Long? = null) {
        synchronized(columnsLock) {
            capturedColumns.clear()
            capturedTimestampsMs.clear()
        }
        _liveStripPreview.value = null
        lineDetector.reset()
        val startNs = if (t0ElapsedRealtimeNanos != null && timestampSourceRealtime) {
            t0ElapsedRealtimeNanos
        } else {
            currentClockNanos() - (clockOffsetMs * 1_000_000.0).toLong()
        }
        t0Nanos.set(startNs)
        lastFrameNanos = 0L
        isRecording.set(true)
        _stats.value = _stats.value.copy(
            isRecording = true,
            elapsedMs = 0.0,
            columnCount = 0
        )
    }

    fun markT0Now(elapsedRealtimeNanos: Long = SystemClock.elapsedRealtimeNanos()) {
        if (!isRecording.get()) {
            startRecording(t0ElapsedRealtimeNanos = elapsedRealtimeNanos)
            return
        }
        if (timestampSourceRealtime) {
            val prevT0 = t0Nanos.getAndSet(elapsedRealtimeNanos)
            val shiftMs = (elapsedRealtimeNanos - prevT0) / 1_000_000.0
            synchronized(columnsLock) {
                for (i in capturedTimestampsMs.indices) {
                    capturedTimestampsMs[i] = capturedTimestampsMs[i] - shiftMs
                }
            }
        }
    }

    fun stopRecordingAndAssemble(): CompletedSlitCapture? {
        isRecording.set(false)
        _stats.value = _stats.value.copy(isRecording = false)

        val slitWidth = selectedSlitWidthPx.get().coerceIn(1, 4)
        val columnsSnapshot: List<IntArray>
        val timesSnapshot: List<Double>
        val stripHeight: Int

        synchronized(columnsLock) {
            if (capturedColumns.isEmpty()) return null
            columnsSnapshot = ArrayList(capturedColumns)
            timesSnapshot = ArrayList(capturedTimestampsMs)
            stripHeight = capturedStripHeight
        }

        val colCount = columnsSnapshot.size
        val bmpWidth = (colCount * slitWidth).coerceAtLeast(1)
        val pixels = IntArray(bmpWidth * stripHeight)

        for (colIdx in 0 until colCount) {
            val col = columnsSnapshot[colIdx]
            val baseX = colIdx * slitWidth
            val h = minOf(stripHeight, col.size)
            for (y in 0 until h) {
                val color = col[y]
                val rowStart = y * bmpWidth + baseX
                for (dx in 0 until slitWidth) {
                    pixels[rowStart + dx] = color
                }
            }
        }

        val bitmap = Bitmap.createBitmap(bmpWidth, stripHeight, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, bmpWidth, 0, 0, bmpWidth, stripHeight)

        val durationMs = if (timesSnapshot.size >= 2) {
            (timesSnapshot.last() - timesSnapshot.first()).coerceAtLeast(1.0)
        } else 1000.0
        val actualFps = if (timesSnapshot.size >= 2) {
            ((timesSnapshot.size - 1) * 1000.0) / durationMs
        } else selectedFpsTarget.fps.toDouble()

        return CompletedSlitCapture(
            bitmap = bitmap,
            columnTimesMs = timesSnapshot,
            actualFps = actualFps,
            slitWidthPx = slitWidth
        )
    }

    private fun processAvailableImage(reader: ImageReader) {
        val image = try {
            reader.acquireLatestImage()
        } catch (e: Exception) {
            null
        } ?: return

        try {
            val frameNs = image.timestamp
            val instantFps = if (lastFrameNanos > 0L && frameNs > lastFrameNanos) {
                1_000_000_000.0 / (frameNs - lastFrameNanos).toDouble()
            } else 0.0
            lastFrameNanos = frameNs

            val recordingNow = isRecording.get()
            val watchingLine = isLineWatchArmed.get()

            if (!recordingNow) {
                var lineState: CenterLineDetectionState? = null
                if (watchingLine) {
                    val elapsedWatchMs = (frameNs - lineWatchT0Nanos.get()).coerceAtLeast(0L) / 1_000_000.0
                    val lumaSamples = extractCenterLineLuma(image)
                    if (lumaSamples != null) {
                        lineState = lineDetector.process(lumaSamples, elapsedWatchMs, lineSensitivity)
                        if (lineState.justTriggered) {
                            captureRawYuvSnapshot(image)?.let { raw ->
                                _centerLineTriggers.tryEmit(
                                    CenterLineTriggerEvent(
                                        rawFrame = raw,
                                        elapsedMs = elapsedWatchMs,
                                        wallClockMillis = System.currentTimeMillis(),
                                        columnIndex = 0
                                    )
                                )
                            }
                        }
                    }
                    _stats.value = _stats.value.copy(
                        elapsedMs = elapsedWatchMs,
                        isLineWatchArmed = true,
                        isLineCalibrating = lineState?.isCalibrating ?: false,
                        lineActivity = lineState?.activityNormalized ?: 0f,
                        isObjectOnLine = lineState?.isObjectOnLine ?: false
                    )
                }

                if (instantFps > 1.0) {
                    val prev = _stats.value.measuredFps
                    val smoothed = if (prev <= 1.0) instantFps else prev * 0.85 + instantFps * 0.15
                    _stats.value = _stats.value.copy(measuredFps = smoothed)
                }
                return
            }

            val column = extractSlitColumn(image) ?: return
            val elapsedMs = (frameNs - t0Nanos.get()).coerceAtLeast(0L) / 1_000_000.0

            val count: Int
            synchronized(columnsLock) {
                if (capturedColumns.size >= MAX_COLUMNS) {
                    return
                }
                capturedStripHeight = column.size
                capturedColumns.add(column)
                capturedTimestampsMs.add(elapsedMs)
                count = capturedColumns.size
            }

            var lineState: CenterLineDetectionState? = null
            if (autoLineDuringRecord.get() || watchingLine) {
                val lumaSamples = extractCenterLineLuma(image)
                if (lumaSamples != null) {
                    lineState = lineDetector.process(lumaSamples, elapsedMs, lineSensitivity)
                    if (lineState.justTriggered) {
                        captureRawYuvSnapshot(image)?.let { raw ->
                            _centerLineTriggers.tryEmit(
                                CenterLineTriggerEvent(
                                    rawFrame = raw,
                                    elapsedMs = elapsedMs,
                                    wallClockMillis = System.currentTimeMillis(),
                                    columnIndex = (count - 1).coerceAtLeast(0)
                                )
                            )
                        }
                    }
                }
            }

            val prevFps = _stats.value.measuredFps
            val smoothedFps = if (instantFps > 1.0) {
                if (prevFps <= 1.0) instantFps else prevFps * 0.85 + instantFps * 0.15
            } else prevFps

            _stats.value = _stats.value.copy(
                elapsedMs = elapsedMs,
                columnCount = count,
                measuredFps = smoothedFps,
                isLineCalibrating = lineState?.isCalibrating ?: false,
                lineActivity = lineState?.activityNormalized ?: 0f,
                isObjectOnLine = lineState?.isObjectOnLine ?: false
            )

            val nowMs = SystemClock.uptimeMillis()
            if (nowMs - lastPreviewEmitMs >= 65L) {
                lastPreviewEmitMs = nowMs
                emitLivePreviewThumbnail()
            }
        } finally {
            image.close()
        }
    }

    private fun emitLivePreviewThumbnail() {
        val previewCols: List<IntArray>
        val h: Int
        synchronized(columnsLock) {
            if (capturedColumns.isEmpty()) return
            val maxPreviewCols = 220
            val start = (capturedColumns.size - maxPreviewCols).coerceAtLeast(0)
            previewCols = capturedColumns.subList(start, capturedColumns.size).toList()
            h = capturedStripHeight
        }
        val w = previewCols.size
        val targetH = minOf(h, 240)
        val stepY = (h.toFloat() / targetH.toFloat()).coerceAtLeast(1f)
        val pixels = IntArray(w * targetH)
        for (x in 0 until w) {
            val col = previewCols[x]
            for (y in 0 until targetH) {
                val srcY = (y * stepY).toInt().coerceIn(0, col.lastIndex)
                pixels[y * w + x] = col[srcY]
            }
        }
        val bmp = Bitmap.createBitmap(w, targetH, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, targetH)
        _liveStripPreview.value = bmp
    }

    private fun extractSlitColumn(image: Image): IntArray? {
        if (image.format != ImageFormat.YUV_420_888 || image.planes.size < 3) return null
        val w = image.width
        val h = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val uvRowStride = uPlane.rowStride
        val uvPixStride = uPlane.pixelStride

        val relRotation = (sensorOrientation - displayRotationDegrees.get() + 360) % 360

        return when (relRotation) {
            90, 270 -> {
                // Vertical screen line slices horizontally across sensor width at y = h / 2
                val outHeight = minOf(w, TARGET_STRIP_HEIGHT)
                val out = IntArray(outHeight)
                val fixedY = h / 2
                val uvY = fixedY shr 1
                val reverse = (relRotation == 270)
                for (i in 0 until outHeight) {
                    val sampleIdx = if (reverse) (outHeight - 1 - i) else i
                    val x = (sampleIdx * w) / outHeight
                    val yOffset = fixedY * yRowStride + x * yPixStride
                    val uvOffset = uvY * uvRowStride + (x shr 1) * uvPixStride

                    val yVal = yBuf.get(yOffset).toInt() and 0xFF
                    val uVal = (uBuf.get(uvOffset).toInt() and 0xFF) - 128
                    val vVal = (vBuf.get(uvOffset).toInt() and 0xFF) - 128

                    out[i] = yuvToArgb(yVal, uVal, vVal)
                }
                out
            }
            else -> {
                // Vertical screen line slices vertically across sensor height at x = w / 2
                val outHeight = minOf(h, TARGET_STRIP_HEIGHT)
                val out = IntArray(outHeight)
                val fixedX = w / 2
                val uvX = fixedX shr 1
                val reverse = (relRotation == 180)
                for (i in 0 until outHeight) {
                    val sampleIdx = if (reverse) (outHeight - 1 - i) else i
                    val y = (sampleIdx * h) / outHeight
                    val yOffset = y * yRowStride + fixedX * yPixStride
                    val uvOffset = (y shr 1) * uvRowStride + uvX * uvPixStride

                    val yVal = yBuf.get(yOffset).toInt() and 0xFF
                    val uVal = (uBuf.get(uvOffset).toInt() and 0xFF) - 128
                    val vVal = (vBuf.get(uvOffset).toInt() and 0xFF) - 128

                    out[i] = yuvToArgb(yVal, uVal, vVal)
                }
                out
            }
        }
    }

    private fun extractCenterLineLuma(image: Image): IntArray? {
        if (image.format != ImageFormat.YUV_420_888 || image.planes.isEmpty()) return null
        val w = image.width
        val h = image.height
        val yPlane = image.planes[0]
        val yBuf = yPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val sampleCount = 120
        val out = IntArray(sampleCount)

        val relRotation = (sensorOrientation - displayRotationDegrees.get() + 360) % 360
        when (relRotation) {
            90, 270 -> {
                val fixedY = h / 2
                val reverse = (relRotation == 270)
                for (i in 0 until sampleCount) {
                    val idx = if (reverse) (sampleCount - 1 - i) else i
                    val x = (idx * w) / sampleCount
                    val yOffset = fixedY * yRowStride + x * yPixStride
                    out[i] = yBuf.get(yOffset).toInt() and 0xFF
                }
            }
            else -> {
                val fixedX = w / 2
                val reverse = (relRotation == 180)
                for (i in 0 until sampleCount) {
                    val idx = if (reverse) (sampleCount - 1 - i) else i
                    val y = (idx * h) / sampleCount
                    val yOffset = y * yRowStride + fixedX * yPixStride
                    out[i] = yBuf.get(yOffset).toInt() and 0xFF
                }
            }
        }
        return out
    }

    private fun captureRawYuvSnapshot(image: Image): RawYuvSnapshot? {
        if (image.format != ImageFormat.YUV_420_888 || image.planes.size < 3) return null
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer.duplicate().apply { rewind() }
        val uBuf = uPlane.buffer.duplicate().apply { rewind() }
        val vBuf = vPlane.buffer.duplicate().apply { rewind() }

        val yBytes = ByteArray(yBuf.remaining()).also { yBuf.get(it) }
        val uBytes = ByteArray(uBuf.remaining()).also { uBuf.get(it) }
        val vBytes = ByteArray(vBuf.remaining()).also { vBuf.get(it) }

        val relRotation = (sensorOrientation - displayRotationDegrees.get() + 360) % 360
        return RawYuvSnapshot(
            width = image.width,
            height = image.height,
            yBytes = yBytes,
            uBytes = uBytes,
            vBytes = vBytes,
            yRowStride = yPlane.rowStride,
            yPixStride = yPlane.pixelStride,
            uvRowStride = uPlane.rowStride,
            uvPixStride = uPlane.pixelStride,
            relRotation = relRotation
        )
    }

    private inline fun yuvToArgb(y: Int, u: Int, v: Int): Int {
        val r = (y + ((1404 * v) shr 10)).coerceIn(0, 255)
        val g = (y - ((346 * u + 715 * v) shr 10)).coerceIn(0, 255)
        val b = (y + ((1774 * u) shr 10)).coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun release() {
        isRecording.set(false)
        isLineWatchArmed.set(false)
        closeSessionOnly()
        closeCameraOnly()
        stopBackgroundThread()
    }

    private fun closeSessionOnly() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { previewSurface?.release() }
        previewSurface = null
        _stats.value = _stats.value.copy(isPreviewReady = false)
    }

    private fun closeCameraOnly() {
        runCatching { cameraDevice?.close() }
        cameraDevice = null
    }

    private fun startBackgroundThread() {
        if (cameraThread != null) return
        cameraThread = HandlerThread("SlitScanCameraThread").apply {
            start()
            cameraHandler = Handler(looper)
        }
    }

    private fun stopBackgroundThread() {
        cameraThread?.quitSafely()
        runCatching { cameraThread?.join(500) }
        cameraThread = null
        cameraHandler = null
    }
}
