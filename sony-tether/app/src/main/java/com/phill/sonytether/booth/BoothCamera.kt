package com.phill.sonytether.booth

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import com.phill.sonytether.DiagLog
import kotlin.math.abs

/**
 * Câmera do aparelho para a Cabine de Fotos (Camera2): prévia num SurfaceView (o sistema já gira
 * e espelha a câmera da frente, como num espelho) e foto JPEG 4:3 em boa resolução, de pé. A foto
 * salva não é espelhada: texto em camiseta e faixa sai legível.
 */
class BoothCamera(context: Context, private val listener: Listener) {
    interface Listener {
        fun onOpened(previewSize: Size)
        fun onPhoto(jpeg: ByteArray)
        fun onError(message: String)

        /** Um quadro da rajada do boomerang (de pé, sem espelhar, como a foto). */
        fun onFrame(frame: android.graphics.Bitmap) {}
    }

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val thread = HandlerThread("cabine-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null

    /** Quadros pequenos (640×480) para o boomerang; só recebem enquanto a rajada está ligada. */
    private var frames: ImageReader? = null
    private var previewSurface: Surface? = null
    @Volatile private var burst = false
    private var lastFrame = 0L
    private var sensorOrientation = 270
    private var front = true

    /** A câmera escolhida: a da frente (ou a de trás), e os tamanhos 4:3 de prévia e foto. */
    private fun pick(wantFront: Boolean): Triple<String, Size, Size>? = runCatching {
        val facing = if (wantFront) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing }
            ?: manager.cameraIdList.firstOrNull() ?: return null
        val c = manager.getCameraCharacteristics(id)
        front = c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        sensorOrientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: if (front) 270 else 90
        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
        val jpegs = map.getOutputSizes(ImageFormat.JPEG).orEmpty().toList()
        val previews = map.getOutputSizes(android.view.SurfaceHolder::class.java).orEmpty().toList()
        // Foto: a maior 4:3 até 12 MP (mais que isso só pesa na memória da tirinha).
        val photo = jpegs.filter { fourThree(it) && it.width.toLong() * it.height <= 12_500_000 }.maxByOrNull { it.width.toLong() * it.height }
            ?: jpegs.maxByOrNull { it.width.toLong() * it.height } ?: return null
        val preview = previews.filter { fourThree(it) && it.width <= 1920 }.maxByOrNull { it.width.toLong() * it.height }
            ?: previews.minByOrNull { abs(it.width - 1440) } ?: return null
        Triple(id, preview, photo)
    }.getOrNull()

    private fun fourThree(s: Size) = abs(s.width.toFloat() / s.height - 4f / 3f) < 0.02f

    /** O tamanho da prévia (deitado, como a câmera entrega) antes de abrir, para preparar o SurfaceView. */
    fun previewSize(wantFront: Boolean): Size? = pick(wantFront)?.second

    /** Gira a foto JPEG para ficar de pé com o aparelho na orientação da tela ([displayDegrees]). */
    private var jpegRotation = 0

