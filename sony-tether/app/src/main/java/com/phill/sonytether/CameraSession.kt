package com.phill.sonytether

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.phill.sonytether.ptp.PtpException
import com.phill.sonytether.ptp.PtpUsb

/**
 * Thread única que fala com a câmera (Sony, Canon, Nikon ou outra câmera PTP): conecta e
 * baixa cada foto nova assim que ela é tirada. Todos os avisos para a tela chegam na thread principal.
 */
class CameraSession(
    private val context: Context,
    val device: UsbDevice,
    private val connection: UsbDeviceConnection,
    private val iface: UsbInterface,
    private val listener: Listener,
    /** Nome e pasta de cada foto que chega, pelo nome que ela tem na câmera. */
    private val target: (String) -> ShotTarget,
) : Thread("camera") {

    interface Listener {
        fun onStatus(text: String)
        fun onConnected(model: String)

        /** Foto recebida e salva como veio da câmera ([original] é null se não deu para salvar). */
        fun onShot(target: ShotTarget, data: ByteArray, original: Uri?)
        fun onDisconnected(session: CameraSession, reason: String?)

        /** Bateria da câmera em %, quando ela informa (a cada minuto). */
        fun onBattery(percent: Int) {}
    }

    @Volatile
    private var running = true

    private val main = Handler(Looper.getMainLooper())

    fun shutdown() {
        running = false
        interrupt()
    }

    override fun run() {
        var reason: String? = null
        var camera: CameraDriver? = null
        try {
            // Uma sessão por vez no cabo: a anterior (de outra tela ou de antes) solta a câmera primeiro.
            val previous = synchronized(LOCK) { active.also { active = this } }
            if (previous != null && previous !== this && previous.isAlive) {
                DiagLog.add("encerrando a sessão anterior antes de conectar")
                previous.shutdown()
                previous.join(5000)
            }
            if (!running) return
            DiagLog.describe(device)
            DiagLog.add("usando a interface #${iface.id} (classe ${iface.interfaceClass})")
            camera = Cameras.create(device.vendorId, PtpUsb(connection, iface))
            connectWithRetries(camera)
            ui { listener.onConnected(device.productName ?: camera.brand) }
            loop(camera)
        } catch (e: InterruptedException) {
            // Encerrada pela tela.
        } catch (e: Exception) {
            if (running) reason = e.message ?: e.javaClass.simpleName
            DiagLog.add("sessão encerrada: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            synchronized(LOCK) { if (active === this) active = null }
            if (camera != null) camera.close() else runCatching { connection.close() }
            main.post { listener.onDisconnected(this, reason) }
        }
    }

    /** A câmera pode estar presa numa conexão anterior ou ainda trocando de modo: destrava e tenta de novo. */
    private fun connectWithRetries(camera: CameraDriver) {
        for (attempt in 1..CONNECT_ATTEMPTS) {
            ui { listener.onStatus(if (attempt == 1) "Conectando à ${camera.brand}…" else "Tentando de novo ($attempt de $CONNECT_ATTEMPTS)…") }
            DiagLog.add("conectar: tentativa $attempt")
            if (attempt > 1) Thread.sleep(1500)
            camera.recover()
            try {
                camera.connect()
                DiagLog.add("conectado: ${camera.describe()}")
                return
            } catch (e: PtpException) {
                if (attempt == CONNECT_ATTEMPTS || !running) throw e
            }
        }
    }

    private fun loop(camera: CameraDriver) {
        var batteryAt = 0L
        while (running) {
            Thread.sleep(POLL_MS)
            if (System.currentTimeMillis() - batteryAt > BATTERY_MS) {
                batteryAt = System.currentTimeMillis()
                // Só uma leitura: se a câmera não informar, nada muda (e a conexão segue).
                val level = runCatching { camera.battery() }.onFailure { DiagLog.add("bateria: não deu para ler (${it.message})") }.getOrNull()
                if (level != null) ui { listener.onBattery(level) }
            }
            for (shot in camera.poll()) {
                if (!running) break
                val to = target(shot.name)
                if (!running) break
                DiagLog.add("foto ${shot.name} → ${to.name}, ${shot.data.size} bytes")
                val uri = PhotoStore.saveOriginal(context, to.session.folder, to.name, shot.data)
                ui { listener.onShot(to, shot.data, uri) }
            }
        }
    }

    private fun ui(block: () -> Unit) {
        main.post { if (running) block() }
    }

    private companion object {
        val LOCK = Any()
        var active: CameraSession? = null
        const val CONNECT_ATTEMPTS = 3
        const val POLL_MS = 400L
        const val BATTERY_MS = 60_000L
    }
}
