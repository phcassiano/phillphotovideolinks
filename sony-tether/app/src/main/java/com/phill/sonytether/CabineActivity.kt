package com.phill.sonytether

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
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
import android.text.InputType
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Eventos Pro (antiga Revela Cabine): a foto aparece grande assim que é tirada e o convidado escolhe o filtro na
 * hora, tocando nas miniaturas. Quando chega a foto seguinte, a anterior é salva sozinha com o
 * filtro escolhido; Salvar, Compartilhar e Imprimir ficam à mão.
 */
class CabineActivity : Activity(), CameraSession.Listener {

    /** A foto da tela: o original, a prévia, as miniaturas de cada filtro e o que já foi salvo. */
    private class Shot(val number: Int, val name: String, val original: Uri?, data: ByteArray) {
        /** Os bytes da câmera; ao passar para outra foto saem da memória (relidos do original salvo). */
        @Volatile var data: ByteArray? = data
        @Volatile var preview: Bitmap? = null
        val thumbs = ConcurrentHashMap<String, Bitmap>()
        val rendered = ConcurrentHashMap<String, Bitmap>()

        /** A foto já dentro da moldura, por filtro e moldura (só com "foto na moldura" ligado). */
        val framed = ConcurrentHashMap<String, Bitmap>()
        var filter: CabineFilters.Filter = CabineFilters.ALL[0]

        /** Arquivo salvo com o filtro (e qual filtro era), para não salvar duas vezes igual. */
        var saved: Uri? = null
        var savedFilter: String? = null

        /** Modo "todos os filtros": a versão salva de cada filtro. */
        val allSaved = HashMap<String, Uri>()

        /** A cópia na pasta do Google Drive (uma por foto: trocar o filtro troca o arquivo) e de qual versão. */
        var drive: Uri? = null
        var driveKey: String? = null

        /** Já entrou na fila da Banlek (vai uma vez, com o filtro que o convidado deixou). */
        var banlekQueued = false

        /** Outros arquivos desta foto: o RAW (no RAW+JPEG) e a página montada para imprimir. */
        val extras = ArrayList<Uri>()

        /** Apagada: o que ainda estiver sendo salvo dela é apagado assim que termina. */
        @Volatile var deleted = false
    }

    private lateinit var usb: UsbManager
    private lateinit var license: LicenseManager
    private lateinit var printFrame: PrintFrame
    private val ui by lazy { Ui(this) }
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    /** Prévia e filtros da foto da tela: fila separada, para passar as fotos sem esperar o que está salvando. */
    private val viewer = Executors.newSingleThreadExecutor()

