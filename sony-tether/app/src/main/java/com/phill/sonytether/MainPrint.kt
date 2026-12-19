package com.phill.sonytether

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.phill.sonytether.MainActivity.Companion.PRINT_SOURCE_PX
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Parte da tela do fotógrafo (MainActivity): Impressão na Canon Selphy (moldura, selo, fila de favoritas).

/** Favoritas visíveis que ainda não foram impressas: a fila do ♥. */
internal fun MainActivity.favoritesToPrint() = visiblePhotos().filter { it.favorite && it.printed == 0 }.reversed()

internal fun MainActivity.updatePrintButtons() {
    if (!hasPrintButton) return
    val queue = favoritesToPrint().size
    printButton.isEnabled = current != null
    printFavoritesButton.text = if (queue == 0) "Imprimir favoritas" else "Imprimir favoritas\n$queue nova${if (queue == 1) "" else "s"}"
    printFavoritesButton.isEnabled = queue > 0
    val sent = shoot.photos.sumOf { it.printed }
    showOnly(salesCounter, salesSummary().takeUnless { it.startsWith("Nenhuma") })
    showOnly(liveCounter, liveSummary())
    showOnly(eventStatus, liveSummary())
    updateEventButton()
    showOnly(printCounter, if (sent == 0) null else "$sent ${if (sent == 1) "impressão" else "impressões"} nesta sessão" +
        if (printFrame.viaSelphyApp) " · pelo app SELPHY" else " · pela impressão do Android")
}

/**
 * Monta cada foto na moldura (papel 10×15), guarda em Impressas e manda para a impressora:
 * pela impressão do Android ou pelo app SELPHY Photo Layout, como estiver nos ajustes.
 */
internal fun MainActivity.printPhotos(list: List<SessionPhoto>) {
    if (list.isEmpty() || !requireLicense()) return
    val look = look
    val s = shoot
    val frame = printFrame.snapshot(brandSettings.studio, brandSettings.instagram)
    val viaApp = printFrame.viaSelphyApp
    val tagged = sales.printTag
    val phone = sales.whatsapp
    val event = frame.title.ifBlank { s.name }
    setStatus(if (list.size == 1) "Montando a foto na moldura…" else "Montando ${list.size} fotos na moldura…")
    processor.execute {
        val pages = list.mapIndexedNotNull { i, photo ->
            if (list.size > 1) main.post { setStatus("Montando ${i + 1} de ${list.size}…") }
            try {
                val tag = if (tagged) PrintLayout.Tag(SalesSettings.label(photo.number), SalesSettings.whatsappLink(phone, photo.number, event)) else null
                printPage(photo, look, s, frame, tag)?.let { photo to it }
            } catch (e: Throwable) {
                DiagLog.add("imprimir: ${photo.name} falhou (${e.javaClass.simpleName}: ${e.message})")
                System.gc()
                null
            }
        }
        main.post {
            if (pages.isEmpty()) {
                setStatus("Não deu para montar as fotos para impressão.")
                return@post
            }
            pages.forEach { (photo, _) ->
                photo.printed++
                updateMarks(photo)
            }
            sessions.save(s)
            updatePrintButtons()
            val uris = pages.map { it.second }
            if (viaApp) {
                send(uris, "Imprimir com")
                setStatus("Escolha o SELPHY Photo Layout para imprimir.")
            } else {
                try {
                    PhotoPrinting.print(this, "Revela ${s.name}", uris)
                    setStatus(if (uris.size == 1) "Foto pronta: escolha a Selphy e toque em imprimir." else "${uris.size} fotos prontas: escolha a Selphy e toque em imprimir.")
                } catch (e: Exception) {
                    DiagLog.add("imprimir: ${e.javaClass.simpleName}: ${e.message}")
                    send(uris, "Imprimir com")
                }
            }
        }
    }
}

/** Uma foto montada na moldura e salva em Impressas. Roda no [processor]. */
internal fun MainActivity.printPage(photo: SessionPhoto, look: Look, s: ShootSession, frame: PrintFrame.Snapshot, tag: PrintLayout.Tag?): Uri? {
    val uri = prepare(photo, look, s) ?: return null
    val data = PhotoStore.readBytes(this, uri) ?: return null
    val bitmap = PhotoStore.decodePreview(data, PRINT_SOURCE_PX) ?: return null
    val composed = PrintLayout.compose(bitmap, frame, tag)
    bitmap.recycle()
    val name = "${photo.base}_impressao_${System.currentTimeMillis() % 100_000}.jpg"
    return PhotoStore.saveJpeg(this, "${s.folder}/Impressas", name, composed).also { composed.recycle() }
}
