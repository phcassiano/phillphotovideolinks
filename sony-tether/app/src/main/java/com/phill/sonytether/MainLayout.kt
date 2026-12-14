package com.phill.sonytether

import com.phill.sonytether.MainActivity.Tile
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
import com.phill.sonytether.MainActivity.Companion.KEY_TAB
import com.phill.sonytether.MainActivity.Companion.LINK_CONNECTING
import com.phill.sonytether.MainActivity.Companion.LINK_ERROR
import com.phill.sonytether.MainActivity.Companion.LINK_ON
import com.phill.sonytether.MainActivity.Companion.TAB_CAPTURE
import com.phill.sonytether.MainActivity.Companion.THUMB_H
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Parte da tela do fotógrafo (MainActivity): Montagem da tela: foto, fileira de miniaturas e painel com as abas.

internal fun MainActivity.prefs() = getSharedPreferences("sony-tether", Context.MODE_PRIVATE)

internal fun MainActivity.setStatus(text: String) {
    status.text = text
    status.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
}

/** Estado da conexão no cartão do topo: bolinha colorida, título e o botão de conectar. */
internal fun MainActivity.setLink(state: Int, model: String? = null) {
    connectButton.visibility = if (state == LINK_ON || state == LINK_CONNECTING) View.GONE else View.VISIBLE
    ui.setDotColor(statusDot, when (state) {
        LINK_ON -> Palette.GREEN
        LINK_CONNECTING -> Palette.GOLD
        LINK_ERROR -> Palette.RED
        else -> if (ftp?.running == true) Palette.GREEN else Palette.TEXT3
    })
    statusTitle.text = when (state) {
        LINK_ON -> model ?: "Câmera conectada"
        LINK_CONNECTING -> "Conectando…"
        LINK_ERROR -> "Conexão interrompida"
        else -> if (ftp?.running == true) "Esperando fotos pelo Wi-Fi" else "Câmera desconectada"
    }
}

internal fun MainActivity.updateCounter() {
    val n = shoot.photos.size
    val shown = visiblePhotos().size
    val hidden = shoot.photos.count { it.hidden }
    val inFilter = if (filter == 0) "" else " · $shown no filtro"
    val hiddenText = if (hidden == 0) "" else " · $hidden ${if (hidden == 1) "escondida" else "escondidas"}"
    counter.text = "$n ${if (n == 1) "foto" else "fotos"}$inFilter$hiddenText\nImagens/${PhotoStore.FOLDER}/${shoot.folder}"
    updatePrintButtons()
    updatePhotoInfo()
}

/** Nome e posição da foto da tela, na faixa de cima. */
internal fun MainActivity.updatePhotoInfo() {
    val photo = current
    topBar.visibility = if (photo == null || clientMode) View.GONE else View.VISIBLE
    if (photo == null) return
    photoTitle.text = photo.name
    val list = visiblePhotos()
    val index = list.indexOf(photo)
    val position = if (index >= 0) "${index + 1} de ${list.size}" else "fora do filtro"
    val mp = photo.width.toLong() * photo.height / 1_000_000
    photoInfo.text = if (mp > 0) "$position  ·  $mp MP  ·  ${photo.width} × ${photo.height}" else position
}

internal fun MainActivity.highlightTiles() {
    for ((p, tile) in tiles) {
        val selected = p === current
        tile.frame.alpha = if (selected) 1f else 0.6f
        tile.frame.foreground = if (selected) ui.rounded(Color.TRANSPARENT, 8, Palette.GOLD, 2) else null
    }
}

