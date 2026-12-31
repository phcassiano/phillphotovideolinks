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
import com.phill.sonytether.MainActivity.Companion.FILTERS
import com.phill.sonytether.MainActivity.Companion.KEY_FRAME
import com.phill.sonytether.MainActivity.Companion.KEY_PRES_NUMBERS
import com.phill.sonytether.MainActivity.Companion.KEY_PRES_SECONDS
import com.phill.sonytether.MainActivity.Companion.KEY_SLIDE_MODE
import com.phill.sonytether.MainActivity.Companion.MUTED
import com.phill.sonytether.MainActivity.Companion.REQUEST_BRAND
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Parte da tela do fotógrafo (MainActivity): Mostrar ao cliente: galeria por QR, slideshow, sua marca, guia na tela e exibição em tela cheia.

internal fun MainActivity.refreshGallery() {
    galleryPhotos = shoot.photos.asReversed().filter(::matchesFilter)
    slidePhotos = shoot.photos.filter { !it.hidden && (slideMode == 1 || it.favorite) && !(showOnlyGood && it.rejected) }
}

/** Prepara no [processor] (o mesmo que revela as fotos) e espera; roda numa thread do servidor. */
internal fun MainActivity.sharedPhoto(number: Int) = galleryPhotos.firstOrNull { it.number == number } ?: slidePhotos.firstOrNull { it.number == number }

internal fun MainActivity.preparedUri(number: Int): Uri? {
    val photo = sharedPhoto(number) ?: return null
    val look = look
    val s = shoot
    return runCatching { processor.submit<Uri?> { prepare(photo, look, s) }.get(2, TimeUnit.MINUTES) }.getOrNull()
}

internal fun MainActivity.showQr() {
    if (!requireLicense()) return
    val server = startServer() ?: return
    val local = server.url() ?: return
    val qr = qrImage(local)
    val urlText = label(local, 15f, Color.WHITE).apply {
        gravity = Gravity.CENTER
        setTextIsSelectable(true)
        setPadding(0, dp(12), 0, dp(8))
    }
    val localHelp = "O cliente aponta a câmera do celular para o código. O celular precisa estar no mesmo Wi-Fi do " +
        "tablet (ou no ponto de acesso dele); não precisa de internet. A página mostra as fotos do " +
        "filtro \"${FILTERS[filter]}\" (${galleryPhotos.size}), com preset, marca d'água e a sua marca."
    val help = label(localHelp, 13f, MUTED)
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(12), dp(20), dp(4))
        addView(qr, LinearLayout.LayoutParams(MATCH_PARENT, dp(300)))
        addView(urlText)
        addView(help)
    }
    AlertDialog.Builder(this)
        .setTitle("Galeria para o cliente")
        .setView(ScrollView(this).apply { addView(column) })
        .setPositiveButton("Fechar", null)
        .setNegativeButton("Desligar galeria") { _, _ ->
            server.stop()
            this.server = null
            updateQrButton()
            setStatus("Galeria do cliente e slideshow desligados.")
        }
        .show()
}

internal fun MainActivity.updateQrButton() {
    val on = server?.running == true
    showCounter.text = if (on) "Galeria do cliente e slideshow no ar" else ""
    showCounter.visibility = if (on) View.VISIBLE else View.GONE
    updateEventButton()
}

/** O servidor local, ligado na primeira vez que a galeria ou o slideshow são abertos. */
internal fun MainActivity.startServer(): GalleryServer? {
    val server = server ?: GalleryServer(this).also { server = it }
    try {
        server.start()
    } catch (e: Exception) {
        Toast.makeText(this, "Não foi possível abrir a galeria: ${e.message}", Toast.LENGTH_LONG).show()
        return null
    }
    updateQrButton()
    if (server.url() == null) {
        AlertDialog.Builder(this)
            .setTitle("Sem rede Wi-Fi")
            .setMessage("Ligue o Wi-Fi do tablet (na mesma rede do celular ou da TV) ou o ponto de acesso do tablet e tente de novo. Não precisa de internet.")
            .setPositiveButton("OK", null)
            .show()
        return null
    }
    return server
}

