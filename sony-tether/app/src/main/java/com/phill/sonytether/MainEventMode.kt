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
import com.phill.sonytether.MainActivity.Companion.KEY_EVENT_MODE
import com.phill.sonytether.MainActivity.Companion.KEY_TIPS_SHOWN
import com.phill.sonytether.MainActivity.Companion.MUTED
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Parte da tela do fotógrafo (MainActivity): Modo evento e dicas do primeiro uso.

/** O que o Modo evento liga (fica lembrado para a próxima vez). */
internal fun MainActivity.eventWants(item: String) = prefs().getBoolean("$KEY_EVENT_MODE.$item", item == "select" || item == "gallery")

internal fun MainActivity.updateEventButton() {
    if (!hasEventButton) return
    val on = eventMode
    val parts = buildList {
        if (autoSelect) add("seleção")
        LiveTarget.values().filter { live.getValue(it).auto }.forEach { add(it.title) }
        if (server?.running == true) add("galeria")
    }
    eventButton.text = if (on) tileText("Modo evento ligado", parts.joinToString(", ").ifEmpty { "nada marcado" }) else tileText("Modo evento desligado", "toque para ligar")
    eventButton.setTextColor(if (on) Palette.GOLD else Palette.TEXT)
}

/** Um interruptor para o evento: seleção automática, upload na hora e galeria por QR de uma vez. */
internal fun MainActivity.chooseEventMode() {
    if (!requireLicense()) return
    val items = listOf(
        "select" to "Seleção automática (separa tremidas, olhos fechados e repetidas)",
        "fotop" to "Upload na hora para a Fotop",
        "banlek" to "Upload na hora para a Banlek",
        "gallery" to "Galeria do cliente no ar (QR Code e slideshow)",
    )
    val checks = items.map { (key, text) ->
        android.widget.CheckBox(this).apply {
            this.text = text
            isChecked = eventWants(key)
            setTextColor(Palette.TEXT)
            setPadding(0, dp(6), 0, dp(6))
        }
    }
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(4))
        addView(label("Liga tudo o que o evento precisa de uma vez. As regras de cada plataforma (quais fotos) ficam em Entregar › Upload em tempo real.", 13f, MUTED).apply {
            setPadding(0, 0, 0, dp(10))
        })
        checks.forEach { addView(it) }
    }
    val builder = AlertDialog.Builder(this)
        .setTitle("Modo evento")
        .setView(ScrollView(this).apply { addView(column) })
        .setPositiveButton(if (eventMode) "Aplicar" else "Ligar modo evento") { _, _ ->
            val edit = prefs().edit()
            items.forEachIndexed { i, (key, _) -> edit.putBoolean("$KEY_EVENT_MODE.$key", checks[i].isChecked) }
            edit.apply()
            switchEventMode(true)
        }
        .setNegativeButton("Cancelar", null)
    if (eventMode) builder.setNeutralButton("Desligar") { _, _ -> switchEventMode(false) }
    builder.show()
}

internal fun MainActivity.switchEventMode(on: Boolean) {
    eventMode = on
    if (on) {
        if (eventWants("select")) autoSelect = true
        // O Drive fica de fora: é a cópia de segurança, ligada ou não pelos ajustes dele, com ou sem evento.
        for (target in LiveTarget.values().filter { it != LiveTarget.DRIVE }) {
            val settings = live.getValue(target)
            settings.auto = eventWants(target.id)
            if (settings.auto) shoot.photos.filter { settings.wants(it) }.takeIf { it.isNotEmpty() }?.let { exportLive(target, it, announce = false) }
        }
        if (eventWants("gallery")) startServer()
        setStatus("Modo evento ligado.")
    } else {
        LiveTarget.values().filter { it != LiveTarget.DRIVE }.forEach { live.getValue(it).auto = false }
        server?.stop()
        server = null
        updateQrButton()
        setStatus("Modo evento desligado. A seleção automática continua como estava.")
    }
    updatePrintButtons()
    updateEventButton()
}

/** Dicas de gestos: uma vez só, no primeiro uso. */
internal fun MainActivity.showTipsOnce() {
    if (prefs().getBoolean(KEY_TIPS_SHOWN, false)) return
    prefs().edit().putBoolean(KEY_TIPS_SHOWN, true).apply()
    AlertDialog.Builder(this)
        .setTitle("Dicas rápidas")
        .setMessage(
            listOf(
                "Dois toques na foto: zoom 100% para conferir o foco",
                "Pinça: amplia · deslizar: troca de foto",
                "Segurar a foto: vê sem o preset",
                "Segurar uma miniatura: esconder, apagar ou marcar como boa",
            ).joinToString("\n\n") { "•  $it" },
        )
        .setPositiveButton("Entendi", null)
        .show()
}

