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
import com.phill.sonytether.MainActivity.Companion.MUTED
import com.phill.sonytether.MainActivity.Companion.PREVIEW_TOKEN
import com.phill.sonytether.MainActivity.Companion.REQUEST_PRINT_ART
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Parte da tela do fotógrafo (MainActivity): Vendas: Pix, preços e selo nas fotos vendidas.

internal fun MainActivity.salesSummary(): String {
    val count = sales.soldCount(shoot.id)
    val auto = if (sales.autoPrint) " · ♥ imprime sozinho" else ""
    return (if (count == 0) "Nenhuma venda nesta sessão" else "Vendido nesta sessão: ${SalesSettings.money(sales.soldCents(shoot.id))} ($count)") + auto
}

/** Escolher o que cobrar: os preços dos ajustes ou outro valor. */
internal fun MainActivity.showCharge() {
    if (!sales.hasPix) {
        Toast.makeText(this, "Coloque a sua chave Pix e o seu nome em Vendas primeiro.", Toast.LENGTH_LONG).show()
        editSales()
        return
    }
    val prices = sales.priceList()
    val labels = (prices.map { "${it.label}  ·  ${SalesSettings.money(it.cents)}" } + "Outro valor…").toTypedArray()
    AlertDialog.Builder(this)
        .setTitle("Cobrar no Pix")
        .setItems(labels) { _, which ->
            if (which < prices.size) showPix(prices[which].label, prices[which].cents) else askAmount()
        }
        .setNegativeButton("Cancelar", null)
        .show()
}

internal fun MainActivity.askAmount() {
    val field = EditText(this).apply {
        hint = "Valor (ex.: 30 ou 27,50)"
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        setSingleLine()
    }
    AlertDialog.Builder(this)
        .setTitle("Outro valor")
        .setView(LinearLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        })
        .setPositiveButton("Gerar Pix") { _, _ ->
            val cents = SalesSettings.parseMoney(field.text.toString())
            if (cents == null || cents <= 0) Toast.makeText(this, "Valor inválido.", Toast.LENGTH_SHORT).show()
            else showPix("Avulso", cents)
        }
        .setNegativeButton("Cancelar", null)
        .show()
}

/** QR do Pix grande, para o cliente ler no app do banco, e "Recebido" para registrar a venda. */
internal fun MainActivity.showPix(label: String, cents: Long) {
    val payload = Pix.payload(sales.pixKey, sales.pixName, sales.pixCity, cents)
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(20), dp(4), dp(20), dp(8))
        addView(ui.text(SalesSettings.money(cents), 40f, Palette.GOLD, bold = true).apply { gravity = Gravity.CENTER })
        addView(ui.text(label, 15f, Palette.TEXT2).apply { gravity = Gravity.CENTER }, ui.wrap(6))
        addView(ImageView(this@showPix).apply {
            setImageBitmap(QrCode.encode(payload).toBitmap(14))
            setBackgroundColor(Color.WHITE)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(320), dp(320)).apply { topMargin = dp(16) })
        addView(ui.text("Abra o app do banco › Pix › Ler QR code\nPara: ${sales.pixName}", 14f, Palette.TEXT2).apply {
            gravity = Gravity.CENTER
        }, ui.wrap(14))
    }
    AlertDialog.Builder(this)
        .setView(ScrollView(this).apply { addView(column) })
        .setPositiveButton("Recebido ✓") { _, _ ->
            sales.recordSale(shoot.id, cents)
            updatePrintButtons()
            setStatus("Venda registrada: ${SalesSettings.money(cents)} ($label).")
        }
        .setNeutralButton("Copiar código") { _, _ ->
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Pix", payload))
            Toast.makeText(this, "Pix copia e cola copiado.", Toast.LENGTH_SHORT).show()
        }
        .setNegativeButton("Fechar", null)
        .show()
}