internal fun MainActivity.addTile(photo: SessionPhoto, atStart: Boolean) {
    val image = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        setBackgroundColor(Palette.ROW)
    }
    val marks = ui.text("", 10f, Color.WHITE, bold = true).apply {
        background = ui.rounded(0xB3000000.toInt(), 6)
        setPadding(dp(5), dp(2), dp(5), dp(2))
        visibility = View.GONE
    }
    val frame = FrameLayout(this).apply {
        background = ui.rounded(Palette.ROW, 8)
        clipToOutline = true
        addView(image, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(marks, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(4), 0, 0, dp(4))
        })
        layoutParams = LinearLayout.LayoutParams(dp(THUMB_H * 3 / 2), dp(THUMB_H)).apply { marginEnd = dp(8) }
        contentDescription = photo.name
        setOnClickListener { select(photo) }
        setOnLongClickListener {
            photoMenu(photo)
            true
        }
    }
    tiles[photo] = Tile(frame, image, marks)
    if (atStart) thumbs.addView(frame, 0) else thumbs.addView(frame)
    frame.visibility = if (matches(photo)) View.VISIBLE else View.GONE
    updateMarks(photo)
    highlightTiles()
}

internal fun MainActivity.setThumb(photo: SessionPhoto, bitmap: Bitmap) {
    val tile = tiles[photo] ?: return
    tile.image.setImageBitmap(bitmap)
    tile.frame.layoutParams = LinearLayout.LayoutParams(dp(THUMB_H) * bitmap.width / maxOf(1, bitmap.height), dp(THUMB_H)).apply {
        marginEnd = dp(8)
    }
}

/** Botão redondo de ícone, para a barra de cima da foto. */
internal fun MainActivity.iconButton(res: Int, description: String, onClick: () -> Unit) = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(Color.WHITE)
    contentDescription = description
    setPadding(dp(8), dp(8), dp(8), dp(8))
    background = ui.ripple(null, 20)
    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
    setOnClickListener { onClick() }
}