internal fun MainActivity.qrImage(text: String) = ImageView(this).apply {
    setImageBitmap(QrCode.encode(text).toBitmap(12))
    scaleType = ImageView.ScaleType.FIT_CENTER
}

/** Gira para a foto da tela no modo cliente; fora dos modos de mostrar, a tela volta a ser livre. */
internal fun MainActivity.followCurrentPhoto() {
    val shown = currentShown
    if ((clientMode || presentation != null) && autoRotate && shown != null) PhotoOrientation.follow(this, shown.width, shown.height)
    else if (!clientMode && presentation == null) PhotoOrientation.release(this)
}

/** O que exibir (favoritas ou todas), por quanto tempo cada foto e se mostra o número. */
internal fun MainActivity.choosePresentation() {
    if (!requireLicense()) return
    val modes = arrayOf("Só as favoritas ♥ (você escolhe o que entra)", "Todas as fotos (menos as escondidas)")
    val group = android.widget.RadioGroup(this)
    modes.forEachIndexed { i, text ->
        group.addView(android.widget.RadioButton(this).apply {
            id = i + 1
            this.text = text
            setTextColor(Palette.TEXT)
            isChecked = slideMode == i
        })
    }
    val seconds = intArrayOf(4, 6, 10, 15)
    val saved = prefs().getInt(KEY_PRES_SECONDS, 6)
    val timeGroup = android.widget.RadioGroup(this).apply { orientation = android.widget.RadioGroup.HORIZONTAL }
    seconds.forEach { sec ->
        timeGroup.addView(android.widget.RadioButton(this).apply {
            id = 100 + sec
            text = "$sec s"
            setTextColor(Palette.TEXT)
            isChecked = sec == saved
        })
    }
    val rotate = Switch(this).apply {
        text = "Girar a tela conforme a foto (vertical em pé, horizontal deitada)"
        isChecked = autoRotate
        setTextColor(Palette.TEXT)
        setPadding(0, dp(10), 0, dp(4))
    }
    val onlyGood = Switch(this).apply {
        text = "Pular as separadas pela seleção (tremidas, olhos fechados, repetidas)"
        isChecked = showOnlyGood
        setTextColor(Palette.TEXT)
        setPadding(0, dp(10), 0, dp(4))
    }
    val numbers = Switch(this).apply {
        text = "Mostrar o número da foto no canto"
        isChecked = prefs().getBoolean(KEY_PRES_NUMBERS, false)
        setTextColor(Palette.TEXT)
        setPadding(0, dp(14), 0, dp(4))
    }
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(4))
        addView(label("O tablet vira o telão: as fotos se revezam em tela cheia, com o seu preset e a marca d'água, e cada foto nova entra na hora.", 13f, MUTED).apply {
            setPadding(0, 0, 0, dp(12))
        })
        addView(ui.text("O que aparece", 13f, Palette.TEXT, bold = true))
        addView(group)
        addView(ui.text("Tempo de cada foto", 13f, Palette.TEXT, bold = true).apply { setPadding(0, dp(14), 0, 0) })
        addView(timeGroup)
        addView(numbers)
        addView(onlyGood)
        addView(rotate)
        addView(label("Para sair: toque na tela e segure \"Sair\".", 12f, MUTED).apply { setPadding(0, dp(10), 0, 0) })
    }
    AlertDialog.Builder(this)
        .setTitle("Exibir no tablet")
        .setView(ScrollView(this).apply { addView(column) })
        .setPositiveButton("Começar") { _, _ ->
            slideMode = (group.checkedRadioButtonId - 1).coerceIn(0, 1)
            val sec = (timeGroup.checkedRadioButtonId - 100).takeIf { it in seconds } ?: 6
            prefs().edit().putInt(KEY_SLIDE_MODE, slideMode).putInt(KEY_PRES_SECONDS, sec).putBoolean(KEY_PRES_NUMBERS, numbers.isChecked).apply()
            autoRotate = rotate.isChecked
            showOnlyGood = onlyGood.isChecked
            refreshGallery()
            startPresentation(sec * 1000L, numbers.isChecked)
        }
        .setNegativeButton("Cancelar", null)
        .show()
}