    /** Salvar nos 5 filtros roda numa fila própria, para não atrasar o que o convidado vê. */
    private val exporter = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("cabine", Context.MODE_PRIVATE) }

    /** Cada foto que chega é salva sozinha em todos os filtros (além do original). */
    private var allFilters: Boolean
        get() = prefs.getBoolean("allFilters", false)
        set(value) = prefs.edit().putBoolean("allFilters", value).apply()
    private var exporting = 0

    /** A tela gira conforme a foto; desligado, fica sempre deitada (tablet num suporte). */
    private var autoRotate: Boolean
        get() = prefs.getBoolean("autoRotate", true)
        set(value) {
            prefs.edit().putBoolean("autoRotate", value).apply()
            applyRotation()
        }

    private fun applyRotation() {
        // Gira pela imagem da tela: com a moldura, é a página montada (que pode ter outra orientação).
        val shown = photo.drawable?.takeIf { it.intrinsicWidth > 0 && current != null }
        if (!autoRotate) PhotoOrientation.release(this, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        else if (shown != null) PhotoOrientation.follow(this, shown.intrinsicWidth, shown.intrinsicHeight)
    }

    /**
     * Foto na moldura: o convidado já vê a foto dentro da arte do evento, e é assim que ela vai
     * para o celular (QR), para o envio e para a impressão.
     */
    private var framedMode: Boolean
        get() = prefs.getBoolean("framedOnScreen", false)
        set(value) {
            prefs.edit().putBoolean("framedOnScreen", value).apply()
            current?.let { display(it, flash = false) }
        }

    /**
     * Cópia no Google Drive: cada foto salva (com o filtro escolhido, e na moldura se ligado) também
     * vai para DCIM/revela/drive/<sessão>, a pasta que o DriveSync sobe para o Drive.
     */
    private var driveCopy: Boolean
        get() = prefs.getBoolean("driveCopy", driveSyncInstalled)
        set(value) {
            prefs.edit().putBoolean("driveCopy", value).apply()
            if (value) {
                PhotoStore.makeFolder(LiveTarget.DRIVE.folder)
                // Ligou no meio do evento: as que já foram salvas também vão.
                history.filter { !it.deleted }.forEach { shot -> shot.saved?.let { uri -> toDrive(shot, shot.savedFilter ?: "") { PhotoStore.readBytes(this, uri) } } }
            }
        }

    /** Com o DriveSync no tablet, a cópia no Drive já começa ligada. */
    /** Envio direto para o álbum da Banlek (o mesmo do modo fotógrafo: um álbum por evento). */
    private val banlek by lazy { com.phill.sonytether.banlek.BanlekUploader.get(this) }

    private val driveSyncInstalled by lazy { LiveTarget.DRIVE.packageName?.let { packageManager.getLaunchIntentForPackage(it) } != null }

    /** Chave do arquivo salvo: o filtro e, com a moldura, o "+moldura" (são arquivos diferentes). */
    private fun saveKey(filter: CabineFilters.Filter, framed: Boolean) = if (framed) "${filter.id}+moldura" else filter.id

    /** A foto filtrada dentro da moldura, para a tela (fora da thread da tela). */
    private fun framedPreview(shot: Shot, filter: CabineFilters.Filter, filtered: Bitmap, frame: PrintFrame.Snapshot): Bitmap {
        val key = "${filter.id}|${frame.signature}"
        shot.framed[key]?.let { return it }
        val page = PrintLayout.compose(filtered, frame)
        val small = PhotoStore.scaled(page, PREVIEW_PX)
        if (small !== page) page.recycle()
        shot.framed[key] = small
        return small
    }
    private val renders = AtomicInteger()

    private lateinit var session: ShootSession
    private var camera: CameraSession? = null
    private var askedPermissionFor: String? = null
    @Volatile private var current: Shot? = null

    /** Todas as fotos desta sessão da cabine, da primeira à última, para passar entre elas. */
    private val history = ArrayList<Shot>()
    private lateinit var prevArrow: ImageView
    private lateinit var qrOverlay: FrameLayout

    /** Links do QR: o tablet serve cada foto na rede local, com um código por foto. */
    private val links by lazy { GalleryServer(GalleryServer.linksOnly { printFrame.title }) }
    private val published = HashMap<Uri, String>()
    private val hideQrLater = Runnable { hideQr() }

    /** Wi-Fi do tablet (roteador/ponto de acesso) para o QR que conecta o celular do convidado. */
    private var guestWifi: String
        get() = prefs.getString("wifiName", "") ?: ""
        set(value) = prefs.edit().putString("wifiName", value.trim()).apply()
    private var guestWifiPassword: String
        get() = prefs.getString("wifiPassword", "") ?: ""
        set(value) = prefs.edit().putString("wifiPassword", value).apply()
    private lateinit var nextArrow: ImageView
    private var savedCount = 0
    private var deletedNumber = -1

    private lateinit var photo: ImageView
    private lateinit var flash: View
    private lateinit var filterName: TextView
    private lateinit var empty: LinearLayout
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var counter: TextView
    private lateinit var bottomBar: LinearLayout
    private val cards = ArrayList<Pair<CabineFilters.Filter, LinearLayout>>()
    private lateinit var filterRow: LinearLayout

    /** Presets do Lightroom importados na cabine (.xmp, .lrtemplate, .dng ou .zip com vários). */
    private val presets by lazy { PresetLibrary(this) }

    /** Os filtros da tela, na ordem dos cards: os prontos e os presets importados. */
    private var filters: List<CabineFilters.Filter> = CabineFilters.ALL

    private val reconnect = Runnable { tryReconnect() }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = intent.usbDevice() ?: return
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) open(device)
                    else setStatus(false, "Acesso à câmera não autorizado")
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> scheduleReconnect(500)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = intent.usbDevice() ?: return
                    if (device.deviceName == askedPermissionFor) askedPermissionFor = null
                    if (device.deviceName == camera?.device?.deviceName) camera?.shutdown()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DiagLog.install(applicationContext)
        HomeActivity.takeCamera(this)
        usb = getSystemService(Context.USB_SERVICE) as UsbManager
        license = LicenseManager(this)
        printFrame = PrintFrame(this)
        val now = Date()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH'h'mm", Locale.US).format(now)
        session = ShootSession("cabine-${now.time}", "Cabine", "Cabine $stamp", now.time)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        immersive()
        applyRotation()

        val events = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        registerReceiver(usbReceiver, events, Context.RECEIVER_NOT_EXPORTED)
        Thread { license.sync() }.start()
        if (!license.state().active) askForKey()
        if (!handleUsbIntent(intent)) tryReconnect()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleUsbIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    override fun onStop() {
        super.onStop()
        // Saindo da Cabine: a foto da tela também vai para a Banlek (as anteriores já foram ao passar).
        if (::session.isInitialized && banlek.settings.ready) current?.let { sendToBanlek(it) }
    }

    override fun onResume() {
        super.onResume()
        banlek.kick()
    }

    override fun onDestroy() {
        unregisterReceiver(usbReceiver)
        main.removeCallbacks(reconnect)
        camera?.shutdown()
        camera = null
        worker.shutdown()
        viewer.shutdown()
        links.stop()
        exporter.shutdown()
        super.onDestroy()
    }

    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.apply {
                hide(WindowInsets.Type.systemBars())
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }

    // ---- Tela ----

    private fun dp(v: Int) = ui.dp(v)

    private fun buildUi() {
        filters = loadFilters()
        photo = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        // Arrastar para o lado passa as fotos (para a esquerda: a seguinte).
        val swipe = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = e2.x - (e1?.x ?: e2.x)
                if (abs(dx) < dp(60) || abs(vx) < abs(vy)) return false
                step(if (dx < 0) 1 else -1)
                return true
            }
        })
        photo.setOnTouchListener { _, e -> swipe.onTouchEvent(e) }
        fun arrow(direction: Int) = ImageView(this).apply {
            setImageResource(R.drawable.ic_chevron_right)
            if (direction < 0) rotation = 180f
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            background = ui.rounded(0x66000000, 32)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            contentDescription = if (direction < 0) "Foto anterior" else "Próxima foto"
            visibility = View.GONE
            setOnClickListener { step(direction) }
        }
        qrOverlay = FrameLayout(this).apply {
            setBackgroundColor(0xF20D0D10.toInt())
            visibility = View.GONE
            isClickable = true
            setOnClickListener { hideQr() }
        }
        prevArrow = arrow(-1)
        nextArrow = arrow(1)
        flash = View(this).apply {
            setBackgroundColor(Color.WHITE)
            alpha = 0f
        }
        filterName = ui.text("", 54f, Color.WHITE, bold = true).apply {
            setShadowLayer(18f, 0f, 2f, Color.BLACK)
            letterSpacing = 0.12f
            alpha = 0f
        }
        empty = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(FrameLayout(this@CabineActivity).apply {
                background = ui.rounded(Palette.CARD, 48, Palette.STROKE)
                addView(ui.icon(R.drawable.ic_camera, Palette.GOLD, 44), FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(96), dp(96)))
            addView(ui.text("Sorria! A foto aparece aqui", 26f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER }, ui.wrap(24))
            addView(ui.text("e você escolhe o filtro na hora.", 18f, Palette.TEXT2).apply { gravity = Gravity.CENTER }, ui.wrap(8))
            addView(ui.primary(R.drawable.ic_usb, "Conectar pelo cabo USB") {
                askedPermissionFor = null
                connect()
            }.apply { setPadding(dp(22), 0, dp(26), 0) }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(52)).apply { topMargin = dp(32) })
        }

        statusDot = ui.dot(Palette.TEXT3)
        statusText = ui.text("Câmera desconectada", 13f, Palette.TEXT2)
        counter = ui.text("", 13f, Palette.TEXT2)
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(22))
            background = ui.gradient(GradientDrawable.Orientation.TOP_BOTTOM, 0x99000000.toInt(), 0x00000000)
            addView(LinearLayout(this@CabineActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ui.rounded(0xB3141418.toInt(), 20, 0x33FFFFFF)
                setPadding(dp(14), dp(8), dp(16), dp(8))
                addView(statusDot)
                addView(statusText, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
                addView(counter, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(View(this@CabineActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(ImageView(this@CabineActivity).apply {
                setImageResource(R.drawable.ic_settings)
                imageTintList = ColorStateList.valueOf(0xE6FFFFFF.toInt())
                contentDescription = "Ajustes"
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = ui.ripple(ui.rounded(0xB3141418.toInt(), 22, 0x33FFFFFF), 22)
                setOnClickListener { showSettings() }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
        }

        // Embaixo: a foto em cada filtro (toque para escolher) e as ações.
        filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), 0, dp(8), 0)
        }
        buildCards()
        // Ícones claros e neutros como no Lightroom; o dourado fica só no "Baixar no celular".
        fun action(icon: Int, name: String, color: Int = Palette.TEXT, onClick: () -> Unit) = ui.tile(icon, name, onClick = onClick).apply {
            contentDescription = name
            textSize = 12.5f
            compoundDrawablePadding = dp(4)
            setPadding(dp(4), dp(10), dp(4), dp(8))
            compoundDrawableTintList = ColorStateList.valueOf(color)
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, dp(18), 0)
            // O principal: o convidado aponta o celular para o QR e baixa a foto na hora.
            addView(ui.primary(R.drawable.ic_qr_code_2, "Baixar no celular") { showQr() }.apply {
                contentDescription = "Baixar no celular"
                textSize = 17f
            }, LinearLayout.LayoutParams(dp(ACTIONS_DP), dp(56)))
            addView(LinearLayout(this@CabineActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                listOf(
                    action(R.drawable.ic_photo_library, "Salvar") { saveCurrent(announce = true) },
                    action(R.drawable.ic_share, "Enviar") { shareCurrent() },
                    action(R.drawable.ic_print, "Imprimir") { printCurrent() },
                    action(R.drawable.ic_delete_outline, "Apagar", Palette.RED) { confirmDelete() },
                ).forEachIndexed { i, v ->
                    addView(v, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(8) })
                }
            }, LinearLayout.LayoutParams(dp(ACTIONS_DP), dp(68)).apply { topMargin = dp(8) })
        }
        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(14))
            // Painel de baixo liso, com um fio em cima, como a faixa de presets do Lightroom.
            background = android.graphics.drawable.LayerDrawable(arrayOf(
                android.graphics.drawable.ColorDrawable(Palette.STROKE),
                android.graphics.drawable.ColorDrawable(Palette.PANEL),
            )).apply { setLayerInset(1, 0, 1, 0, 0) }
            addView(HorizontalScrollView(this@CabineActivity).apply {
                isHorizontalScrollBarEnabled = false
                addView(filterRow)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(actions)
            visibility = View.GONE
        }

        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(photo, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { bottomMargin = dp(172) })
            addView(empty, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(filterName, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
            addView(prevArrow, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.START or Gravity.CENTER_VERTICAL).apply {
                marginStart = dp(16)
                bottomMargin = dp(172)
            })
            addView(nextArrow, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = dp(16)
                bottomMargin = dp(172)
            })
            addView(top, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
            addView(bottomBar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
            addView(flash, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(qrOverlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
        updateCounter()
    }

    /** Um card por filtro: os prontos e, depois, os presets do Lightroom importados. */
    private fun buildCards() {
        filterRow.removeAllViews()
        cards.clear()
        for (f in filters) {
            // Como os presets do Lightroom: a miniatura e, embaixo dela, o nome.
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                background = ui.rounded(Palette.CARD, 6)
                foreground = ui.rounded(Color.TRANSPARENT, 6, Color.TRANSPARENT, 2)
            }
            val label = ui.text(f.name, 13f, Palette.TEXT2).apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(8), dp(4), 0)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                contentDescription = "Filtro ${f.name}"
                addView(image, LinearLayout.LayoutParams(MATCH_PARENT, dp(104)))
                addView(label, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                background = ui.ripple(null, 6)
                setOnClickListener { choose(f) }
            }
            cards += f to card
            filterRow.addView(card, LinearLayout.LayoutParams(dp(164), dp(132)).apply { marginEnd = dp(12) })
        }
    }

    /** Depois de importar ou remover presets: refaz os cards e as miniaturas da foto da tela. */
    private fun filtersChanged() {
        filters = loadFilters()
        val ids = filters.map { it.id }.toSet()
        for (shot in history) if (shot.filter.id !in ids) shot.filter = CabineFilters.ALL[0]
        buildCards()
        current?.let { display(it, flash = false) } ?: highlight()
        updateCounter()
    }

    private fun loadFilters(): List<CabineFilters.Filter> =
        CabineFilters.ALL + presets.all().map { CabineFilters.Filter("preset:${it.file}", it.preset.name, it.preset) }

    private fun setStatus(connected: Boolean, text: String) {
        ui.setDotColor(statusDot, if (connected) Palette.GREEN else Palette.TEXT3)
        statusText.text = text
    }

    private fun updateCounter() {
        val saved = if (savedCount == 0) "" else "$savedCount ${if (savedCount == 1) "foto salva" else "fotos salvas"}"
        val mode = when {
            !allFilters -> ""
            exporting > 0 -> "salvando os ${filters.size - 1} filtros…"
            else -> "${filters.size - 1} filtros ✓"
        }
        val i = history.indexOf(current)
        val position = if (history.size > 1 && i >= 0) "foto ${i + 1} de ${history.size}" else ""
        counter.text = listOf(position, saved, mode).filter { it.isNotEmpty() }.joinToString("  ·  ")
    }

    private fun highlight() {
        val chosen = current?.filter?.id
        for ((f, card) in cards) {
            val on = f.id == chosen
            // Escolhido: contorno branco na miniatura e o nome em branco (como no Lightroom).
            (card.getChildAt(0) as ImageView).foreground = ui.rounded(Color.TRANSPARENT, 6, if (on) Color.WHITE else Color.TRANSPARENT, 2)
            (card.getChildAt(1) as android.widget.TextView).apply {
                setTextColor(if (on) Palette.TEXT else Palette.TEXT2)
                typeface = if (on) ui.medium else android.graphics.Typeface.DEFAULT
            }
        }
    }

    // ---- Fotos e filtros ----

    /** Foto nova: a anterior é salva com o filtro escolhido, e a nova aparece com as miniaturas. */
    private fun showShot(shot: Shot) {
        hideQr()
        leave(current)
        if (allFilters) saveAllFilters(shot)
        if (shot.number != deletedNumber) deletedNumber = -1
        history += shot
        display(shot, flash = true)
    }

    /** Passa para a foto anterior (-1) ou a seguinte (+1) da sessão. */
    private fun step(direction: Int) {
        val shot = current ?: return
        val target = history.getOrNull(history.indexOf(shot) + direction) ?: return
        hideQr()
        leave(shot)
        display(target, flash = false)
    }

    /**
     * Ao sair de uma foto: salva com o filtro escolhido (com os 5 filtros ligados ela já foi,
     * ou está sendo, salva em todos) e solta a memória pesada; voltando a ela, é relida do original.
     */
    private fun leave(shot: Shot?) {
        shot ?: return
        if (banlek.settings.ready && !shot.banlekQueued) sendToBanlek(shot)
        else if ((!allFilters || driveCopy) && (shot.saved == null || shot.savedFilter != saveKey(shot.filter, framedMode))) save(shot, announce = false)
        shot.preview = null
        shot.thumbs.clear()
        shot.rendered.clear()
        shot.framed.clear()
        if (shot.original != null) shot.data = null
    }

    /** Os bytes da foto: os da memória ou, se já saíram, lidos de novo do original salvo. */
    private fun bytes(shot: Shot): ByteArray? = shot.data ?: shot.original?.let { PhotoStore.readBytes(this, it) }

    private fun updateNav() {
        val i = history.indexOf(current)
        prevArrow.visibility = if (i > 0) View.VISIBLE else View.GONE
        nextArrow.visibility = if (i >= 0 && i < history.size - 1) View.VISIBLE else View.GONE
    }

    /** Põe a foto na tela, com o filtro que já tinha sido escolhido para ela, e as miniaturas. */
    private fun display(shot: Shot, flash: Boolean) {
        current = shot
        empty.visibility = View.GONE
        bottomBar.visibility = View.VISIBLE
        if (flash) {
            this.flash.alpha = 0.85f
            this.flash.animate().alpha(0f).setDuration(450).start()
        }
        highlight()
        updateNav()
        updateCounter()
        for ((f, card) in cards) (card.getChildAt(0) as ImageView).setImageBitmap(shot.thumbs[f.id])
        val inFrame = framedMode
        val frame = printFrame.snapshot("Revela", "")
        if (!inFrame) shot.rendered[shot.filter.id]?.let { photo.setImageBitmap(it) }
        val ticket = renders.incrementAndGet()
        viewer.execute {
            if (current !== shot) return@execute // já passou para outra
            val preview = shot.preview ?: bytes(shot)?.let { PhotoStore.decodePreview(it, PREVIEW_PX) }
            if (preview == null) {
                main.post { if (current === shot) Toast.makeText(this, "Não consegui abrir ${shot.name}.", Toast.LENGTH_SHORT).show() }
                return@execute
            }
            shot.preview = preview
            shot.rendered[CabineFilters.ALL[0].id] = preview
            val filter = shot.filter
            val filtered = shot.rendered[filter.id]
                ?: (CabineFilters.look(filter)?.apply(PhotoStore.scaled(preview, PREVIEW_PX)) ?: preview).also { shot.rendered[filter.id] = it }
            val shown = if (inFrame) framedPreview(shot, filter, filtered, frame) else filtered
            main.post {
                if (current === shot && ticket == renders.get()) {
                    photo.setImageBitmap(shown)
                    applyRotation()
                }
            }
            val small = PhotoStore.scaled(preview, THUMB_PX)
            for (f in filters) {
                if (current !== shot) return@execute
                val thumb = shot.thumbs[f.id] ?: (CabineFilters.look(f)?.apply(PhotoStore.scaled(small, THUMB_PX)) ?: small).also { shot.thumbs[f.id] = it }
                main.post {
                    if (current === shot) cards.firstOrNull { it.first.id == f.id }?.second?.let { (it.getChildAt(0) as ImageView).setImageBitmap(thumb) }
                }
            }
        }
    }

    private fun choose(filter: CabineFilters.Filter) {
        val shot = current ?: return
        shot.filter = filter
        highlight()
        filterName.text = filter.name.uppercase(Locale("pt", "BR"))
        filterName.animate().cancel()
        filterName.alpha = 1f
        filterName.animate().alpha(0f).setStartDelay(500).setDuration(600).start()
        val inFrame = framedMode
        val frame = printFrame.snapshot("Revela", "")
        if (!inFrame) shot.rendered[filter.id]?.let {
            photo.setImageBitmap(it)
            return
        }
        val ticket = renders.incrementAndGet()
        viewer.execute {
            if (current !== shot) return@execute
            val filtered = shot.rendered[filter.id] ?: run {
                val preview = shot.preview ?: bytes(shot)?.let { PhotoStore.decodePreview(it, PREVIEW_PX) }?.also { shot.preview = it } ?: return@execute
                (CabineFilters.look(filter)?.apply(PhotoStore.scaled(preview, PREVIEW_PX)) ?: preview).also { shot.rendered[filter.id] = it }
            }
            val out = if (inFrame) framedPreview(shot, filter, filtered, frame) else filtered
            main.post {
                if (current === shot && shot.filter === filter && ticket == renders.get()) {
                    photo.setImageBitmap(out)
                    applyRotation()
                }
            }
        }
    }

    /** Salva em resolução cheia com o filtro escolhido (fora da thread da tela). */
    private fun save(shot: Shot, announce: Boolean, then: ((Uri?) -> Unit)? = null) {
        val filter = shot.filter
        val inFrame = framedMode
        val key = saveKey(filter, inFrame)
        val frame = printFrame.snapshot("Revela", "")
        if (shot.saved != null && shot.savedFilter == key) {
            then?.invoke(shot.saved)
            return
        }
        if (!inFrame) shot.allSaved[filter.id]?.let { uri ->
            // Já salva no modo dos 5 filtros: usa esse arquivo.
            shot.saved = uri
            shot.savedFilter = filter.id
            toDrive(shot, filter.id) { PhotoStore.readBytes(this, uri) }
            if (announce) Toast.makeText(this, "Salva com ${filter.name} ✓", Toast.LENGTH_SHORT).show()
            then?.invoke(uri)
            return
        }
        val data = shot.data // pode sair da memória enquanto espera na fila
        worker.execute {
            val full = (data ?: bytes(shot))?.let { PhotoStore.decodePreview(it, EXPORT_PX) }
            val filtered = full?.let { CabineFilters.look(filter)?.apply(it) ?: it }
            // Na moldura: a página 10×15 montada, a mesma que sai na impressão.
            val out = if (inFrame && filtered != null) PrintLayout.compose(filtered, frame).also { if (it !== filtered) filtered.recycle() } else filtered
            val name = "${shot.name.substringBeforeLast('.')}_${filter.id}${if (inFrame) "_moldura" else ""}.jpg"
            // Um JPEG só, gravado na pasta da sessão e (se ligado) copiado para a do Drive.
            val jpeg = out?.let { java.io.ByteArrayOutputStream().also { o -> it.compress(Bitmap.CompressFormat.JPEG, 93, o) }.toByteArray() }
            out?.recycle()
            val uri = jpeg?.let { PhotoStore.saveJpegBytes(this, session.folder, name, it) }
            main.post {
                if (shot.deleted) {
                    uri?.let { discard(listOf(it)) }
                    return@post
                }
                if (uri != null) {
                    if (shot.saved == null) savedCount++
                    shot.saved = uri
                    shot.savedFilter = key
                    toDrive(shot, key) { jpeg }
                    updateCounter()
                    if (announce) Toast.makeText(this, "Salva com ${filter.name} ✓", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Não consegui salvar a foto.", Toast.LENGTH_LONG).show()
                }
                then?.invoke(uri)
            }
        }
    }

    /**
     * Banlek: a foto vai quando o convidado passa para a próxima (ou ao sair da Cabine), já com o
     * filtro e a moldura que ficaram, para o álbum do FTP do app da Banlek. Uma vez só.
     */
    private fun sendToBanlek(shot: Shot) {
        if (shot.deleted || shot.banlekQueued) return
        shot.banlekQueued = true
        save(shot, announce = false) { uri ->
            if (uri == null || shot.deleted) {
                shot.banlekQueued = false
                return@save
            }
            banlek.enqueue("cabine/${session.id}/${shot.number}", banlekName(shot), uri)
        }
    }

    private fun banlekName(shot: Shot) = FotopExport.fileName(session.name, session.created, shot.number)

    /** Copia o arquivo salvo para a pasta do Drive, trocando a cópia anterior desta foto (mesmo nome). */
    private fun toDrive(shot: Shot, key: String, bytes: () -> ByteArray?) {
        if (!driveCopy || shot.driveKey == key) return
        shot.driveKey = key
        val old = shot.drive
        shot.drive = null
        val folder = LiveTarget.DRIVE.folderFor(printFrame.title)
        val name = "${shot.name.substringBeforeLast('.')}.jpg"
        worker.execute {
            old?.let { PhotoStore.delete(this, it) }
            val copy = bytes()?.let { PhotoStore.saveJpegBytes(this, folder, name, it) }
            main.post {
                when {
                    copy == null -> { shot.driveKey = null; DiagLog.add("cabine: cópia no Drive de ${shot.name} falhou") }
                    shot.deleted || shot.driveKey != key -> discard(listOf(copy))
                    else -> shot.drive = copy
                }
            }
        }
    }

    /**
     * Salva a foto em resolução cheia em cada filtro (menos o Original, que já está em
     * Originais), numa pasta por filtro: "Cabine …/Filtros/Sepia/Cabine_007.jpg".
     */
    private fun saveAllFilters(shot: Shot) {
        exporting++
        updateCounter()
        val data = shot.data
        exporter.execute {
            var done = 0
            try {
                val full = (data ?: bytes(shot))?.let { PhotoStore.decodePreview(it, EXPORT_PX) } ?: return@execute
                for (f in filters) {
                    if (shot.deleted) break
                    val look = CabineFilters.look(f) ?: continue
                    val out = look.apply(full.copy(Bitmap.Config.ARGB_8888, true))
                    val uri = PhotoStore.saveJpeg(this, "${session.folder}/Filtros/${folderName(f)}", "${shot.name.substringBeforeLast('.')}.jpg", out)
                    out.recycle()
                    if (uri != null) {
                        done++
                        main.post { if (shot.deleted) discard(listOf(uri)) else shot.allSaved[f.id] = uri }
                    }
                }
                full.recycle()
            } catch (e: Throwable) {
                DiagLog.add("cabine: filtros de ${shot.name} falharam (${e.javaClass.simpleName}: ${e.message})")
            } finally {
                main.post {
                    exporting--
                    if (shot.deleted) {
                        updateCounter()
                        return@post
                    }
                    if (done > 0 && shot.saved == null) {
                        savedCount++
                        shot.saved = shot.allSaved[shot.filter.id]
                        shot.savedFilter = shot.saved?.let { shot.filter.id }
                    }
                    if (done == 0) Toast.makeText(this, "Não consegui salvar os filtros de ${shot.name}.", Toast.LENGTH_LONG).show()
                    updateCounter()
                }
            }
        }
    }

    /** Nome de pasta sem acento nem símbolo: "P&B" → "PB", "Sépia" → "Sepia". */
    private fun folderName(f: CabineFilters.Filter) = SessionNames.prefix(f.name).replace("_", "")

    private fun saveCurrent(announce: Boolean) {
        current?.let { save(it, announce) }
    }

    private fun shareCurrent() {
        val shot = current ?: return
        save(shot, announce = false) { uri ->
            uri ?: return@save
            val intent = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uri).setType("image/jpeg")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.clipData = ClipData.newUri(contentResolver, "Foto", uri)
            runCatching { startActivity(Intent.createChooser(intent, "Enviar a foto")) }
        }
    }

    /** Monta na moldura (papel 10×15 da Selphy) e abre a impressão do Android. */
    private fun printCurrent() {
        val shot = current ?: return
        val frame = printFrame.snapshot("Revela", "")
        if (framedMode) {
            save(shot, announce = false) { uri ->
                uri ?: return@save
                runCatching { PhotoPrinting.print(this, "Eventos Pro", listOf(uri)) }
            }
            return
        }
        save(shot, announce = false) { uri ->
            uri ?: return@save
            worker.execute {
                val data = PhotoStore.readBytes(this, uri) ?: return@execute
                val bitmap = PhotoStore.decodePreview(data, 2400) ?: return@execute
                val composed = PrintLayout.compose(bitmap, frame)
                val page = PhotoStore.saveJpeg(this, "${session.folder}/Impressas", "${shot.name.substringBeforeLast('.')}_impressao.jpg", composed)
                main.post {
                    if (page != null && shot.deleted) {
                        discard(listOf(page))
                        return@post
                    }
                    page?.let { shot.extras += it }
                    page?.let { runCatching { PhotoPrinting.print(this, "Eventos Pro", listOf(it)) } }
                        ?: Toast.makeText(this, "Não consegui montar a impressão.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /**
     * QR para o convidado baixar a foto (com o filtro escolhido) no celular. Se o Wi-Fi do tablet
     * estiver nos Ajustes, mostra antes o QR que conecta o celular nessa rede.
     */
    private fun showQr() {
        val shot = current ?: return
        save(shot, announce = false) { uri ->
            if (uri == null || current !== shot) return@save
            links.start()
            val id = published.getOrPut(uri) {
                links.publish("${shot.name.substringBeforeLast('.')}.jpg") { PhotoStore.readBytes(this, uri) }
            }
            val url = links.linkUrl(id)
            if (url == null) {
                Toast.makeText(this, "O tablet não está em nenhuma rede. Ligue o Wi-Fi ou o roteador (ponto de acesso) do tablet.", Toast.LENGTH_LONG).show()
                return@save
            }
            DiagLog.add("cabine: QR de ${shot.name} em $url")
            showQrOverlay(url)
        }
    }

    /** A foto que está na tela (com filtro e, se ligado, a moldura) com o QR ao lado, em tela cheia. */
    private fun showQrOverlay(url: String) {
        qrOverlay.removeAllViews()
        val wifi = guestWifi
        val shown = (photo.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return
        val brand = BrandSettings(this)
        val logo = if (brand.useLogo) Watermark(this).logoPng()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } else null
        val content = PhotoQrScreen.Content(
            photo = shown, url = url,
            event = printFrame.title,
            byline = brand.studio.ifBlank { brand.instagram.takeIf { it.isNotBlank() }?.let { "@" + it.removePrefix("@") } ?: "" },
            logo = logo,
            wifiName = wifi,
            wifiQr = wifi.takeIf { it.isNotEmpty() }?.let { GalleryServer.wifiQr(it, guestWifiPassword) },
        )
        qrOverlay.addView(PhotoQrScreen.build(this, content) { hideQr() }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        qrOverlay.visibility = View.VISIBLE
        main.removeCallbacks(hideQrLater)
        main.postDelayed(hideQrLater, QR_TIMEOUT_MS)
    }

    private fun hideQr() {
        main.removeCallbacks(hideQrLater)
        if (::qrOverlay.isInitialized) qrOverlay.visibility = View.GONE
    }

    private fun openAutosync() {
        val target = LiveTarget.DRIVE
        val intent = target.launchIntent(this)
        if (intent != null) {
            runCatching { startActivity(intent) }
            return
        }
        Toast.makeText(this, "DriveSync não encontrado no tablet. Abrindo a loja.", Toast.LENGTH_LONG).show()
        runCatching { startActivity(target.storeIntent()) }.onFailure { runCatching { startActivity(target.siteIntent()) } }
    }

    /** Pergunta antes: a cabine fica com o convidado, e apagar não tem volta. */
    private fun confirmDelete() {
        val shot = current ?: return
        AlertDialog.Builder(this)
            .setTitle("Apagar esta foto?")
            .setMessage("Some da tela e do tablet: o original e as versões com filtro. A cópia no cartão da câmera continua lá.")
            .setPositiveButton("Apagar") { _, _ -> delete(shot) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun delete(shot: Shot) {
        shot.deleted = true
        if (shot.banlekQueued) {
            val album = banlek.settings.album
            val name = banlekName(shot)
            worker.execute { banlek.queue.cancel(album, name) }
        }
        deletedNumber = shot.number
        if (shot.saved != null) savedCount = maxOf(0, savedCount - 1)
        val files = (listOfNotNull(shot.original, shot.saved, shot.drive) + shot.allSaved.values + shot.extras).distinct()
        val i = history.indexOf(shot)
        history.remove(shot)
        shot.preview = null
        shot.thumbs.clear()
        shot.rendered.clear()
        shot.data = null
        if (current === shot) {
            hideQr()
            current = null
            renders.incrementAndGet()
            // Mostra a foto seguinte (ou a anterior, se era a última); sem nenhuma, volta a esperar.
            val next = history.getOrNull(i) ?: history.getOrNull(i - 1)
            if (next != null) {
                display(next, flash = false)
            } else {
                photo.setImageDrawable(null)
                for ((_, card) in cards) (card.getChildAt(0) as ImageView).setImageDrawable(null)
                bottomBar.visibility = View.GONE
                empty.visibility = View.VISIBLE
                highlight()
                updateNav()
            }
        }
        updateCounter()
        // Na fila de quem salva: o que já estava sendo gravado termina antes (e se apaga sozinho, pelo "deleted").
        worker.execute {
            val failed = files.count { !PhotoStore.delete(this, it) }
            main.post {
                Toast.makeText(
                    this,
                    if (failed == 0) "Foto apagada." else "Foto apagada da tela, mas $failed arquivo(s) não saíram. Apague pela Galeria.",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    /** Apaga arquivos que terminaram de salvar depois que a foto já tinha sido apagada. */
    private fun discard(files: List<Uri>) {
        worker.execute { files.forEach { PhotoStore.delete(this, it) } }
    }

    // ---- Ajustes ----

    private fun showSettings() {
        lateinit var dialog: AlertDialog
        fun close(action: () -> Unit) = { dialog.dismiss(); action() }
        val title = EditText(this).apply {
            hint = "Nome do evento (sai na impressão)"
            setText(printFrame.title)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine()
        }
        val wifiName = EditText(this).apply {
            hint = "Nome da rede (ex.: Revela-Cabine)"
            setText(guestWifi)
            setSingleLine()
        }
        val wifiPassword = EditText(this).apply {
            hint = "Senha da rede"
            setText(guestWifiPassword)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setSingleLine()
        }
        val arts = listOfNotNull(if (printFrame.hasPortraitArt) "em pé" else null, if (printFrame.hasLandscapeArt) "deitada" else null)
        val state = license.state()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(ui.row(R.drawable.ic_usb, "Conectar câmera", onClick = close {
                askedPermissionFor = null
                connect()
            }), ui.matchWidth(48))
            addView(ui.text("As fotos ficam em Imagens › Revela › ${session.folder}", 12f, Palette.TEXT3), ui.wrap(8))
            addView(android.widget.Switch(this@CabineActivity).apply {
                text = "Girar a tela conforme a foto (vertical em pé, horizontal deitada)"
                isChecked = autoRotate
                setTextColor(Palette.TEXT)
                setPadding(0, dp(14), 0, dp(4))
                setOnCheckedChangeListener { _, on -> autoRotate = on }
            })
            addView(ui.cardTitle(R.drawable.ic_auto_awesome, "Filtros").apply { setPadding(0, dp(20), 0, dp(6)) })
            addView(android.widget.Switch(this@CabineActivity).apply {
                text = "Salvar cada foto em todos os filtros automaticamente"
                isChecked = allFilters
                setTextColor(Palette.TEXT)
                setOnCheckedChangeListener { _, on ->
                    allFilters = on
                    updateCounter()
                    // Liga no meio do evento: a foto da tela também entra.
                    if (on) current?.takeIf { it.allSaved.isEmpty() }?.let { saveAllFilters(it) }
                }
            })
            addView(ui.text("${filters.drop(1).joinToString(", ") { it.name }}: cada um numa pasta (Filtros › Sepia…). O convidado continua escolhendo o filtro da tela, para enviar ou imprimir.", 12f, Palette.TEXT3), ui.wrap(6))
            // Presets do Lightroom: viram cards novos ao lado dos filtros prontos.
            addView(ui.cardTitle(R.drawable.ic_auto_awesome, "Presets do Lightroom").apply { setPadding(0, dp(20), 0, dp(6)) })
            addView(ui.row(R.drawable.ic_upload_file, "Importar presets (.xmp, .zip, .dng)…", onClick = close { importPresets() }), ui.matchWidth(48))
            val imported = presets.all()
            if (imported.isEmpty()) {
                addView(ui.text("Exporte do Lightroom (Predefinições › Exportar) ou use os .xmp/.zip que você comprou. Pode escolher vários de uma vez; cada preset vira um filtro para o convidado escolher.", 12f, Palette.TEXT3), ui.wrap(6))
            } else {
                for (entry in imported) {
                    addView(ui.row(R.drawable.ic_delete_outline, entry.preset.name, chevron = false, onClick = close { confirmRemovePreset(entry) }).apply {
                        contentDescription = "Remover o preset ${entry.preset.name}"
                    }, ui.matchWidth(44, 4))
                }
                addView(ui.text("Toque num preset para removê-lo.", 12f, Palette.TEXT3), ui.wrap(4))
            }
            addView(ui.cardTitle(R.drawable.ic_qr_code_2, "QR Code para o convidado").apply { setPadding(0, dp(20), 0, dp(6)) })
            addView(ui.text(
                "O celular do convidado precisa estar na mesma rede do tablet. O mais fácil: ligue o roteador (ponto de acesso) do tablet " +
                    "e escreva aqui o nome e a senha dele. O QR mostra primeiro o Wi-Fi e depois a foto. Não precisa de internet.",
                12f, Palette.TEXT3,
            ), ui.wrap(2))
            addView(wifiName)
            addView(wifiPassword)
            addView(ui.cardTitle(R.drawable.ic_upload_file, "Google Drive").apply { setPadding(0, dp(20), 0, dp(6)) })
            addView(android.widget.Switch(this@CabineActivity).apply {
                text = "Cópia de cada foto no Google Drive"
                isChecked = driveCopy
                setTextColor(Palette.TEXT)
                setOnCheckedChangeListener { _, on -> driveCopy = on }
            })
            addView(ui.text(
                "Vai a foto com o filtro escolhido (e na moldura, se ligado) para ${LiveTarget.DRIVE.path} › ${LiveTarget.eventFolder(printFrame.title)}: uma pasta por evento, com o nome do evento da Impressão (sem nome, a data do dia). " +
                    "Recomendado no DriveSync: Upload only; em Two-way, apagar uma foto na Cabine também apaga no Drive. " +
                    "Precisa de internet: com o roteador do tablet ligado, use o 4G do próprio tablet.",
                12f, Palette.TEXT3,
            ), ui.wrap(6))
            addView(ui.row(R.drawable.ic_upload_file, "Abrir o DriveSync", onClick = close { openAutosync() }), ui.matchWidth(48, 8))
            addBanlekSettings(this)
            addView(ui.cardTitle(R.drawable.ic_print, "Impressão").apply { setPadding(0, dp(20), 0, dp(6)) })
            addView(title)
            addView(android.widget.Switch(this@CabineActivity).apply {
                text = "Foto já dentro da moldura na tela"
                isChecked = framedMode
                setTextColor(Palette.TEXT)
                setPadding(0, dp(12), 0, dp(4))
                setOnCheckedChangeListener { _, on -> framedMode = on }
            })
            addView(ui.text("O convidado vê a foto na moldura do evento e recebe assim no celular, no envio e na impressão.", 12f, Palette.TEXT3), ui.wrap(2))
            addView(ui.row(R.drawable.ic_crop, if (arts.isEmpty()) "Usar a arte do evento (PNG)…" else "Arte: ${arts.joinToString(" e ")} · trocar…", onClick = close {
                printFrame.title = title.text.toString()
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQUEST_ART)
            }), ui.matchWidth(48, 8))
            if (arts.isNotEmpty()) addView(ui.row(R.drawable.ic_delete_outline, "Voltar para a moldura padrão", chevron = false, onClick = close {
                printFrame.clearArt()
                frameChanged()
            }), ui.matchWidth(48, 8))
            addView(ui.cardTitle(R.drawable.ic_workspace_premium, "Assinatura").apply { setPadding(0, dp(20), 0, dp(6)) })
            addView(ui.text(
                when (state) {
                    is LicenseManager.State.Licensed -> "Ativa até ${LicenseManager.format(state.license.until)}"
                    is LicenseManager.State.Trial -> "Teste grátis: ${state.daysLeft + 1} dia(s)"
                    else -> "Inativa: insira uma chave"
                },
                13f, Palette.TEXT2,
            ))
            addView(ui.row(R.drawable.ic_key, "Inserir chave de ativação", onClick = close { askForKey() }), ui.matchWidth(48, 8))
            addView(ui.row(R.drawable.ic_photo_camera, "Trocar para o Revela (modo fotógrafo)", onClick = close { HomeActivity.switchMode(this@CabineActivity) }), ui.matchWidth(48, 16))
            addView(ui.row(R.drawable.ic_bug_report, "Diagnóstico", onClick = close { showDiagnostics() }), ui.matchWidth(48, 8))
            addView(ui.text("Eventos Pro ${BuildConfig.VERSION_NAME}", 12f, Palette.TEXT3), ui.wrap(12))
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("Ajustes")
            .setView(ScrollView(this).apply { addView(column) })
            .setPositiveButton("Fechar") { _, _ -> printFrame.title = title.text.toString() }
            .show()
        dialog.setOnDismissListener {
            guestWifi = wifiName.text.toString()
            guestWifiPassword = wifiPassword.text.toString()
        }
    }

    @Deprecated("Activity sem AndroidX: o retorno do seletor de arquivos ainda chega por aqui.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PRESETS && resultCode == RESULT_OK && data != null) {
            importedPresets(data)
            return
        }
        if (requestCode != REQUEST_ART || resultCode != RESULT_OK) return
        val saved = data?.data?.let { PhotoStore.readBytes(this, it) }?.let { printFrame.setArt(it) }
        Toast.makeText(this, saved?.let { "Arte $it salva." } ?: "Não consegui abrir essa imagem.", Toast.LENGTH_LONG).show()
        frameChanged()
    }

    /** Trocou a arte: a foto da tela, se estiver na moldura, é montada de novo. */
    private fun frameChanged() {
        val shot = current ?: return
        shot.savedFilter = shot.savedFilter.takeUnless { framedMode }
        if (framedMode) display(shot, flash = false)
    }

    private fun importPresets() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_PRESETS)
    }

    private fun importedPresets(data: Intent) {
        val uris = data.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } } ?: listOfNotNull(data.data)
        worker.execute {
            var failed = 0
            val names = ArrayList<String>()
            for (uri in uris) {
                val bytes = PhotoStore.readBytes(this, uri)
                val found = bytes?.let { runCatching { presets.import(displayName(uri), it) }.getOrNull() }.orEmpty()
                if (found.isEmpty()) failed++ else names += found.map { it.preset.name }
            }
            main.post {
                if (names.isNotEmpty()) filtersChanged()
                val message = when {
                    names.isEmpty() -> "Não reconheci como preset do Lightroom (.xmp, .lrtemplate, .dng ou .zip)."
                    names.size == 1 -> "Preset \"${names[0]}\" importado: já está nos filtros."
                    else -> "${names.size} presets importados: já estão nos filtros."
                } + if (names.isNotEmpty() && failed > 0) " $failed arquivo(s) não reconhecido(s)." else ""
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmRemovePreset(entry: PresetLibrary.Entry) {
        AlertDialog.Builder(this)
            .setTitle("Remover \"${entry.preset.name}\"?")
            .setMessage("Sai dos filtros da cabine. As fotos já salvas com ele continuam na Galeria.")
            .setPositiveButton("Remover") { _, _ ->
                presets.remove(entry.file)
                filtersChanged()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun displayName(uri: Uri): String =
        runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "preset"

    private fun askForKey() {
        val field = EditText(this).apply {
            hint = "REVELA-…"
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Chave de ativação")
            .setMessage("Cole a sua chave do Revela. Código deste tablet: ${license.deviceCode}")
            .setView(LinearLayout(this).apply {
                setPadding(dp(20), 0, dp(20), 0)
                addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            })
            .setPositiveButton("Ativar") { _, _ ->
                val text = field.text.toString()
                Thread {
                    val error = license.activate(text)
                    main.post {
                        Toast.makeText(this, error ?: "Eventos Pro ativado.", Toast.LENGTH_LONG).show()
                        if (error == null) tryReconnect()
                    }
                }.start()
            }
            .setNegativeButton("Agora não", null)
            .show()
    }

    private fun showDiagnostics() {
        val text = DiagLog.text()
        AlertDialog.Builder(this)
            .setTitle("Diagnóstico")
            .setView(ScrollView(this).apply {
                addView(ui.text(text.ifBlank { "(vazio)" }, 11f, Palette.TEXT2).apply {
                    typeface = android.graphics.Typeface.MONOSPACE
                    setTextIsSelectable(true)
                    setPadding(dp(20), dp(8), dp(20), dp(8))
                })
            })
            .setPositiveButton("Fechar", null)
            .setNeutralButton("Copiar") { _, _ ->
                (getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(ClipData.newPlainText("Diagnóstico", text))
            }
            .show()
    }

    // ---- Câmera no USB (como no Revela) ----

    private fun handleUsbIntent(intent: Intent?): Boolean {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return false
        val device = intent.usbDevice() ?: return false
        if (usb.hasPermission(device)) open(device) else requestPermission(device)
        return true
    }

    private fun connect() {
        val device = findCamera()
        if (device == null) {
            setStatus(false, "Nenhuma câmera no cabo (Sony: Conexão USB em PC Remoto)")
            return
        }
        if (usb.hasPermission(device)) open(device) else requestPermission(device)
    }

    private fun requestPermission(device: UsbDevice) {
        askedPermissionFor = device.deviceName
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(packageName)
        usb.requestPermission(device, PendingIntent.getBroadcast(this, 0, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    private fun scheduleReconnect(delayMs: Long) {
        main.removeCallbacks(reconnect)
        main.postDelayed(reconnect, delayMs)
    }

    private fun tryReconnect() {
        if (camera != null || isFinishing || isDestroyed) return
        val device = findCamera()
        when {
            device == null -> scheduleReconnect(RETRY_MS)
            usb.hasPermission(device) -> open(device)
            askedPermissionFor != device.deviceName -> {
                requestPermission(device)
                scheduleReconnect(RETRY_MS)
            }
            else -> scheduleReconnect(RETRY_MS)
        }
    }

    private fun open(device: UsbDevice) {
        if (camera != null || isFinishing || isDestroyed) return
        main.removeCallbacks(reconnect)
        if (!license.state().active) {
            setStatus(false, "Assinatura inativa: toque na engrenagem e insira a chave")
            return
        }
        val iface = ptpInterface(device)
        val connection = iface?.let { usb.openDevice(device) }
        if (iface == null || connection == null) {
            setStatus(false, if (device.vendorId == Cameras.VENDOR_SONY) "Mude a Conexão USB da Sony para PC Remoto" else "A câmera não abriu no USB")
            scheduleReconnect(RETRY_MS)
            return
        }
        setStatus(false, "Conectando a ${device.productName ?: "câmera"}…")
        camera = CameraSession(applicationContext, device, connection, iface, this) { session.target(it) }.also { it.start() }
    }

    private fun findCamera(): UsbDevice? =
        usb.deviceList.values.firstOrNull { it.vendorId in Cameras.VENDORS && ptpInterface(it) != null }
            ?: usb.deviceList.values.firstOrNull { it.vendorId in Cameras.VENDORS }

    private fun ptpInterface(device: UsbDevice): UsbInterface? {
        val interfaces = (0 until device.interfaceCount).map { device.getInterface(it) }
        return interfaces.firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE }
            ?: interfaces.firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC && it.endpointCount >= 3 }
    }

    override fun onStatus(text: String) {
        if (camera != null) statusText.text = text
    }

    override fun onConnected(model: String) = setStatus(true, "$model conectada")

    override fun onShot(target: ShotTarget, data: ByteArray, original: Uri?) {
        if (isDestroyed) return
        // RAW sozinho não serve para a cabine (a prévia é pequena); RAW+JPEG usa o JPEG.
        // O par (RAW ou JPEG) de uma foto que acabou de ser apagada também vai embora.
        if (target.number == deletedNumber) {
            original?.let { discard(listOf(it)) }
            return
        }
        val last = history.lastOrNull()
        if (PhotoStore.isRaw(target.name) && last?.number == target.number) {
            original?.let { last.extras += it }
            return
        }
        val shot = Shot(target.number, target.name, original, data)
        if (last?.number == target.number) {
            // Chegou o JPEG de uma foto que veio antes só em RAW: o JPEG toma o lugar dela.
            history.remove(last)
            last.original?.let { shot.extras += it }
            if (current === last) current = null
        }
        showShot(shot)
        // Toda foto que chega já vai para o Drive (com o filtro da tela); trocar o filtro troca a cópia.
        if (driveCopy) save(shot, announce = false)
    }

    override fun onDisconnected(session: CameraSession, reason: String?) {
        if (session !== camera || isFinishing || isDestroyed) return
        camera = null
        setStatus(false, if (reason != null) "Câmera desconectada: tentando de novo…" else "Câmera desconectada")
        scheduleReconnect(RETRY_MS)
    }

    private fun Intent.usbDevice(): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else @Suppress("DEPRECATION") getParcelableExtra(UsbManager.EXTRA_DEVICE)

    /** Ajustes da Banlek na engrenagem: ligar, nome do álbum, testar e o resumo da fila. */
    private fun addBanlekSettings(column: LinearLayout) {
        val st = banlek.settings
        column.addView(ui.cardTitle(R.drawable.ic_upload_file, "Banlek").apply { setPadding(0, dp(20), 0, dp(6)) })
        val album = android.widget.EditText(this).apply {
            hint = "Nome do álbum na Banlek (ex.: Benza no P10)"
            setText(st.album)
            setSingleLine()
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.TEXT3)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { st.album = s?.toString().orEmpty() }
            })
        }
        val toggle = android.widget.Switch(this).apply {
            text = "Mandar cada foto para o álbum da Banlek"
            isChecked = st.enabled
            setTextColor(Palette.TEXT)
            setOnCheckedChangeListener { view, on ->
                if (on && album.text.isBlank()) {
                    view.isChecked = false
                    Toast.makeText(this@CabineActivity, "Escreva o nome do álbum primeiro.", Toast.LENGTH_LONG).show()
                    return@setOnCheckedChangeListener
                }
                st.enabled = on
                if (on) banlek.kick()
            }
        }
        column.addView(toggle)
        column.addView(album)
        val c = banlek.queue.counts()
        val waiting = (c[com.phill.sonytether.banlek.BanlekState.WAITING] ?: 0) + (c[com.phill.sonytether.banlek.BanlekState.RETRY] ?: 0)
        column.addView(ui.text(
            "Vai a foto com o filtro (e a moldura) que o convidado deixou, quando ele passa para a próxima ou você sai da Cabine. " +
                "No app da Banlek: álbum › Camera Connection › By Wi-Fi (FTP) › Use this destination, e deixe o app aberto. A câmera fica no cabo, na Cabine. " +
                "Fila: ${c[com.phill.sonytether.banlek.BanlekState.SENT] ?: 0} enviadas, $waiting esperando, ${c[com.phill.sonytether.banlek.BanlekState.FAILED] ?: 0} com erro.",
            12f, Palette.TEXT3,
        ), ui.wrap(6))
        column.addView(ui.row(R.drawable.ic_wifi, "Testar a conexão com o FTP da Banlek") {
            banlek.test { ok, message ->
                main.post { if (!isDestroyed) Toast.makeText(this, if (ok) "Banlek OK: $message" else message, Toast.LENGTH_LONG).show() }
            }
        }, ui.matchWidth(48, 8))
    }

    private companion object {
        const val ACTION_USB_PERMISSION = "com.phill.sonytether.cabine.USB_PERMISSION"
        const val REQUEST_ART = 7
        const val REQUEST_PRESETS = 8
        const val RETRY_MS = 2500L
        const val PREVIEW_PX = 2560
        const val THUMB_PX = 320
        const val EXPORT_PX = 4096
        const val ACTIONS_DP = 320
        const val QR_TIMEOUT_MS = 90_000L
    }
}
