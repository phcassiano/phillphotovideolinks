package com.phill.sonytether.auto

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.hardware.camera2.params.MeteringRectangle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Range
import android.util.Size
import android.view.Surface
import android.view.SurfaceHolder
import com.phill.sonytether.DiagLog
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A câmera do próprio celular pelo Camera2: prévia na tela, quadros pequenos para a detecção
 * (numa thread só dela, que descarta quadro quando está ocupada, para a prévia nunca travar) e
 * JPEG em resolução cheia, em rajada curta, quando o Auto manda disparar.
 */
class AutoCamera(context: Context, private val listener: Listener) {

    interface Listener {
        /** Na thread da detecção. Os dados são cópias: podem ser guardados. */
        fun onFrame(frame: Frame)

        /** Na thread da câmera: uma foto da rajada chegou. */
        fun onPhoto(jpeg: ByteArray, index: Int, burst: Burst)

        /** Na thread da câmera: a rajada terminou ([photos] chegaram). */
        fun onBurstDone(burst: Burst, photos: Int, failed: Int)

        fun onOpened(caps: Capabilities)
        fun onError(message: String)
    }

    class Frame(val y: ByteArray, val nv21: ByteArray?, val width: Int, val height: Int, val rotation: Int, val meanLuma: Float, val time: Long)

    class Burst(val size: Int, val requestedAt: Long, val trigger: Any?) {
        /** Do quadro que disparou até a câmera começar a expor a primeira foto. */
        @Volatile var shutterAt = 0L
        var received = 0
        var failed = 0
        var done = false
    }

    class Lens(val id: String, val equivalentMm: Int) {
        val label get() = when {
            equivalentMm in 1..19 -> "Grande-angular ($equivalentMm mm)"
            equivalentMm in 20..35 -> "Principal ($equivalentMm mm)"
            equivalentMm > 35 -> "Tele ($equivalentMm mm)"
            else -> "Câmera $id"
        }
    }