internal fun MainActivity.startPresentation(intervalMs: Long, showNumbers: Boolean) {
    closeEditor()
    closeCrop()
    exitPresentation()
    val view = PresentationView(this, ui, this).apply {
        this.intervalMs = intervalMs
        this.showNumbers = showNumbers
    }
    addContentView(view, android.view.ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    presentation = view
    setFullScreen(true)
    view.start()
    if (presentationPhotos().isEmpty() && slideMode == 0) {
        Toast.makeText(this, "Ainda não há favoritas: marque ♥ nas fotos (no painel) para elas entrarem na exibição.", Toast.LENGTH_LONG).show()
    }
}

internal fun MainActivity.showSlideshow() {
    if (!requireLicense()) return
    val server = startServer() ?: return
    val url = server.slideshowUrl() ?: return
    val modes = arrayOf("Só as favoritas ♥ (você aprova cada foto com o coração)", "Todas as fotos (menos as escondidas)")
    val group = android.widget.RadioGroup(this)
    modes.forEachIndexed { i, text ->
        group.addView(android.widget.RadioButton(this).apply {
            id = i + 1
            this.text = text
            setTextColor(Palette.TEXT)
            isChecked = slideMode == i
        })
    }
    group.setOnCheckedChangeListener { _, id ->
        slideMode = id - 1
        prefs().edit().putInt(KEY_SLIDE_MODE, slideMode).apply()
        refreshGallery()
    }
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(4))
        addView(label("No navegador da TV ou do notebook, digite:", 13f, MUTED))
        addView(ui.text(url, 20f, Palette.GOLD, bold = true).apply {
            setTextIsSelectable(true)
            setPadding(0, dp(8), 0, dp(12))
        })
        addView(qrImage(url), LinearLayout.LayoutParams(MATCH_PARENT, dp(220)))
        addView(label("Ou aponte a câmera de um celular ou tablet para o código. A TV precisa estar no mesmo Wi-Fi do tablet.", 13f, MUTED).apply {
            setPadding(0, dp(10), 0, dp(14))
        })
        addView(ui.text("O que aparece no telão", 13f, Palette.TEXT, bold = true))
        addView(group)
        addView(label("As fotos novas entram na hora; as outras se revezam a cada 7 segundos. Clique na tela da TV para tela cheia.", 12f, MUTED).apply {
            setPadding(0, dp(8), 0, 0)
        })
    }
    AlertDialog.Builder(this)
        .setTitle("Slideshow para TV")
        .setView(ScrollView(this).apply { addView(column) })
        .setPositiveButton("Fechar", null)
        .show()
}