@SuppressLint("ClickableViewAccessibility")
internal fun MainActivity.buildUi() {
    viewer = ZoomImageView(this).apply { listener = this@buildUi }

    // Sem foto: ícone, título e o que fazer.
    hint = ui.text("Conecte a câmera pelo cabo USB ou pelo Wi-Fi", 20f, Palette.TEXT, bold = true).apply { gravity = Gravity.CENTER }
    emptyState = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(32), 0, dp(32), dp(40))
        addView(FrameLayout(this@buildUi).apply {
            background = ui.rounded(Palette.CARD, 48, Palette.STROKE)
            addView(ui.icon(R.drawable.ic_camera, Palette.GOLD, 44), FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(96), dp(96)))
        addView(hint, ui.wrap(24))
        addView(ui.text(
            "Sony, Canon ou Nikon pelo cabo USB, ou qualquer câmera com FTP pelo Wi-Fi.\nCada foto aparece aqui assim que você dispara.",
            14f, Palette.TEXT2,
        ).apply { gravity = Gravity.CENTER }, ui.wrap(10))
        addView(LinearLayout(this@buildUi).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(ui.primary(R.drawable.ic_usb, "Conectar pelo cabo") {
                askedPermissionFor = null
                connect()
            }.apply { setPadding(dp(20), 0, dp(24), 0) }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)))
            addView(ui.row(R.drawable.ic_wifi, "Wi-Fi (FTP)", chevron = false) { ftpDialog() }.apply {
                setPadding(dp(18), 0, dp(22), 0)
            }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { marginStart = dp(10) })
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(28) })
    }

    badge = ui.pill("ORIGINAL", 0xFF1A1307.toInt(), Palette.GOLD).apply { visibility = View.GONE }

    heart = iconButton(R.drawable.ic_favorite_border, "Favorita") { toggleFavorite() }
    stars = (1..5).map { n -> iconButton(R.drawable.ic_star_border, "$n estrelas") { rate(n) }.apply { setPadding(dp(9), dp(9), dp(9), dp(9)) } }
    val edit = iconButton(R.drawable.ic_tune, "Editar foto") { toggleEditor() }
    moreButton = iconButton(R.drawable.ic_more_vert, "Mais opções") {}
    moreButton.setOnClickListener { photoMore(it) }
    ratingBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ui.rounded(0xB31B1B21.toInt(), 24, 0x26FFFFFF)
        setPadding(dp(4), dp(2), dp(4), dp(2))
        addView(heart)
        stars.forEach { addView(it) }
        addView(View(this@buildUi).apply { setBackgroundColor(0x33FFFFFF) }, LinearLayout.LayoutParams(dp(1), dp(22)).apply {
            marginStart = dp(6)
            marginEnd = dp(6)
        })
        addView(edit)
        addView(moreButton)
    }
    photoTitle = ui.text("", 16f, Color.WHITE, bold = true).apply { isSingleLine = true }
    photoInfo = ui.text("", 12f, 0xCCFFFFFF.toInt()).apply { isSingleLine = true }
    topBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ui.gradient(GradientDrawable.Orientation.TOP_BOTTOM, 0xB3000000.toInt(), 0x00000000)
        setPadding(dp(20), dp(14), dp(14), dp(32))
        addView(LinearLayout(this@buildUi).apply {
            orientation = LinearLayout.VERTICAL
            addView(photoTitle)
            addView(photoInfo, ui.wrap(4))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(ratingBar)
        visibility = View.GONE
    }

    thumbs = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(16), dp(28), dp(8), dp(14))
    }
    strip = HorizontalScrollView(this).apply {
        background = ui.gradient(GradientDrawable.Orientation.BOTTOM_TOP, 0xE6000000.toInt(), 0x00000000)
        isHorizontalScrollBarEnabled = false
        addView(thumbs)
    }
    lock = ImageView(this).apply {
        setImageResource(R.drawable.ic_lock)
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        contentDescription = "Sair do modo cliente (segure)"
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = ui.rounded(0x80000000.toInt(), 26, 0x33FFFFFF)
        alpha = 0.5f
        visibility = View.GONE
        setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    alpha = 1f
                    main.postDelayed(exitClientMode, 2000)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    alpha = 0.5f
                    if (clientMode) {
                        main.removeCallbacks(exitClientMode)
                        Toast.makeText(this@buildUi, "Segure o cadeado por 2 segundos para sair.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            true
        }
    }

    stage = FrameLayout(this).apply {
        setBackgroundColor(Color.BLACK)
        addView(viewer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(emptyState, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(topBar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
        addView(badge, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(84)
        })
        addView(strip, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        addView(lock, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, dp(20), dp(20))
        })
    }

    // Painel: cabeçalho fixo (marca, câmera, assinatura, abas) e uma aba por vez embaixo.
    statusDot = ui.dot(Palette.TEXT3)
    statusTitle = ui.text("Câmera desconectada", 14f, Palette.TEXT, bold = true).apply {
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    alertBanner = ui.text("", 12f, Palette.RED, bold = true).apply {
        background = ui.ripple(ui.rounded(0x1AFF6B6B, 10, 0x55FF6B6B), 10)
        setPadding(dp(12), dp(9), dp(12), dp(9))
        visibility = View.GONE
        setOnClickListener { showAlerts() }
    }
    licenseBanner = ui.text("", 12f, Palette.GOLD, bold = true).apply {
        background = ui.ripple(ui.rounded(0x14E9B45A, 10, 0x40E9B45A), 10)
        setPadding(dp(12), dp(9), dp(12), dp(9))
        visibility = View.GONE
        setOnClickListener { showSettings() }
    }
    val header = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(18), dp(16), dp(10))
        addView(LinearLayout(this@buildUi).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(FrameLayout(this@buildUi).apply {
                background = ui.gradient(GradientDrawable.Orientation.TL_BR, 0xFF2A2214.toInt(), 0xFF16130D.toInt(), radiusDp = 10)
                addView(ui.icon(R.drawable.ic_camera, Palette.GOLD, 20), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(34), dp(34)))
            addView(ui.text("Revela", 18f, Palette.TEXT, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
            addView(ImageView(this@buildUi).apply {
                setImageResource(R.drawable.ic_settings)
                imageTintList = ColorStateList.valueOf(Palette.TEXT2)
                contentDescription = "Ajustes"
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = ui.ripple(null, 18)
                setOnClickListener { showSettings() }
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
        })
        // Câmera: um selo que diz tudo de relance; tocar leva à aba Captura.
        addView(LinearLayout(this@buildUi).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ui.ripple(ui.rounded(Palette.CARD, 12, Palette.STROKE), 12)
            setPadding(dp(14), 0, dp(10), 0)
            addView(statusDot)
            addView(statusTitle, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
            addView(ui.icon(R.drawable.ic_chevron_right, Palette.TEXT3, 18))
            setOnClickListener { selectTab(TAB_CAPTURE) }
        }, ui.matchWidth(44, 14))
        addView(licenseBanner, ui.wrap(8))
        addView(alertBanner, ui.wrap(8))
        // Abas: o que se faz em cada momento do ensaio.
        addView(LinearLayout(this@buildUi).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ui.rounded(0xFF101014.toInt(), 12, Palette.STROKE)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            for ((i, name) in listOf("Captura", "Visual", "Entregar").withIndex()) {
                val tab = ui.text(name, 13f, Palette.TEXT2, bold = true).apply {
                    gravity = Gravity.CENTER
                    setOnClickListener { selectTab(i) }
                }
                tabs += tab
                addView(tab, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            }
        }, ui.matchWidth(44, 14))
    }

    fun page() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(6), dp(16), dp(24))
    }.also { pages += it }

    // Aba Captura: conexão e sessão.
    status = ui.text("Ligue a câmera pelo cabo USB ou ative o Wi-Fi (FTP).", 13f, Palette.TEXT2)
    ftpButton = ui.row(R.drawable.ic_wifi, "Receber pelo Wi-Fi (FTP)") { ftpDialog() }
    connectButton = ui.primary(R.drawable.ic_usb, "Conectar câmera") {
        askedPermissionFor = null
        connect()
    }
    sessionButton = ui.row(R.drawable.ic_folder, "") { chooseSession() }
    filterButton = ui.row(R.drawable.ic_filter_list, "") { chooseFilter() }
    counter = ui.text("Nenhuma foto ainda", 12f, Palette.TEXT3)
    eventButton = ui.row(R.drawable.ic_auto_awesome, "") { chooseEventMode() }
    eventStatus = ui.text("", 12f, Palette.TEXT3).apply { visibility = View.GONE }
    showCounter = ui.text("", 12f, Palette.TEXT3).apply { visibility = View.GONE }
    page().apply {
        addView(ui.card().apply {
            addView(ui.cardTitle(R.drawable.ic_usb, "Câmera"))
            addView(status)
            addView(connectButton, ui.matchWidth(48, 14))
            addView(ftpButton, ui.matchWidth(48, 8))
        }, ui.wrap())
        addView(ui.card().apply {
            addView(ui.cardTitle(R.drawable.ic_auto_awesome, "Modo evento"))
            addView(eventButton, ui.matchWidth(48))
            addView(eventStatus, ui.wrap(10))
        }, ui.wrap(12))
        addView(ui.card().apply {
            addView(ui.cardTitle(R.drawable.ic_photo_library, "Sessão"))
            addView(sessionButton, ui.matchWidth(48))
            addView(filterButton, ui.matchWidth(48, 8))
            addView(counter, ui.wrap(12))
        }, ui.wrap(12))
    }

    // Aba Visual: preset, ajustes da foto e como ela sai.
    presetStrip = PresetStrip(this, ui, library) { file ->
        library.activeFile = file
        lookChanged()
    }
    presetButton = ui.row(R.drawable.ic_tune, "Presets") { choosePreset() }
    amountLabel = ui.text("", 13f, Palette.GOLD, bold = true)
    amountBar = SeekBar(this).apply {
        max = 100
        progress = library.amount
        ui.styleSlider(this)
        setPadding(dp(11), dp(12), dp(11), dp(12))
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                amountLabel.text = "$value%"
            }

            override fun onStartTrackingTouch(bar: SeekBar) {}

            override fun onStopTrackingTouch(bar: SeekBar) {
                library.amount = bar.progress
                lookChanged()
            }
        })
    }
    presetNote = ui.text("", 12f, Palette.TEXT3)
    editPanelButton = ui.row(R.drawable.ic_tune, "Luz e cor", chevron = false) { toggleEditor() }
    cropPanelButton = ui.row(R.drawable.ic_crop, "Recortar", chevron = false) { openCrop() }
    watermarkButton = ui.row(R.drawable.ic_branding_watermark, "Sua marca") { chooseBrand() }
    frameButton = ui.row(R.drawable.ic_crop, "Guia na tela: Nenhuma") { chooseFrame() }
    page().apply {
        addView(ui.card().apply {
            addView(ui.cardTitle(R.drawable.ic_auto_awesome, "Preset do Lightroom"))
            addView(presetStrip.view, ui.wrap(2))
            addView(LinearLayout(this@buildUi).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(ui.text("Intensidade", 13f, Palette.TEXT2), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(amountLabel)
            }, ui.wrap(14))
            addView(amountBar, ui.wrap(4))
            addView(presetNote, ui.wrap(4))
            addView(LinearLayout(this@buildUi).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(presetButton, LinearLayout.LayoutParams(0, dp(44), 1f))
                addView(ui.row(R.drawable.ic_upload_file, "Importar", chevron = false) { importPreset() },
                    LinearLayout.LayoutParams(WRAP_CONTENT, dp(44)).apply { marginStart = dp(8) })
            }, ui.wrap(10))
        }, ui.wrap())
        addView(ui.card().apply {
            addView(ui.cardTitle(R.drawable.ic_photo_camera, "Esta foto"))
            addView(LinearLayout(this@buildUi).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(editPanelButton, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(cropPanelButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
            })
            addView(frameButton, ui.matchWidth(48, 8))
        }, ui.wrap(12))
        addView(ui.card().apply {
            addView(ui.cardTitle(R.drawable.ic_branding_watermark, "Sua marca"))
            addView(watermarkButton, ui.matchWidth(48))
        }, ui.wrap(12))
    }

    // Aba Entregar
    shareButton = ui.primary(R.drawable.ic_share, "Compartilhar esta foto") { current?.let { share(listOf(it)) } }
    shareButton.isEnabled = false
    qrButton = ui.primary(R.drawable.ic_fullscreen, "Mostrar ao cliente") { chooseShow() }
    printButton = ui.row(R.drawable.ic_print, "Imprimir esta foto", chevron = false) { current?.let { printPhotos(listOf(it)) } }
    printFavoritesButton = ui.row(R.drawable.ic_favorite, "Imprimir favoritas", chevron = false) { printPhotos(favoritesToPrint()) }
    printCounter = ui.text("", 12f, Palette.TEXT3)
    salesCounter = ui.text("", 12f, Palette.TEXT3)
    liveCounter = ui.text("", 12f, Palette.TEXT3)
    page().apply {
        addView(ui.card().apply {
            addView(ui.cardTitle(R.drawable.ic_share, "Enviar"))
            addView(shareButton, ui.matchWidth(50))
        }, ui.wrap())
        addView(ui.card().apply {
            addView(ui.cardTitle(R.drawable.ic_upload_file, "Upload em tempo real"))
            addView(ui.row(R.drawable.ic_upload_file, "Fotop e Banlek") { chooseLive() }, ui.matchWidth(48))
            addView(liveCounter, ui.wrap(10))
        }, ui.wrap(12))
        addView(ui.card().apply {
            addView(ui.cardTitle(R.drawable.ic_qr_code_2, "Vender"))
            addView(ui.primary(R.drawable.ic_qr_code_2, "Cobrar no Pix") { showCharge() }, ui.matchWidth(48))
            addView(ui.row(R.drawable.ic_storefront, "Vendas: Pix e preços") { editSales() }, ui.matchWidth(48, 8))
            addView(salesCounter, ui.wrap(10))
        }, ui.wrap(12))
        addView(ui.card().apply {
            addView(ui.cardTitle(R.drawable.ic_print, "Imprimir (Canon Selphy)"))
            addView(printButton, ui.matchWidth(48))
            addView(printFavoritesButton, ui.matchWidth(48, 8))
            addView(printCounter, ui.wrap(10))
        }, ui.wrap(12))
        addView(ui.card().apply {
            addView(ui.cardTitle(R.drawable.ic_qr_code_2, "Mostrar ao cliente"))
            addView(qrButton, ui.matchWidth(48))
            addView(showCounter, ui.wrap(10))
        }, ui.wrap(12))
    }

    pageScroll = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(FrameLayout(this@buildUi).apply { pages.forEach { addView(it) } })
    }
    panel = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Palette.PANEL)
        addView(header)
        addView(pageScroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    }
    selectTab(prefs().getInt(KEY_TAB, TAB_CAPTURE))
    root = LinearLayout(this).apply {
        setBackgroundColor(Palette.PANEL)
        addView(stage)
        addView(panel)
    }
    setContentView(root)
}