/** WhatsApp do QR da foto impressa, chave Pix, preços e as automações do evento. */
internal fun MainActivity.editSales() {
    fun field(hint: String, value: String, type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply {
        this.hint = hint
        setText(value)
        inputType = type
        setSingleLine()
    }
    val whatsapp = field("Seu WhatsApp com DDD (vai no QR da foto)", sales.whatsapp.ifBlank { brandSettings.whatsapp }, InputType.TYPE_CLASS_PHONE)
    val key = field("Chave Pix (CPF, celular, e-mail ou aleatória)", sales.pixKey)
    val name = field("Nome de quem recebe (como no banco)", sales.pixName.ifBlank { brandSettings.studio }, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
    val city = field("Cidade (ex.: Brasília)", sales.pixCity, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
    val prices = EditText(this).apply {
        hint = "Um por linha: nome = valor"
        setText(sales.prices)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        minLines = 3
    }
    fun switch(text: String, on: Boolean) = Switch(this).apply {
        this.text = text
        isChecked = on
        setTextColor(Palette.TEXT)
        setPadding(0, dp(12), 0, dp(4))
    }
    val tag = switch("Imprimir o número da foto e o QR do WhatsApp (\"peça a digital\")", sales.printTag)
    val auto = switch("Marcar ♥ já manda a foto para a impressora", sales.autoPrint)
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(8))
        addView(label("Na foto impressa", 13f, Palette.GOLD))
        addView(whatsapp)
        addView(tag)
        addView(auto)
        addView(label("Pix (a tela de cobrança gera o QR com o valor)", 13f, Palette.GOLD).apply { setPadding(0, dp(18), 0, 0) })
        addView(key)
        addView(name)
        addView(city)
        addView(label("Preços", 13f, Palette.GOLD).apply { setPadding(0, dp(18), 0, 0) })
        addView(prices)
        addView(label("Fica só neste tablet. O Pix é estático: confira no app do banco que o valor caiu antes de tocar em Recebido.", 12f, MUTED).apply {
            setPadding(0, dp(10), 0, 0)
        })
    }
    AlertDialog.Builder(this)
        .setTitle("Vendas")
        .setView(ScrollView(this).apply { addView(column) })
        .setPositiveButton("Salvar") { _, _ ->
            sales.whatsapp = whatsapp.text.toString()
            sales.pixKey = key.text.toString()
            sales.pixName = name.text.toString()
            sales.pixCity = city.text.toString()
            sales.prices = prices.text.toString()
            sales.printTag = tag.isChecked
            sales.autoPrint = auto.isChecked
            updatePrintButtons()
            if (SalesSettings.parsePrices(sales.prices).isEmpty()) Toast.makeText(this, "Nenhum preço válido. Use o formato: nome = valor", Toast.LENGTH_LONG).show()
        }
        .setNegativeButton("Cancelar", null)
        .show()
}

/** Moldura da impressão: textos da moldura padrão, arte própria em PNG e para onde mandar. */
internal fun MainActivity.editPrintFrame() {
    fun field(hint: String, value: String) = EditText(this).apply {
        this.hint = hint
        setText(value)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setSingleLine()
    }
    val title = field("Nome do evento (ex.: Domingo de Pagode)", printFrame.title)
    val subtitle = field("Data ou frase", printFrame.subtitle)
    val handle = field("Seu Instagram (vazio = o da sua marca)", printFrame.handle)
    val viaApp = Switch(this).apply {
        text = "Mandar pelo app SELPHY Photo Layout (em vez da impressão do Android)"
        isChecked = printFrame.viaSelphyApp
        setTextColor(Palette.TEXT)
        setPadding(0, dp(12), 0, dp(4))
    }
    val preview = ImageView(this).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(0xFF101014.toInt())
    }
    val previewSource = currentShown ?: currentOriginal
    val renders = AtomicInteger()
    fun render() {
        val ticket = renders.incrementAndGet()
        val frame = PrintFrame.Snapshot(
            title.text.toString().trim().ifBlank { brandSettings.studio },
            subtitle.text.toString().trim(),
            handle.text.toString().trim().ifBlank { brandSettings.instagram },
            printFrame.snapshot().portraitArt,
            printFrame.snapshot().landscapeArt,
        )
        processor.execute {
            if (ticket != renders.get()) return@execute
            val source = previewSource ?: samplePhoto()
            val tag = if (sales.printTag) PrintLayout.Tag("023", SalesSettings.whatsappLink(sales.whatsapp, 23, frame.title)) else null
            val composed = PrintLayout.compose(PhotoStore.scaled(source, 900), frame, tag)
            val small = PhotoStore.scaled(composed, 720)
            composed.recycle()
            main.post { if (ticket == renders.get()) preview.setImageBitmap(small) }
        }
    }
    val watcher = object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: android.text.Editable?) {
            main.removeCallbacksAndMessages(PREVIEW_TOKEN)
            main.postAtTime({ render() }, PREVIEW_TOKEN, android.os.SystemClock.uptimeMillis() + 300)
        }
    }
    listOf(title, subtitle, handle).forEach { it.addTextChangedListener(watcher) }

    lateinit var dialog: AlertDialog
    fun save() {
        printFrame.title = title.text.toString()
        printFrame.subtitle = subtitle.text.toString()
        printFrame.handle = handle.text.toString()
        printFrame.viaSelphyApp = viaApp.isChecked
        updatePrintButtons()
    }
    val arts = listOfNotNull(if (printFrame.hasPortraitArt) "em pé" else null, if (printFrame.hasLandscapeArt) "deitada" else null)
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(8))
        addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, dp(300)))
        addView(label(
            if (arts.isEmpty()) "Moldura padrão: borda branca com o evento, a data e o seu @. Papel 10×15 da Selphy."
            else "Usando a sua arte (${arts.joinToString(" e ")}). Os textos abaixo valem só para a moldura padrão.",
            13f, MUTED,
        ).apply { setPadding(0, dp(10), 0, dp(6)) })
        addView(title)
        addView(subtitle)
        addView(handle)
        addView(viaApp)
        addView(Button(this@editPrintFrame).apply {
            isAllCaps = false
            text = if (arts.isEmpty()) "Usar a arte do evento (PNG)…" else "Trocar ou somar arte (PNG)…"
            setOnClickListener {
                save()
                dialog.dismiss()
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQUEST_PRINT_ART)
            }
        })
        if (arts.isNotEmpty()) addView(Button(this@editPrintFrame).apply {
            isAllCaps = false
            text = "Voltar para a moldura padrão"
            setOnClickListener {
                printFrame.clearArt()
                save()
                dialog.dismiss()
                editPrintFrame()
            }
        })
        addView(label(
            "Arte própria: PNG de 1200×1800 px (em pé) ou 1800×1200 (deitada), com a área da foto transparente. " +
                "Pode ter uma de cada: cada foto usa a da orientação dela.",
            12f, MUTED,
        ).apply { setPadding(0, dp(6), 0, 0) })
    }
    dialog = AlertDialog.Builder(this)
        .setTitle("Moldura da impressão")
        .setView(ScrollView(this).apply { addView(column) })
        .setPositiveButton("Salvar") { _, _ -> save() }
        .setNegativeButton("Cancelar", null)
        .show()
    render()
}

