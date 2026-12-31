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
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Parte da tela do fotógrafo (MainActivity): Upload em tempo real (Fotop, Banlek), avisos do evento e escolhas de mostrar ao cliente e da marca.

/** O visual da versão de venda: preset, edição e recorte, sem a marca d'água (o comprador recebe a foto limpa). */
internal fun MainActivity.saleLook(photo: SessionPhoto, base: Look = look): Look {
    val full = lookFor(photo, base)
    return Look(full.preset, null, "${presetSignature()}|${photo.edit.signature}", full.manual, full.shape)
}

internal fun MainActivity.liveLine(target: LiveTarget): String {
    val settings = live.getValue(target)
    val copies = shoot.photos.filter { !it.deleted }.mapNotNull { settings.copy(it)?.let { c -> it to c } }
    val stale = copies.count { (p, c) -> c.with != saleLook(p).signature }
    val waiting = livePending.getValue(target).get()
    val failed = liveFailed.getValue(target).get()
    return buildString {
        append("${target.title}: ${if (settings.auto) "ligado" else "desligado"} · ${copies.size} na pasta")
        if (waiting > 0) append(" · $waiting na fila")
        if (failed > 0) append(" · $failed com problema")
        if (stale > 0) append(" · $stale com o visual antigo")
        if (settings.auto && alerts.any { it.key == "internet" }) append(" · sem internet")
        if (target == LiveTarget.BANLEK && banlek.settings.enabled) append(" · ${banlekLine()}")
    }
}

/** "álbum X: 3 na fila, 1 enviando, 12 enviadas, 1 com erro" (o envio direto pelo FTP da Banlek). */
internal fun MainActivity.banlekLine(): String {
    val st = banlek.settings
    if (st.album.isBlank()) return "FTP: escolha o álbum"
    val c = banlek.queue.counts()
    fun n(vararg states: com.phill.sonytether.banlek.BanlekState) = states.sumOf { c[it] ?: 0 }
    val waiting = n(com.phill.sonytether.banlek.BanlekState.WAITING, com.phill.sonytether.banlek.BanlekState.RETRY)
    val errors = n(com.phill.sonytether.banlek.BanlekState.FAILED)
    return buildString {
        append("álbum ${st.album}")
        if (st.paused) append(" (pausado)")
        append(": ${n(com.phill.sonytether.banlek.BanlekState.SENT)} enviadas")
        if (waiting > 0) append(", $waiting na fila")
        if (n(com.phill.sonytether.banlek.BanlekState.SENDING) > 0) append(", enviando")
        if (errors > 0) append(", $errors com erro")
    }
}

/** Recalcula os avisos; um aviso novo também aparece numa mensagem rápida. */
internal fun MainActivity.refreshAlerts() {
    if (!hasAlertBanner || isDestroyed) return
    val battery = Alerts.tabletBattery(this)
    val uploading = LiveTarget.values().filter { live.getValue(it).auto }.map { it.title }
    val now = listOfNotNull(
        Alerts.storage(Alerts.freeBytes(), photoBytes),
        Alerts.cameraBattery(cameraBattery),
        Alerts.tabletBattery(battery?.first, battery?.second ?: true),
        Alerts.internet(Alerts.online(this), uploading),
    )
    val fresh = now.filter { a -> alerts.none { it.key == a.key } }
    val internetChanged = (now.any { it.key == "internet" }) != (alerts.any { it.key == "internet" })
    alerts = now
    alertBanner.visibility = if (now.isEmpty()) View.GONE else View.VISIBLE
    alertBanner.text = "⚠  " + now.joinToString(" · ") { it.short } + "  ›"
    fresh.firstOrNull()?.let { Toast.makeText(this, "${it.short}. ${it.detail}", Toast.LENGTH_LONG).show() }
    if (internetChanged) updatePrintButtons()
}

internal fun MainActivity.showAlerts() {
    if (alerts.isEmpty()) return
    AlertDialog.Builder(this)
        .setTitle("Avisos")
        .setMessage(alerts.joinToString("\n\n") { "${it.short}\n${it.detail}" })
        .setPositiveButton("OK", null)
        .show()
}

/** Só as plataformas em uso (ligadas ou com fotos na pasta); null se nenhuma. */
internal fun MainActivity.liveSummary(): String? = LiveTarget.values()
    .filter { t -> live.getValue(t).auto || shoot.photos.any { live.getValue(t).copy(it) != null } }
    .joinToString("\n") { liveLine(it) }.ifEmpty { null }

/** Contadores embaixo dos cards: aparecem só quando há algo acontecendo. */
internal fun MainActivity.showOnly(view: TextView, text: String?) {
    view.text = text ?: ""
    view.visibility = if (text == null) View.GONE else View.VISIBLE
}

/** Escolher a plataforma do upload em tempo real. */
internal fun MainActivity.chooseLive() {
    val targets = LiveTarget.values()
    AlertDialog.Builder(this)
        .setTitle("Upload em tempo real")
        .setItems(targets.map { liveLine(it) }.toTypedArray()) { _, i -> editLive(targets[i]) }
        .setNegativeButton("Fechar", null)
        .show()
}

/** Envio na hora: a foto entra (ou sai) da pasta de cada plataforma ligada, conforme as regras dela. */
internal fun MainActivity.autoUpload(photo: SessionPhoto) {
    if (photo.deleted) return
    for ((target, settings) in live) {
        if (!settings.auto) continue
        if (settings.wants(photo)) {
            val copy = settings.copy(photo)
            if (copy == null || copy.with != saleLook(photo).signature) exportLive(target, listOf(photo), announce = false)
        } else if (settings.copy(photo) != null) {
            removeLive(target, photo)
        }
    }
}