internal fun MainActivity.selectTab(index: Int) {
    val i = index.coerceIn(0, pages.size - 1)
    pages.forEachIndexed { k, page -> page.visibility = if (k == i) View.VISIBLE else View.GONE }
    tabs.forEachIndexed { k, tab ->
        val on = k == i
        tab.setTextColor(if (on) 0xFF1A1307.toInt() else Palette.TEXT2)
        tab.background = if (on) ui.rounded(Palette.GOLD, 9) else ui.ripple(null, 9)
    }
    pageScroll.scrollTo(0, 0)
    prefs().edit().putInt(KEY_TAB, i).apply()
}

internal fun MainActivity.showDiagnostics() {
    val text = DiagLog.text()
    val view = label(text, 11f, Color.WHITE).apply {
        typeface = Typeface.MONOSPACE
        setTextIsSelectable(true)
        setPadding(dp(16), dp(12), dp(16), dp(12))
    }
    AlertDialog.Builder(this)
        .setTitle("Diagnóstico")
        .setView(ScrollView(this).apply { addView(view) })
        .setPositiveButton("Copiar") { _, _ ->
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Revela", text))
            Toast.makeText(this, "Diagnóstico copiado", Toast.LENGTH_SHORT).show()
        }
        .setNeutralButton("Compartilhar") { _, _ ->
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            startActivity(Intent.createChooser(send, "Enviar diagnóstico"))
        }
        .setNegativeButton("Fechar", null)
        .show()
}

internal fun MainActivity.applyOrientation(config: Configuration) {
    if (config.orientation == Configuration.ORIENTATION_PORTRAIT) {
        root.orientation = LinearLayout.VERTICAL
        stage.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1.2f)
        panel.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
    } else {
        root.orientation = LinearLayout.HORIZONTAL
        stage.layoutParams = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f)
        panel.layoutParams = LinearLayout.LayoutParams(dp(360), MATCH_PARENT)
    }
}

internal fun MainActivity.label(text: String, sp: Float, color: Int) = TextView(this).apply {
    this.text = text
    setTextColor(color)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
}

internal fun MainActivity.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

@Suppress("DEPRECATION")
internal fun Intent.usbDevice(): UsbDevice? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
    else getParcelableExtra(UsbManager.EXTRA_DEVICE)