/** Foto de exemplo para a prévia da moldura quando ainda não há foto na tela. */
internal fun MainActivity.samplePhoto(): Bitmap {
    val b = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(b)
    c.drawPaint(android.graphics.Paint().apply {
        shader = android.graphics.LinearGradient(0f, 0f, 0f, 600f, intArrayOf(0xFF22305A.toInt(), 0xFFE07A4F.toInt(), 0xFFF3C27A.toInt()), null, android.graphics.Shader.TileMode.CLAMP)
    })
    return b
}

internal fun MainActivity.send(uris: List<Uri>, title: String = "Compartilhar") {
    if (uris.isEmpty()) {
        setStatus("Nenhuma foto disponível para compartilhar.")
        Toast.makeText(this, "Nenhuma foto disponível para compartilhar.", Toast.LENGTH_SHORT).show()
        return
    }
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    intent.type = "image/*"
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newUri(contentResolver, "Fotos", uris[0]).apply {
        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    setStatus(if (uris.size == 1) "Escolha onde compartilhar." else "Escolha onde compartilhar as ${uris.size} fotos.")
    try {
        startActivity(Intent.createChooser(intent, title))
    } catch (e: Exception) {
        DiagLog.add("compartilhar: não abriu (${e.javaClass.simpleName}: ${e.message})")
        setStatus("Não deu para abrir o compartilhamento com ${uris.size} fotos. Tente com menos fotos ou pelo QR code.")
    }
}