internal fun MainActivity.removeLive(target: LiveTarget, photo: SessionPhoto) {
    val copy = photo.uploads.remove(target.id) ?: return
    if (target == LiveTarget.BANLEK) {
        val name = Bibs.fileName(photo.bibs, FotopExport.fileName(shoot.name, shoot.created, photo.number))
        val album = banlek.settings.album
        processor.execute { banlek.queue.cancel(album, name) }
    }
    processor.execute { PhotoStore.delete(this, copy.uri) }
    sessions.save(shoot)
    updatePrintButtons()
}

/**
 * Gera (ou refaz, se o visual mudou) a cópia para a plataforma: 3000 px no lado maior, JPEG,
 * nome único sem acento, na pasta ao vivo dela. Roda no [processor].
 */
internal fun MainActivity.exportLive(target: LiveTarget, list: List<SessionPhoto>, announce: Boolean) {
    val base = look
    val s = shoot
    val settings = live.getValue(target)
    if (announce) setStatus("${target.title}: preparando ${list.size} foto(s)…")
    val pending = livePending.getValue(target)
    pending.addAndGet(list.size)
    updatePrintButtons()
    processor.execute {
        var done = 0
        var failed = 0
        list.forEachIndexed { i, photo ->
          try {
            if (photo.deleted) return@forEachIndexed
            val look = saleLook(photo, base)
            val round = settings.round
            val old = photo.uploads[target.id]
            if (old != null && old.round == round && old.with == look.signature && PhotoStore.canRead(this, old.uri)) return@forEachIndexed
            if (announce && list.size > 1) main.post { setStatus("${target.title}: ${i + 1} de ${list.size}…") }
            try {
                val data = photo.original?.let { PhotoStore.readBytes(this, it) }
                val decoded = data?.let { PhotoStore.decodePreview(it, Darkroom.EXPORT_PX) }
                if (decoded == null) {
                    failed++
                    return@forEachIndexed
                }
                val edited = look.apply(decoded)
                val large = target.canSendLarge && settings.large
                val (w, h) = if (large) edited.width to edited.height else FotopExport.targetSize(edited.width, edited.height)
                val out = if (w == edited.width && h == edited.height) edited else Bitmap.createScaledBitmap(edited, w, h, true).also { edited.recycle() }
                // A cópia antiga sai (na pasta ao vivo, o nome igual substitui a foto na plataforma).
                old?.let { PhotoStore.delete(this, it.uri) }
                val name = Bibs.fileName(photo.bibs, FotopExport.fileName(s.name, s.created, photo.number))
                // O mesmo JPEG final vai para a pasta e, na Banlek, para a fila do FTP (sem reler o arquivo).
                val jpeg = ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, if (large) 93 else FotopExport.QUALITY, it) }.toByteArray()
                val uri = PhotoStore.saveJpegBytes(this, target.folderFor(printFrame.title), name, jpeg)
                out.recycle()
                if (uri != null && target == LiveTarget.BANLEK && !photo.deleted) banlek.enqueue("${s.id}/${photo.number}", name, uri, jpeg)
                if (uri != null && !photo.deleted) {
                    photo.uploads[target.id] = LiveCopy(uri, look.signature, round)
                    done++
                } else {
                    if (uri != null) PhotoStore.delete(this, uri)
                    photo.uploads.remove(target.id)
                    failed++
                }
            } catch (e: Throwable) {
                failed++
                DiagLog.add("${target.id}: ${photo.name} falhou (${e.javaClass.simpleName}: ${e.message})")
                System.gc()
            }
          } finally {
            pending.decrementAndGet()
            main.post { updatePrintButtons() }
          }
        }
        if (failed > 0) liveFailed.getValue(target).addAndGet(failed)
        main.post {
            sessions.save(s)
            updatePrintButtons()
            if (announce) {
                setStatus(
                    if (failed == 0) "${target.title}: $done foto(s) na pasta ${target.path}${if (target == LiveTarget.DRIVE) " › ${LiveTarget.eventFolder(printFrame.title)}" else ""}."
                    else "${target.title}: $done na pasta, $failed com problema (veja o Diagnóstico).",
                )
            }
        }
    }
}

/** Os jeitos de mostrar as fotos ao cliente, num lugar só. */
internal fun MainActivity.chooseShow() {
    val on = server?.running == true
    val options = listOf(
        "Esta foto com QR para baixar (tela cheia)" to { showPhotoWithQr() },
        "Passar sozinho no tablet (exibição em tela cheia)" to { choosePresentation() },
        "O cliente navega no tablet (modo cliente)" to { switchClientMode(true) },
        "No celular do cliente (QR Code da galeria)${if (on) " · no ar" else ""}" to { showQr() },
        "Na TV ou no notebook (slideshow)${if (on) " · no ar" else ""}" to { showSlideshow() },
    )
    AlertDialog.Builder(this)
        .setTitle("Mostrar ao cliente")
        .setItems(options.map { it.first }.toTypedArray()) { _, i -> options[i].second() }
        .setNegativeButton("Fechar", null)
        .show()
}

internal fun MainActivity.chooseBrand() {
    val options = listOf(
        "${watermarkLabel.replaceFirstChar { it.uppercase() }} (nas fotos)" to { editWatermark() },
        "Nome, Instagram e WhatsApp na galeria do cliente${brandSettings.studio.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""}" to { editBrand() },
        "Moldura e selo da impressão" to { editPrintFrame() },
    )
    AlertDialog.Builder(this)
        .setTitle("Sua marca")
        .setItems(options.map { it.first }.toTypedArray()) { _, i -> options[i].second() }
        .setNegativeButton("Fechar", null)
        .show()
}
