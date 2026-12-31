package com.phill.sonytether

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import com.phill.sonytether.banlek.BanlekSettings
import com.phill.sonytether.banlek.BanlekState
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
    val ftpSettings = banlek.settings
    val ftp = Switch(this).apply {
        text = "Mandar cada foto pronta direto para o álbum da Banlek (FTP do app da Banlek, neste tablet)"
        isChecked = ftpSettings.enabled
        setTextColor(Palette.TEXT)
        setPadding(0, dp(4), 0, dp(6))
    }
    fun field(hint: String, value: String, number: Boolean = false) = android.widget.EditText(this).apply {
        this.hint = hint
        setText(value)
        setSingleLine()
        if (number) inputType = InputType.TYPE_CLASS_NUMBER
        setTextColor(Palette.TEXT)
        setHintTextColor(Palette.TEXT3)
    }
    val album = field("Nome do álbum na Banlek (ex.: Benza no P10)", ftpSettings.album)
    val host = field("Endereço do FTP", ftpSettings.host)
    val port = field("Porta", ftpSettings.port.toString(), number = true)
    lateinit var dialog: AlertDialog
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(4))
        addView(auto)
        if (target == LiveTarget.BANLEK) {
            addView(ui.text("Direto para o álbum", 13f, Palette.TEXT, bold = true), ui.wrap(6))
            addView(ftp)
            addView(album)
            addView(label("Este nome é só para você ver para onde vão as fotos: o álbum de verdade é o que está em \"Use this destination\" no app da Banlek. Trocou o álbum lá, troque aqui também: as que estavam na fila do outro álbum ficam paradas, sem misturar.", 12f, MUTED).apply { setPadding(0, 0, 0, dp(6)) })
            addView(LinearLayout(this@editLive).apply {
                addView(host, LinearLayout.LayoutParams(0, WRAP_CONTENT, 2f))
                addView(port, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
            })
            addView(ui.row(R.drawable.ic_wifi, "Testar a conexão com o FTP da Banlek", chevron = false) {
                ftpSettings.host = host.text.toString()
                ftpSettings.port = port.text.toString().toIntOrNull() ?: BanlekSettings.DEFAULT_PORT
                Toast.makeText(this@editLive, "Testando ${ftpSettings.host}:${ftpSettings.port}…", Toast.LENGTH_SHORT).show()
                banlek.test { ok, message ->
                    main.post {
                        if (isDestroyed) return@post
                        AlertDialog.Builder(this@editLive)
                            .setTitle(if (ok) "FTP da Banlek respondeu" else "FTP da Banlek não respondeu")
                            .setMessage(if (ok) "$message As fotos vão para o álbum escolhido em \"Use this destination\" no app da Banlek." else "$message\n\nNo app da Banlek: abra o álbum › Camera Connection › By Wi-Fi (FTP) e toque em \"Use this destination\". Deixe o app da Banlek aberto em segundo plano.")
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            }, ui.matchWidth(48, 8))
            addView(ui.row(R.drawable.ic_upload_file, "Ver a fila da Banlek", chevron = true) {
                dialog.dismiss()
                showBanlekQueue()
            }, ui.matchWidth(48, 8))
        }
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
        if (target == LiveTarget.BANLEK) addView(ui.row(R.drawable.ic_share, "Teste: mandar uma foto para o app da Banlek", chevron = false) {
            dialog.dismiss()
            testBanlekShare()
        }, ui.matchWidth(48, 12))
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
            if (target == LiveTarget.BANLEK && !saveBanlekFtp(ftp.isChecked, album.text.toString(), host.text.toString(), port.text.toString())) return@setPositiveButton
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
        "No app da Banlek: abra (ou crie) o álbum › Camera Connection › By Wi-Fi (FTP), escolha a pasta e toque em \"Use this destination\". Deixe o app da Banlek aberto em segundo plano.",
        "Não ligue a câmera no app da Banlek: ela fica no Revela (os dois disputariam o cabo).",
        "Aqui: ligue \"Enviar na hora\" e \"Direto para o álbum\", e escreva o nome do álbum. Toque em Testar a conexão.",
        "Cada foto pronta (preset, edição, sem as rejeitadas) entra na fila e vai pelo FTP para o app da Banlek, que sobe para o álbum. Sem internet, a fila espera e manda depois, sem duplicar.",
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

/**
 * Spike da Banlek: manda a foto aberta (pronta, como ela iria para o álbum) pelo "Compartilhar" do
 * Android direto para o app da Banlek. Serve para ver no tablet se ele aceita, para qual álbum vai
 * e se pede confirmação. O resultado fica no Diagnóstico.
 */
internal fun MainActivity.testBanlekShare() {
    val photo = current ?: shoot.photos.lastOrNull { !it.deleted && !it.hidden }
    val uri = photo?.let { live.getValue(LiveTarget.BANLEK).copy(it)?.uri ?: it.edited ?: it.original }
    if (photo == null || uri == null) {
        Toast.makeText(this, "Abra uma foto da sessão primeiro.", Toast.LENGTH_LONG).show()
        return
    }
    BanlekProbe.report(this).forEach(DiagLog::add)
    val intent = BanlekProbe.share(this, uri)
    if (intent == null) {
        DiagLog.add("Banlek: teste de compartilhar não enviado (app ausente ou não recebe fotos de outros apps)")
        AlertDialog.Builder(this)
            .setTitle("A Banlek não recebe fotos de outros apps")
            .setMessage("O app da Banlek não está instalado ou não aceita fotos pelo Compartilhar. O caminho continua sendo a pasta do upload ao vivo. Detalhes no Diagnóstico.")
            .setPositiveButton("OK", null)
            .show()
        return
    }
    DiagLog.add("Banlek: teste de compartilhar enviado com ${photo.name}")
    runCatching { startActivity(intent) }.onFailure {
        DiagLog.add("Banlek: o app recusou o compartilhar (${it.javaClass.simpleName})")
        Toast.makeText(this, "O app da Banlek recusou a foto. Detalhes no Diagnóstico.", Toast.LENGTH_LONG).show()
    }
}

/** Salva o envio direto pelo FTP da Banlek; false se faltar o nome do álbum (o diálogo não fecha nada). */
internal fun MainActivity.saveBanlekFtp(on: Boolean, album: String, host: String, port: String): Boolean {
    val st = banlek.settings
    if (on && album.isBlank()) {
        Toast.makeText(this, "Escreva o nome do álbum da Banlek para ligar o envio direto.", Toast.LENGTH_LONG).show()
        return false
    }
    val changed = st.album.isNotBlank() && album.trim() != st.album
    st.host = host
    st.port = port.toIntOrNull() ?: BanlekSettings.DEFAULT_PORT
    st.album = album
    st.enabled = on
    if (!on) return true
    val held = banlek.queue.heldForOtherAlbums(st.album)
    if (changed || held > 0) Toast.makeText(
        this,
        "Álbum: ${st.album}. Troque também em \"Use this destination\" no app da Banlek." + if (held > 0) " $held foto(s) de outro álbum ficam paradas na fila." else "",
        Toast.LENGTH_LONG,
    ).show()
    // As cópias que já estão na pasta também entram na fila (o hash evita mandar duas vezes).
    val s = shoot
    live.getValue(LiveTarget.BANLEK).let { settings ->
        s.photos.filter { !it.deleted && settings.wants(it) }.forEach { p ->
            settings.copy(p)?.let { banlek.enqueue("${s.id}/${p.number}", Bibs.fileName(p.bibs, FotopExport.fileName(s.name, s.created, p.number)), it.uri) }
        }
    }
    banlek.kick()
    return true
}

/** A fila da Banlek: o que foi, o que falta, os erros, e as ações. */
internal fun MainActivity.showBanlekQueue() {
    val st = banlek.settings
    val c = banlek.queue.counts()
    val held = if (st.album.isNotBlank()) banlek.queue.heldForOtherAlbums(st.album) else 0
    val text = buildString {
        appendLine(if (st.enabled) "Álbum: ${st.album.ifBlank { "(escolha o álbum)" }}${if (st.paused) " · PAUSADO" else ""}" else "Envio direto desligado")
        appendLine(BanlekState.values().filter { (c[it] ?: 0) > 0 }.joinToString(" · ") { "${it.label}: ${c[it]}" }.ifEmpty { "Fila vazia" })
        if (held > 0) appendLine("$held de outro álbum, paradas até você voltar para ele.")
        appendLine()
        banlek.queue.recent(40).forEach { j ->
            append("${j.name} · ${j.album} · ${j.state.label}")
            if (j.state != BanlekState.SENT && j.lastError != null) append(" (${j.lastError})")
            appendLine()
        }
    }
    AlertDialog.Builder(this)
        .setTitle("Fila da Banlek")
        .setView(ScrollView(this).apply {
            addView(label(text, 12f, Palette.TEXT2).apply { setTextIsSelectable(true); setPadding(dp(20), dp(8), dp(20), dp(8)) })
        })
        .setPositiveButton("Tentar de novo os com erro") { _, _ -> processor.execute { banlek.queue.retryFailed(); banlek.kick() } }
        .setNeutralButton(if (st.paused) "Retomar" else "Pausar") { _, _ ->
            st.paused = !st.paused
            if (!st.paused) banlek.kick()
            updatePrintButtons()
        }
        .setNegativeButton("Limpar as enviadas") { _, _ -> processor.execute { banlek.queue.clearSent(); main.post { updatePrintButtons() } } }
        .show()
}