/** Ligar o envio na hora para uma plataforma, quais fotos, e mandar as que já estão na sessão. */
internal fun MainActivity.editLive(target: LiveTarget) {
    if (!requireLicense()) return
    val settings = live.getValue(target)
    val group = android.widget.RadioGroup(this)
    LiveSettings.MODES.forEachIndexed { i, text ->
        group.addView(android.widget.RadioButton(this).apply {
            id = i + 1
            this.text = text
            setTextColor(Palette.TEXT)
            isChecked = settings.mode == i
        })
    }
    val auto = Switch(this).apply {
        text = "Enviar na hora: cada foto nova (ou marcada) entra na pasta assim que chega da câmera"
        isChecked = settings.auto
        setTextColor(Palette.TEXT)
        setPadding(0, dp(4), 0, dp(10))
    }
    val large = Switch(this).apply {
        text = "Alta resolução (até 4096 px) em vez de 3000 px"
        isChecked = settings.large
        setTextColor(Palette.TEXT)
        setPadding(0, dp(4), 0, dp(4))
    }
    if (target == LiveTarget.DRIVE) PhotoStore.makeFolder(target.folder)
    // O nome do evento é o mesmo da moldura/impressão e vira o nome da pasta no Drive.
    val event = android.widget.EditText(this).apply {
        hint = "Nome do evento (ex.: Benza no P10)"
        setText(printFrame.title)
        setSingleLine()
        setTextColor(Palette.TEXT)
        setHintTextColor(Palette.TEXT3)
    }
    val skip = Switch(this).apply {
        text = "Pular as separadas pela seleção automática (tremidas, olhos fechados, repetidas)"
        isChecked = settings.skipRejected
        setTextColor(Palette.TEXT)
        setPadding(0, dp(10), 0, dp(4))
    }
    lateinit var dialog: AlertDialog
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(4))
        addView(auto)
        if (target == LiveTarget.DRIVE) {
            addView(ui.text("Evento (pasta no Drive)", 13f, Palette.TEXT, bold = true))
            addView(event)
            addView(label("Todas as fotos do evento ficam numa pasta só: /revela/<nome do evento>. Trocou o nome, as próximas vão para a pasta nova. Sem nome, a pasta é a data do dia.", 12f, MUTED).apply { setPadding(0, 0, 0, dp(10)) })
        }
        addView(ui.text("Quais fotos", 13f, Palette.TEXT, bold = true))
        addView(group)
        addView(skip)
        if (target.canSendLarge) addView(large)
        addView(ui.text("Como funciona", 13f, Palette.TEXT, bold = true), ui.wrap(14))
        liveSteps(target).forEachIndexed { i, step -> addView(ui.text("${i + 1}.  $step", 13f, Palette.TEXT2), ui.wrap(6)) }
        addView(label(
            "As fotos vão em JPEG de ${if (target.canSendLarge && settings.large) "até 4096" else "3000"} px no lado maior, com o seu preset, edições e recorte, sem a sua marca d'água, e com nomes únicos " +
                "(sessão, data e número). Esconder uma foto tira ela da pasta; mudar o preset refaz a cópia com o mesmo nome.",
            12f, MUTED,
        ).apply { setPadding(0, dp(12), 0, 0) })
        addView(ui.row(R.drawable.ic_delete_outline, "Esvaziar a pasta para o próximo evento", chevron = false) {
            dialog.dismiss()
            confirmEmptyLive(target)
        }, ui.matchWidth(48, 12))
    }
    dialog = AlertDialog.Builder(this)
        .setTitle("Upload em tempo real: ${target.title}")
        .setView(ScrollView(this).apply { addView(column) })
        .setPositiveButton("Salvar e mandar as da sessão") { _, _ ->
            settings.mode = (group.checkedRadioButtonId - 1).coerceIn(0, 2)
            settings.auto = auto.isChecked
            settings.skipRejected = skip.isChecked
            settings.large = large.isChecked
            if (target == LiveTarget.DRIVE) printFrame.title = event.text.toString()
            val wanted = shoot.photos.filter { settings.wants(it) }
            // Fotos que saíram da seleção (escondidas, sem ♥…) saem da pasta.
            shoot.photos.filter { settings.copy(it) != null && !settings.wants(it) }.forEach { removeLive(target, it) }
            if (wanted.isEmpty()) {
                Toast.makeText(this, "Nenhuma foto nessa seleção ainda. As próximas entram ${if (settings.auto) "sozinhas" else "quando você mandar"}.", Toast.LENGTH_LONG).show()
                updatePrintButtons()
            } else {
                exportLive(target, wanted, announce = true)
            }
        }
        .setNeutralButton("Abrir o ${target.appName}") { _, _ -> openLiveApp(target) }
        .setNegativeButton("Cancelar", null)
        .show()
}