internal fun MainActivity.editBrand() {
    fun field(hint: String, value: String, type: Int) = EditText(this).apply {
        this.hint = hint
        setText(value)
        inputType = type
        setSingleLine()
    }
    val studio = field("Nome do estúdio ou fotógrafo", brandSettings.studio, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
    val instagram = field("Instagram (ex.: @seuestudio)", brandSettings.instagram, InputType.TYPE_CLASS_TEXT)
    val whatsapp = field("WhatsApp com DDD (ex.: 11 98765-4321)", brandSettings.whatsapp, InputType.TYPE_CLASS_PHONE)
    val useLogo = Switch(this).apply {
        text = if (watermark.hasLogo) "Mostrar meu logo" else "Mostrar meu logo (escolha um abaixo)"
        isChecked = brandSettings.useLogo
        setTextColor(Palette.TEXT)
        setPadding(0, dp(12), 0, dp(4))
    }
    lateinit var dialog: AlertDialog
    fun save() {
        brandSettings.studio = studio.text.toString()
        brandSettings.instagram = instagram.text.toString()
        brandSettings.whatsapp = whatsapp.text.toString()
        brandSettings.useLogo = useLogo.isChecked
        logoCache = null
        }
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(8))
        addView(label("Aparece no topo da galeria do cliente (QR code), com botões de WhatsApp e Instagram, e no canto do slideshow.", 13f, MUTED).apply {
            setPadding(0, 0, 0, dp(8))
        })
        addView(studio)
        addView(instagram)
        addView(whatsapp)
        addView(useLogo)
        addView(Button(this@editBrand).apply {
            isAllCaps = false
            text = if (watermark.hasLogo) "Trocar logo…" else "Escolher logo (PNG)…"
            setOnClickListener {
                save()
                dialog.dismiss()
                logoFor = REQUEST_BRAND
                chooseLogo()
            }
        })
        addView(label("O logo é o mesmo da marca d'água.", 12f, MUTED))
    }
    dialog = AlertDialog.Builder(this)
        .setTitle("Sua marca")
        .setView(ScrollView(this).apply { addView(column) })
        .setPositiveButton("Salvar") { _, _ -> save() }
        .setNegativeButton("Cancelar", null)
        .show()
}

internal fun MainActivity.chooseFrame() {
    AlertDialog.Builder(this)
        .setTitle("Guia de recorte na tela")
        .setSingleChoiceItems(Frames.NAMES, frameIndex) { d, which ->
            frameIndex = which
            prefs().edit().putInt(KEY_FRAME, which).apply()
            viewer.frame = if (clientMode) 0 else which
            updateFrameButton()
            d.dismiss()
        }
        .show()
}

internal fun MainActivity.updateFrameButton() {
    frameButton.text = tileText("Guia na tela", Frames.ALL[frameIndex].name)
}

/** Links por foto já publicados nesta sessão do app (um arquivo → um código). */
private val photoLinks = HashMap<Uri, String>()

/**
 * Esta foto em tela cheia com o QR Code para a pessoa baixar no celular, com o nome do evento e
 * a sua marca (como as telas das plataformas de venda de foto).
 */
internal fun MainActivity.showPhotoWithQr() {
    if (!requireLicense()) return
    val photo = current ?: run {
        Toast.makeText(this, "Abra uma foto primeiro.", Toast.LENGTH_SHORT).show()
        return
    }
    val shown = currentShown ?: return
    val server = startServer() ?: return
    val look = look
    val s = shoot
    setStatus("Preparando a foto para baixar…")
    processor.execute {
        val uri = prepare(photo, look, s)
        main.post {
            setStatus("")
            if (uri == null) {
                Toast.makeText(this, "Não consegui preparar ${photo.name}.", Toast.LENGTH_LONG).show()
                return@post
            }
            val id = photoLinks.getOrPut(uri) { server.publish(photo.name.substringBeforeLast('.') + ".jpg") { PhotoStore.readBytes(this, uri) } }
            val url = server.linkUrl(id) ?: return@post
            val logo = if (brandSettings.useLogo) watermark.logoPng()?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } else null
            val content = PhotoQrScreen.Content(
                photo = shown,
                url = url,
                event = printFrame.title.ifBlank { s.name },
                byline = brandSettings.studio.ifBlank { brandSettings.instagram.takeIf { it.isNotBlank() }?.let { "@" + it.removePrefix("@") } ?: "" },
                logo = logo,
            )
            val dialog = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            dialog.setContentView(PhotoQrScreen.build(this, content) { dialog.dismiss() })
            dialog.show()
            DiagLog.add("foto com QR: ${photo.name} em $url")
        }
    }
}