    @SuppressLint("MissingPermission")
    fun open(surface: Surface, wantFront: Boolean, displayDegrees: Int) {
        val (id, preview, photo) = pick(wantFront) ?: return listener.onError("Nenhuma câmera encontrada.")
        jpegRotation = if (front) (sensorOrientation + displayDegrees) % 360 else (sensorOrientation - displayDegrees + 360) % 360
        previewSurface = surface
        frames = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 3).apply {
            setOnImageAvailableListener({ r ->
                val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                image.use {
                    val now = android.os.SystemClock.elapsedRealtime()
                    // ~12 quadros por segundo: suave no GIF sem pesar o arquivo.
                    if (!burst || now - lastFrame < FRAME_MS) return@use
                    lastFrame = now
                    toBitmap(it)?.let { b -> listener.onFrame(b) }
                }
            }, handler)
        }
        reader = ImageReader.newInstance(photo.width, photo.height, ImageFormat.JPEG, 2).apply {
            setOnImageAvailableListener({ r ->
                r.acquireLatestImage()?.use { image ->
                    val buf = image.planes[0].buffer
                    val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                    listener.onPhoto(bytes)
                }
            }, handler)
        }
        try {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    device = d
                    @Suppress("DEPRECATION")
                    d.createCaptureSession(listOf(surface, reader!!.surface, frames!!.surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            session = s
                            runCatching {
                                val b = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                    addTarget(surface)
                                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                                }
                                s.setRepeatingRequest(b.build(), null, handler)
                                listener.onOpened(preview)
                            }.onFailure { listener.onError("A câmera não abriu a prévia: ${it.message}") }
                        }

                        override fun onConfigureFailed(s: CameraCaptureSession) = listener.onError("A câmera recusou a configuração.")
                    }, handler)
                }

                override fun onDisconnected(d: CameraDevice) {
                    d.close()
                    device = null
                    listener.onError("A câmera foi usada por outro app. Toque para tentar de novo.")
                }

                override fun onError(d: CameraDevice, error: Int) {
                    d.close()
                    device = null
                    listener.onError(if (error == ERROR_CAMERA_IN_USE || error == ERROR_MAX_CAMERAS_IN_USE) "A câmera está ocupada por outro app." else "Erro na câmera ($error).")
                }
            }, handler)
        } catch (e: Exception) {
            DiagLog.add("cabine de fotos: câmera ${e.javaClass.simpleName}: ${e.message}")
            listener.onError("Não deu para abrir a câmera: ${e.message}")
        }
    }

    private fun repeating(withFrames: Boolean): Boolean {
        val d = device ?: return false
        val s = session ?: return false
        val surface = previewSurface ?: return false
        return runCatching {
            val b = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                if (withFrames) frames?.let { addTarget(it.surface) }
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            }
            s.setRepeatingRequest(b.build(), null, handler)
            true
        }.getOrElse {
            DiagLog.add("cabine de fotos: rajada ${it.message}")
            false
        }
    }

    /** Liga a rajada: os quadros chegam em [Listener.onFrame] até [stopBurst]. */
    fun startBurst(): Boolean {
        lastFrame = 0L
        burst = true
        return repeating(true).also { if (!it) burst = false }
    }

    fun stopBurst() {
        burst = false
        repeating(false)
    }

    private fun toBitmap(image: android.media.Image): android.graphics.Bitmap? = runCatching {
        val w = image.width
        val h = image.height
        val (yP, uP, vP) = image.planes.let { Triple(it[0], it[1], it[2]) }
        fun bytes(b: java.nio.ByteBuffer) = ByteArray(b.remaining()).also { b.get(it) }
        // A foto JPEG gira com jpegRotation; o quadro gira igual (e também não é espelhado).
        val (px, size) = GifEncoder.yuvToArgb(w, h, bytes(yP.buffer), yP.rowStride, bytes(uP.buffer), bytes(vP.buffer), uP.rowStride, uP.pixelStride, jpegRotation)
        android.graphics.Bitmap.createBitmap(px, size.first, size.second, android.graphics.Bitmap.Config.ARGB_8888)
    }.getOrNull()

    /** Tira uma foto; ela chega em [Listener.onPhoto]. */
    fun capture(): Boolean {
        val d = device ?: return false
        val s = session ?: return false
        val r = reader ?: return false
        return runCatching {
            val b = d.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(r.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(CaptureRequest.JPEG_ORIENTATION, jpegRotation)
                set(CaptureRequest.JPEG_QUALITY, 94.toByte())
            }
            s.capture(b.build(), null, handler)
            true
        }.getOrElse {
            listener.onError("A foto falhou: ${it.message}")
            false
        }
    }

    fun close() {
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { reader?.close() }
        runCatching { frames?.close() }
        burst = false
        session = null
        device = null
        reader = null
        frames = null
    }

    companion object {
        const val FRAME_MS = 80L
    }

    fun release() {
        close()
        thread.quitSafely()
    }
}