    class Capabilities(
        val id: String,
        val sensorOrientation: Int,
        val manualSensor: Boolean,
        val isoRange: Range<Int>?,
        val exposureRange: Range<Long>?,
        val evRange: Range<Int>,
        val evStep: Float,
        val zoomRange: Range<Float>,
        val opticalZoom: Boolean,
        val afModes: IntArray,
        val minFocusDistance: Float,
        val awbModes: IntArray,
        val afRegions: Int,
        val aeRegions: Int,
        val raw: Boolean,
        val burst: Boolean,
        val level: Int,
        val jpegSize: Size,
        val previewSize: Size,
        val analysisSize: Size,
    ) {
        val canFocus get() = minFocusDistance > 0f
        val canLockFocusExactly get() = canFocus && manualSensor
        val levelName get() = when (level) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            else -> "EXTERNAL"
        }
    }

    /** O que o fotógrafo escolheu; [apply] põe nos pedidos. Só mexer na thread da tela e depois chamar [update]. */
    class Controls {
        var zoom = 1f
        var focusLocked = false
        var ev = 0
        var shutterPriority = false
        var minShutterNs = 1_000_000_000L / 1000
        var maxIso = 3200
        var awb = CaptureRequest.CONTROL_AWB_MODE_AUTO
        var needsNv21 = true
        /** Área (0..1, de pé como na tela) onde focar e medir a luz: a região da linha. */
        var focusArea: Box? = null
    }

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val cameraThread = HandlerThread("auto-camera").apply { start() }
    private val camera = Handler(cameraThread.looper)
    private val analysisThread = HandlerThread("auto-analysis").apply { start() }
    private val analysis = Handler(analysisThread.looper)

    val controls = Controls()

    /** Proporção da foto (lado maior ÷ menor): 16:9 sai 9:16 com o celular em pé; 4:3 sai 3:4. Vale no próximo [prepare]. */
    var ratio = WIDE
    @Volatile var caps: Capabilities? = null
        private set
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var analysisReader: ImageReader? = null
    private var jpegReader: ImageReader? = null
    private var activeArray: Rect? = null
    @Volatile private var busy = false
    @Volatile var rotation = 0
        private set
    @Volatile var lastIso = 0
        private set
    @Volatile var lastExposureNs = 0L
        private set
    private var lastFocusDistance = 0f
    private var iso = 400
    private var lumaFrames = 0
    @Volatile var tooDark = false
        private set
    private val bursts = ArrayDeque<Burst>()
    @Volatile private var closed = false

    fun lenses(): List<Lens> = runCatching {
        manager.cameraIdList.mapNotNull { id ->
            val c = manager.getCameraCharacteristics(id)
            if (c.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) return@mapNotNull null
            val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
            val sensor = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val eq = if (sensor != null && focal > 0) (focal * 43.27f / hypot(sensor.width, sensor.height)).roundToInt() else 0
            Lens(id, eq)
        }.sortedBy { it.equivalentMm }
    }.getOrDefault(emptyList())

    /** Lê o que a câmera [id] sabe fazer e escolhe os tamanhos, sem abrir. */
    fun prepare(id: String): Capabilities? {
        val c = runCatching { manager.getCameraCharacteristics(id) }.getOrElse {
            listener.onError("Não consegui ler a câmera $id: ${it.message}")
            return null
        }
        activeArray = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        return capabilities(id, c).also { caps = it }
    }

    /** Giro (horário) que deixa a imagem da câmera de pé, com a tela em [displayDegrees]. */
    fun uprightRotation(displayDegrees: Int) = ((caps?.sensorOrientation ?: 90) - displayDegrees + 360) % 360

    /**
     * Abre a câmera preparada em [prepare]. A prévia vai para a [surface] de um SurfaceView (já
     * no tamanho da prévia): o próprio Android a deixa de pé, em pé ou deitado.
     */
    @SuppressLint("MissingPermission")
    fun open(surface: Surface, displayDegrees: Int) {
        closed = false
        val newCaps = caps ?: return
        val id = newCaps.id
        rotation = uprightRotation(displayDegrees)
        previewSurface = surface
        analysisReader = ImageReader.newInstance(newCaps.analysisSize.width, newCaps.analysisSize.height, ImageFormat.YUV_420_888, 3).apply {
            setOnImageAvailableListener({ onAnalysisImage(it) }, analysis)
        }
        jpegReader = ImageReader.newInstance(newCaps.jpegSize.width, newCaps.jpegSize.height, ImageFormat.JPEG, 6).apply {
            setOnImageAvailableListener({ onJpeg(it) }, camera)
        }
        DiagLog.add("auto: abrindo câmera $id (${newCaps.levelName}), foto ${newCaps.jpegSize}, prévia ${newCaps.previewSize}, análise ${newCaps.analysisSize}, giro $rotation°")
        try {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    if (closed) { d.close(); return }
                    device = d
                    startSession(d)
                }

                override fun onDisconnected(d: CameraDevice) {
                    d.close()
                    if (device === d) device = null
                    if (!closed) listener.onError("A câmera foi desconectada (outro app pode ter usado).")
                }

                override fun onError(d: CameraDevice, error: Int) {
                    d.close()
                    if (device === d) device = null
                    if (!closed) listener.onError("Erro da câmera ($error).")
                }
            }, camera)
        } catch (e: Exception) {
            listener.onError("Não consegui abrir a câmera: ${e.message}")
        }
    }

    private fun startSession(d: CameraDevice) {
        val outputs = listOfNotNull(previewSurface, analysisReader?.surface, jpegReader?.surface).map { OutputConfiguration(it) }
        val config = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, { camera.post(it) }, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {
                if (closed) { s.close(); return }
                session = s
                update()
                caps?.let(listener::onOpened)
            }

            override fun onConfigureFailed(s: CameraCaptureSession) {
                listener.onError("O aparelho recusou a configuração da câmera.")
            }
        })
        runCatching { d.createCaptureSession(config) }.onFailure { listener.onError("Não consegui configurar a câmera: ${it.message}") }
    }

    /** Reaplica os controles na prévia (zoom, foco, exposição, balanço de branco). */
    fun update() = camera.post {
        val d = device ?: return@post
        val s = session ?: return@post
        runCatching {
            val b = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            previewSurface?.let(b::addTarget)
            analysisReader?.surface?.let(b::addTarget)
            apply(b, still = false)
            s.setRepeatingRequest(b.build(), repeating, camera)
        }.onFailure { DiagLog.add("auto: prévia falhou: ${it.message}") }
    }

    private val repeating = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: TotalCaptureResult) {
            result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { lastIso = it }
            result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { lastExposureNs = it }
            result.get(CaptureResult.LENS_FOCUS_DISTANCE)?.let { if (!controls.focusLocked) lastFocusDistance = it }
        }
    }

    private fun apply(b: CaptureRequest.Builder, still: Boolean) {
        val k = caps ?: return
        val c = controls
        b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
        val zoom = c.zoom.coerceIn(k.zoomRange.lower, k.zoomRange.upper)
        if (Build.VERSION.SDK_INT >= 30 && k.opticalZoom) {
            b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
        } else activeArray?.let { a ->
            val w = (a.width() / zoom).toInt()
            val h = (a.height() / zoom).toInt()
            b.set(CaptureRequest.SCALER_CROP_REGION, Rect(a.centerX() - w / 2, a.centerY() - h / 2, a.centerX() + w / 2, a.centerY() + h / 2))
        }
        when {
            !k.canFocus -> {}
            c.focusLocked && k.canLockFocusExactly -> {
                b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                b.set(CaptureRequest.LENS_FOCUS_DISTANCE, lastFocusDistance)
            }
            // Sem controle manual: o modo AUTO sem gatilho fica onde estava.
            c.focusLocked -> b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE in k.afModes ->
                b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        val manual = c.shutterPriority && k.manualSensor && k.exposureRange != null && k.isoRange != null
        if (manual) {
            val exposure = c.minShutterNs.coerceIn(k.exposureRange!!.lower, k.exposureRange.upper)
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exposure)
            b.set(CaptureRequest.SENSOR_SENSITIVITY, iso.coerceIn(k.isoRange!!.lower, minOf(c.maxIso, k.isoRange.upper)))
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, max(exposure, 33_333_333L))
        } else {
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, c.ev.coerceIn(k.evRange.lower, k.evRange.upper))
        }
        if (c.awb in k.awbModes) b.set(CaptureRequest.CONTROL_AWB_MODE, c.awb)
        meteringRegion(c.focusArea)?.let { m ->
            if (k.afRegions > 0 && !c.focusLocked) b.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(m))
            if (k.aeRegions > 0 && !manual) b.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(m))
        }
        if (still) {
            b.set(CaptureRequest.JPEG_QUALITY, 95.toByte())
            b.set(CaptureRequest.JPEG_ORIENTATION, rotation)
            b.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
        }
    }

    /**
     * A área da tela (de pé) no sensor: desfaz o giro, encaixa na parte do sensor que a prévia
     * mostra (16:9 corta em cima e embaixo) e, sem zoom pelo CONTROL_ZOOM_RATIO, no recorte do zoom.
     */
    private fun meteringRegion(area: Box?): MeteringRectangle? {
        val a = area ?: return null
        val k = caps ?: return null
        val full = activeArray ?: return null
        val crop = if (Build.VERSION.SDK_INT >= 30 && k.opticalZoom) Rect(full) else {
            val zoom = controls.zoom.coerceIn(k.zoomRange.lower, k.zoomRange.upper)
            val w = (full.width() / zoom).toInt()
            val h = (full.height() / zoom).toInt()
            Rect(full.centerX() - w / 2, full.centerY() - h / 2, full.centerX() + w / 2, full.centerY() + h / 2)
        }
        val s = MotionDetector.rotate(a, (360 - rotation) % 360)
        // Parte do sensor que a imagem analisada cobre (mesma proporção da análise).
        val ratio = k.analysisSize.width.toFloat() / k.analysisSize.height
        var vw = crop.width().toFloat()
        var vh = vw / ratio
        if (vh > crop.height()) { vh = crop.height().toFloat(); vw = vh * ratio }
        val ox = crop.left + (crop.width() - vw) / 2
        val oy = crop.top + (crop.height() - vh) / 2
        val l = (ox + s.left * vw).roundToInt().coerceIn(full.left, full.right - 1)
        val t = (oy + s.top * vh).roundToInt().coerceIn(full.top, full.bottom - 1)
        val r = (ox + s.right * vw).roundToInt().coerceIn(l + 1, full.right)
        val bo = (oy + s.bottom * vh).roundToInt().coerceIn(t + 1, full.bottom)
        return MeteringRectangle(l, t, r - l, bo - t, MeteringRectangle.METERING_WEIGHT_MAX)
    }

    /** Dispara [size] fotos seguidas. [trigger] volta no [Listener] (o quadro que disparou). */
    fun capture(size: Int, trigger: Any?, intervalMs: Int = 0): Burst? {
        val burst = Burst(size, SystemClock.elapsedRealtime(), trigger)
        camera.post {
            val d = device
            val s = session
            val reader = jpegReader
            if (d == null || s == null || reader == null) {
                burst.failed = size
                finish(burst)
                return@post
            }
            runCatching {
                val requests = (0 until size).map {
                    d.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                        addTarget(reader.surface)
                        previewSurface?.let(::addTarget)
                        apply(this, still = true)
                    }.build()
                }
                bursts.addLast(burst)
                val callback = object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureStarted(session: CameraCaptureSession, request: CaptureRequest, timestamp: Long, frameNumber: Long) {
                        if (burst.shutterAt == 0L) burst.shutterAt = SystemClock.elapsedRealtime()
                    }

                    override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                        burst.failed++
                        DiagLog.add("auto: foto falhou (motivo ${failure.reason})")
                        if (burst.received + burst.failed >= burst.size) finish(burst)
                    }
                }
                if (intervalMs <= 0 || size == 1) {
                    s.captureBurst(requests, callback, camera)
                } else {
                    // Fotos espaçadas: cobre mais da passada do atleta (perna no ar, pé no chão).
                    requests.forEachIndexed { i, r ->
                        camera.postDelayed({
                            if (!burst.done && session === s) runCatching { s.capture(r, callback, camera) }.onFailure {
                                burst.failed++
                                if (burst.received + burst.failed >= burst.size) finish(burst)
                            }
                        }, i.toLong() * intervalMs)
                    }
                }
                // Se a câmera não responder, a rajada não fica pendurada para sempre.
                camera.postDelayed({ if (!burst.done) { burst.failed = burst.size - burst.received; finish(burst) } }, 6000L + size * (1500L + intervalMs))
            }.onFailure {
                DiagLog.add("auto: disparo falhou: ${it.message}")
                burst.failed = size
                finish(burst)
            }
        }
        return burst
    }

    private fun finish(burst: Burst) {
        if (burst.done) return
        burst.done = true
        bursts.remove(burst)
        listener.onBurstDone(burst, burst.received, burst.failed)
    }

    private fun onJpeg(reader: ImageReader) {
        val image = runCatching { reader.acquireNextImage() }.getOrNull() ?: return
        val bytes = image.use { img -> img.planes[0].buffer.let { b -> ByteArray(b.remaining()).also { b.get(it) } } }
        val burst = bursts.firstOrNull { !it.done } ?: return
        burst.received++
        listener.onPhoto(bytes, burst.received, burst)
        if (burst.received + burst.failed >= burst.size) finish(burst)
    }

    private fun onAnalysisImage(reader: ImageReader) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        if (busy) {
            image.close()
            return
        }
        busy = true
        val frame = try {
            toFrame(image)
        } finally {
            image.close()
        }
        try {
            if (controls.shutterPriority) adjustIso(frame.meanLuma)
            listener.onFrame(frame)
        } catch (e: Exception) {
            DiagLog.add("auto: detecção falhou: ${e.message}")
        } finally {
            busy = false
        }
    }

    private fun adjustIso(mean: Float) {
        val k = caps ?: return
        val range = k.isoRange ?: return
        if (++lumaFrames % 6 != 0) return
        val target = ExposureLoop.target(controls.ev * k.evStep)
        val maxIso = minOf(controls.maxIso, range.upper)
        val next = ExposureLoop.next(iso, mean, target, range.lower, maxIso)
        tooDark = ExposureLoop.tooDark(next, mean, target, maxIso)
        if (next != iso) {
            iso = next
            update()
        }
    }

    private fun toFrame(image: Image): Frame {
        val w = image.width
        val h = image.height
        val yPlane = image.planes[0]
        val y = ByteArray(w * h)
        val buf = yPlane.buffer
        val stride = yPlane.rowStride
        for (row in 0 until h) {
            buf.position(row * stride)
            buf.get(y, row * w, w)
        }
        var sum = 0L
        var n = 0
        for (i in y.indices step 37) { sum += y[i].toInt() and 0xFF; n++ }
        val nv21 = if (controls.needsNv21) {
            val out = ByteArray(w * h * 3 / 2)
            System.arraycopy(y, 0, out, 0, w * h)
            val u = image.planes[1]
            val v = image.planes[2]
            val ub = u.buffer
            val vb = v.buffer
            var pos = w * h
            for (row in 0 until h / 2) for (col in 0 until w / 2) {
                val i = row * u.rowStride + col * u.pixelStride
                val j = row * v.rowStride + col * v.pixelStride
                out[pos++] = vb.get(j)
                out[pos++] = ub.get(i)
            }
            out
        } else null
        return Frame(y, nv21, w, h, rotation, sum.toFloat() / n, SystemClock.elapsedRealtime())
    }

    fun close() {
        closed = true
        camera.post {
            runCatching { session?.close() }
            runCatching { device?.close() }
            session = null
            device = null
            analysisReader?.close()
            jpegReader?.close()
            analysisReader = null
            jpegReader = null
            previewSurface = null
            bursts.toList().forEach { it.failed = it.size - it.received; finish(it) }
        }
    }

    fun release() {
        close()
        cameraThread.quitSafely()
        analysisThread.quitSafely()
    }

    private fun capabilities(id: String, c: CameraCharacteristics): Capabilities {
        val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!
        val jpegs = map.getOutputSizes(ImageFormat.JPEG).orEmpty().toList()
        val jpeg = pickLargest(jpegs.filter { sameRatio(it, ratio) })
            ?: pickLargest(jpegs.filter { isFourThree(it) }) ?: pickLargest(jpegs)!!
        if (!sameRatio(jpeg, ratio)) DiagLog.add("auto: o aparelho não tem foto na proporção pedida; usando ${jpeg.width}×${jpeg.height}")
        val ratio = jpeg.width.toFloat() / jpeg.height
        val previews = map.getOutputSizes(SurfaceHolder::class.java).orEmpty().toList()
        val preview = pickLargest(previews.filter { sameRatio(it, ratio) && it.width <= 1920 && it.height <= 1440 })
            ?: pickLargest(previews.filter { it.width <= 1920 && it.height <= 1080 }) ?: previews.first()
        val yuvs = map.getOutputSizes(ImageFormat.YUV_420_888).orEmpty().toList()
        val analysis = pickLargest(yuvs.filter { sameRatio(it, ratio) && it.width <= 640 })
            ?: pickLargest(yuvs.filter { it.width <= 640 }) ?: yuvs.first()
        val zoomRange = if (Build.VERSION.SDK_INT >= 30) c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) else null
        return Capabilities(
            id = id,
            sensorOrientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
            manualSensor = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps,
            isoRange = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE),
            exposureRange = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE),
            evRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(0, 0),
            evStep = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0f,
            zoomRange = zoomRange ?: Range(1f, c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f),
            opticalZoom = zoomRange != null,
            afModes = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0),
            minFocusDistance = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f,
            awbModes = c.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: IntArray(0),
            afRegions = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0,
            aeRegions = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0,
            raw = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW in caps,
            burst = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE in caps,
            level = c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL) ?: 0,
            jpegSize = jpeg,
            previewSize = preview,
            analysisSize = analysis,
        )
    }

    companion object {
        const val WIDE = 16f / 9f
        const val CLASSIC = 4f / 3f
    }

    private fun pickLargest(sizes: List<Size>) = sizes.maxByOrNull { it.width.toLong() * it.height }
    private fun isFourThree(s: Size) = sameRatio(s, 4f / 3f)
    private fun sameRatio(s: Size, ratio: Float) = abs(s.width.toFloat() / s.height - ratio) < 0.02f
}