internal fun MainActivity.liveSteps(target: LiveTarget): List<String> = when (target) {
    LiveTarget.FOTOP -> listOf(
        "Instale no tablet o app da Fotop para fotógrafos (Play Store) e entre com a sua conta.",
        "No app, abra o evento e ligue o envio por pasta monitorada, escolhendo ${target.path}.",
        "Ligue \"Enviar na hora\" aqui. Cada foto que chega da câmera vai para a pasta e a Fotop coloca na fila de envio.",
        "Deixe o tablet com internet (Wi-Fi do local ou 4G). Sem o app, dá para subir a pasta pelo site, no Chrome.",
    )
    LiveTarget.BANLEK -> listOf(
        "Instale o Banlek Uploader e entre com a sua conta. Escolha o álbum do evento.",
        "No Uploader, adicione a pasta ${target.path} como pasta sincronizada.",
        "Ligue \"Enviar na hora\" aqui. Cada foto que chega da câmera vai para a pasta e o Uploader sobe sozinho.",
        "Se o Uploader não estiver disponível para Android, suba a pasta pelo site da Banlek no Chrome (Álbuns › enviar fotos).",
    )
    LiveTarget.DRIVE -> listOf(
        "Já configurado para o seu DriveSync: as fotos vão para ${target.path} (memória interna), a pasta ligada a /revela no Drive, numa pasta só por evento, com o nome do evento.",
        "Se for montar em outro tablet: no DriveSync, Synced folders › par de pastas com [Internal storage]/DCIM/revela/drive e /revela no Drive.",
        "Recomendado: método Upload only (só enviar). Em Two-way, apagar uma foto no tablet (ou esvaziar a pasta) também apaga no Drive.",
        "Nos ajustes do DriveSync, ligue o envio instantâneo (instant upload). Se for usar 4G no evento, permita sincronizar pelos dados móveis.",
        "Ligue \"Enviar na hora\" aqui. Cada foto que chega da câmera vai para a pasta e o DriveSync sobe sozinho.",
        "A versão grátis do DriveSync aceita um par de pastas e arquivos de até 10 MB: as fotos de 3000 px ficam bem abaixo disso. Em alta resolução, confira o tamanho ou use a versão paga.",
    )
}

internal fun MainActivity.openLiveApp(target: LiveTarget) {
    val intent = target.launchIntent(this)
    if (intent != null) {
        runCatching { startActivity(intent) }
        return
    }
    Toast.makeText(this, "${target.appName.replaceFirstChar { it.uppercase() }} não encontrado no tablet. Abrindo a loja.", Toast.LENGTH_LONG).show()
    runCatching { startActivity(target.storeIntent()) }.onFailure { runCatching { startActivity(target.siteIntent()) } }
}

/** Depois que a plataforma terminou de subir o evento: a pasta fica limpa para o próximo. */
internal fun MainActivity.confirmEmptyLive(target: LiveTarget) {
    AlertDialog.Builder(this)
        .setTitle("Esvaziar a pasta ${target.path}?")
        .setMessage(
            "Faça isso só depois que o ${target.appName} terminar de subir as fotos deste evento. " +
                "Saem só as cópias da pasta ${target.path}; as fotos da sessão ficam." +
                (if (target == LiveTarget.DRIVE) " Atenção: com o DriveSync em Two-way, elas também somem do Drive. Use Upload only para manter no Drive." else " O que já está na ${target.title} fica."),
        )
        .setPositiveButton("Esvaziar") { _, _ ->
            val settings = live.getValue(target)
            settings.round = settings.round + 1
            processor.execute {
                val gone = PhotoStore.emptyFolder(this, target.folder, subfolders = target == LiveTarget.DRIVE)
                main.post {
                    shoot.photos.forEach { p -> p.uploads[target.id]?.takeIf { it.round >= 0 }?.let { p.uploads.remove(target.id) } }
                    sessions.save(shoot)
                    updatePrintButtons()
                    setStatus("${target.title}: pasta esvaziada ($gone foto(s)). As próximas fotos entram na pasta limpa.")
                }
            }
        }
        .setNegativeButton("Cancelar", null)
        .show()
}
