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

class MainActivity : Activity(), CameraSession.Listener, ZoomImageView.Listener, GalleryServer.Source, PresentationView.Source {

    private lateinit var usb: UsbManager
    private lateinit var library: PresetLibrary
    private lateinit var sessions: SessionStore
    private lateinit var watermark: Watermark
    private lateinit var printFrame: PrintFrame
    private lateinit var sales: SalesSettings
    private lateinit var live: Map<LiveTarget, LiveSettings>
    private lateinit var liveCounter: TextView
    private lateinit var salesCounter: TextView
    private lateinit var printButton: Button
    private lateinit var printFavoritesButton: Button
    private lateinit var printCounter: TextView
    private lateinit var brandSettings: BrandSettings
    private lateinit var license: LicenseManager
    private lateinit var licenseBanner: TextView
    private lateinit var alertBanner: TextView
    private lateinit var eventStatus: TextView

    // ---- Avisos do evento ----
    private var cameraBattery: Int? = null
    private var photoBytes = Alerts.DEFAULT_PHOTO_BYTES
    private var alerts: List<Alerts.Alert> = emptyList()
    private val alertTick = object : Runnable {
        override fun run() {
            refreshAlerts()
            main.postDelayed(this, ALERT_TICK_MS)
        }
    }
    private val networkWatch = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) { main.post { refreshAlerts() } }
        override fun onLost(network: android.net.Network) { main.post { refreshAlerts() } }
        override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) { main.post { refreshAlerts() } }
    }

    /** Fila do upload em tempo real: fotos esperando a vez e as que deram problema nesta execução. */
    private val livePending = LiveTarget.values().associateWith { java.util.concurrent.atomic.AtomicInteger() }
    private val liveFailed = LiveTarget.values().associateWith { java.util.concurrent.atomic.AtomicInteger() }
    private lateinit var presetStrip: PresetStrip
    private var camera: CameraSession? = null
    private val main = Handler(Looper.getMainLooper())

    /** Decodificar, aplicar preset e salvar: uma foto por vez, fora da thread da tela. */
    private val processor = Executors.newSingleThreadExecutor()

    /** Trechos em resolução cheia para o zoom: separado para não esperar fotos sendo reveladas. */
    private val detailer = Executors.newSingleThreadExecutor()
    private val latestDetail = AtomicInteger()
    private var region: PhotoStore.Region? = null
    private var regionFor: SessionPhoto? = null

    @Volatile
    private lateinit var shoot: ShootSession

    @Volatile
    private var look = Look(null, null, "none")

    /** Tabelas dos ajustes do editor, pela assinatura: mexer num slider não refaz as outras. */
    private val manualLooks = ConcurrentHashMap<String, PresetLook>()
    private var editor: View? = null
    private var cropper: View? = null
    private var copiedEdit: PhotoEdit? = null
    private val latestRender = AtomicInteger()
    private var editStart = ""
    private val fullRender = Runnable { rerenderCurrent() }

    private val ui by lazy { Ui(this) }
    private lateinit var root: LinearLayout
    private lateinit var stage: FrameLayout
    private lateinit var panel: LinearLayout
    private lateinit var pageScroll: ScrollView
    private val tabs = ArrayList<TextView>()
    private val pages = ArrayList<LinearLayout>()
    private lateinit var viewer: ZoomImageView
    private lateinit var hint: TextView
    private lateinit var badge: TextView
    private lateinit var ratingBar: LinearLayout
    private lateinit var heart: ImageView
    private lateinit var stars: List<ImageView>
    private lateinit var moreButton: ImageView
    private lateinit var emptyState: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var photoTitle: TextView
    private lateinit var photoInfo: TextView
    private lateinit var statusDot: View
    private lateinit var statusTitle: TextView
    private lateinit var editPanelButton: Button
    private lateinit var cropPanelButton: Button
    private lateinit var strip: HorizontalScrollView
    private lateinit var thumbs: LinearLayout
    private lateinit var lock: ImageView
    private lateinit var status: TextView
    private lateinit var connectButton: Button
    private lateinit var ftpButton: Button
    private lateinit var sessionButton: Button
    private lateinit var filterButton: Button
    private lateinit var presetButton: Button
    private lateinit var amountLabel: TextView
    private lateinit var amountBar: SeekBar
    private lateinit var presetNote: TextView
    private lateinit var watermarkButton: Button
    private lateinit var shareButton: Button
    private lateinit var qrButton: Button
    private lateinit var showCounter: TextView
    private lateinit var eventButton: Button
    private lateinit var counter: TextView
    private lateinit var frameButton: Button

    private class Tile(val frame: FrameLayout, val image: ImageView, val marks: TextView)

    private val tiles = HashMap<SessionPhoto, Tile>()
    private var current: SessionPhoto? = null
    private var currentOriginal: Bitmap? = null
    private var currentShown: Bitmap? = null
    @Volatile
    private var selecting = 0

    /** Índice em [FILTERS]. */
    private var filter = 0

    /** O que a galeria do QR code mostra: as fotos do filtro, da mais nova para a mais antiga. */
    @Volatile
    private var galleryPhotos: List<SessionPhoto> = emptyList()
    private var server: GalleryServer? = null
    private var ftp: FtpServer? = null
    private val thumbCache = ConcurrentHashMap<String, ByteArray>()

    /** O que o slideshow mostra: favoritas (ou todas), da mais antiga para a mais nova. */
    @Volatile
    private var slidePhotos: List<SessionPhoto> = emptyList()
    private var presentation: PresentationView? = null
    private var slideMode = 0

    /** Seleção automática: marca tremidas, olhos fechados e repetidas assim que a foto chega. */
    private var autoSelect: Boolean
        get() = prefs().getBoolean(KEY_AUTO_SELECT, true)
        set(value) = prefs().edit().putBoolean(KEY_AUTO_SELECT, value).apply()

    /** Na exibição e no slideshow, pula as fotos que a seleção separou. */
    private var showOnlyGood: Boolean
        get() = prefs().getBoolean(KEY_SHOW_GOOD, true)
        set(value) = prefs().edit().putBoolean(KEY_SHOW_GOOD, value).apply()

    private val eyes by lazy { EyeCheck(this) }

    /** Análise da sessão inteira numa fila própria: as fotos novas da câmera não esperam por ela. */
    private val analyzer = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var analyzing = false

    @Volatile
    private var logoCache: ByteArray? = null

    /** Para onde volta a escolha do logo: marca d'água ou sua marca. */
    private var logoFor = REQUEST_LOGO
    private var frameIndex = 0
    private var lastAmount = -1

    private var clientMode = false

    // Reconexão automática
    private var retryDelay = RETRY_MIN_MS
    private var askedPermissionFor: String? = null
    private val reconnect = Runnable { tryReconnect() }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = intent.usbDevice() ?: return
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) open(device)
                    else setStatus("Acesso à câmera não autorizado. Toque em Conectar câmera para pedir de novo.")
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
        usb = getSystemService(Context.USB_SERVICE) as UsbManager
        library = PresetLibrary(this)
        sessions = SessionStore(this)
        watermark = Watermark(this)
        printFrame = PrintFrame(this)
        sales = SalesSettings(this)
        live = LiveTarget.values().associateWith { LiveSettings(this, it) }
        brandSettings = BrandSettings(this)
        license = LicenseManager(this)
        filter = prefs().getInt(KEY_FILTER, 0).coerceIn(FILTERS.indices)
        slideMode = prefs().getInt(KEY_SLIDE_MODE, 0)
        frameIndex = prefs().getInt(KEY_FRAME, 0).coerceIn(Frames.ALL.indices)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        applyOrientation(resources.configuration)
        setLink(LINK_OFF)
        viewer.frame = frameIndex
        updateFrameButton()
        presetStrip.rebuild()
        lookChanged(rerender = false)
        openSession(sessions.current() ?: sessions.create(SessionNames.DEFAULT_NAME))

        val usbEvents = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        // Antes do Android 13 a flag é ignorada; a partir dele, impede outros apps de mandar esses avisos.
        registerReceiver(usbReceiver, usbEvents, Context.RECEIVER_NOT_EXPORTED)

        updateLicense()
        if (!license.state().active) showPaywall()
        Thread {
            license.sync()
            main.post { if (!isDestroyed) updateLicense() }
        }.start()
        if (ftpEnabled && license.state().active) startFtp()
        // Modo evento continua de onde parou (a galeria só sobe se o tablet já estiver numa rede).
        if (eventMode && eventWants("gallery") && license.state().active && GalleryServer.localAddress() != null) startServer()
        updateEventButton()
        runCatching { getSystemService(android.net.ConnectivityManager::class.java)?.registerDefaultNetworkCallback(networkWatch) }
        main.post(alertTick)
        if (license.state().active) main.postDelayed({ if (!isDestroyed) showTipsOnce() }, 800)
        if (!handleUsbIntent(intent)) tryReconnect()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleUsbIntent(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientation(newConfig)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && (clientMode || presentation != null)) setFullScreen(true)
    }

    @Deprecated("Activity sem AndroidX: o botão voltar ainda chega por aqui.")
    override fun onBackPressed() {
        if (presentation != null) {
            Toast.makeText(this, "Exibição: toque na tela e segure \"Sair\" para fechar.", Toast.LENGTH_SHORT).show()
            return
        }
        if (clientMode) {
            Toast.makeText(this, "Modo cliente: segure o cadeado por 2 segundos para sair.", Toast.LENGTH_SHORT).show()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onDestroy() {
        presentation?.stop()
        unregisterReceiver(usbReceiver)
        main.removeCallbacks(reconnect)
        main.removeCallbacks(alertTick)
        runCatching { getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(networkWatch) }
        camera?.shutdown()
        server?.stop()
        ftp?.stop()
        presetStrip.shutdown()
        processor.shutdownNow()
        detailer.shutdownNow()
        analyzer.shutdownNow()
        eyes.close()
        super.onDestroy()
    }

    // ---- Conexão USB ----

    private fun handleUsbIntent(intent: Intent?): Boolean {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return false
        val device = intent.usbDevice() ?: return false
        if (usb.hasPermission(device)) open(device) else requestPermission(device)
        return true
    }

    private fun connect() {
        val device = findCamera()
        if (device == null) {
            setStatus("Nenhuma câmera encontrada no cabo. Ligue a Sony, Canon ou Nikon pelo USB (Sony: Conexão USB em PC Remoto).")
            return
        }
        if (usb.hasPermission(device)) open(device) else requestPermission(device)
    }

    private fun requestPermission(device: UsbDevice) {
        askedPermissionFor = device.deviceName
        setStatus("Autorize o acesso à câmera na janela do Android.")
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(packageName)
        val flags = PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        usb.requestPermission(device, PendingIntent.getBroadcast(this, 0, intent, flags))
    }

    private fun scheduleReconnect(delayMs: Long) {
        main.removeCallbacks(reconnect)
        main.postDelayed(reconnect, delayMs)
    }

    /**
     * Fica de olho na câmera enquanto ela não está conectada: quando o cabo volta ou a câmera
     * liga de novo, conecta sozinho (pedindo autorização uma vez, se o Android exigir).
     */
    private fun tryReconnect() {
        if (camera != null) return
        val device = findCamera()
        when {
            device == null -> scheduleReconnect(RETRY_MIN_MS)
            usb.hasPermission(device) -> open(device)
            askedPermissionFor != device.deviceName -> {
                requestPermission(device)
                scheduleReconnect(RETRY_MIN_MS)
            }
            else -> scheduleReconnect(RETRY_MIN_MS)
        }
    }

    /** Depois de uma falha, espera cada vez mais (até 20 s) para não ficar martelando a câmera. */
    private fun retryLater(): Long {
        val delay = retryDelay
        retryDelay = (retryDelay * 2).coerceAtMost(RETRY_MAX_MS)
        scheduleReconnect(delay)
        return delay
    }

    private fun open(device: UsbDevice) {
        if (camera != null) return
        main.removeCallbacks(reconnect)
        if (!requireLicense(quiet = true)) {
            setStatus("Assinatura vencida: a câmera não foi conectada. Toque em Assinatura para inserir uma chave.")
            return
        }
        val iface = ptpInterface(device)
        if (iface == null) {
            DiagLog.describe(device)
            DiagLog.add("nenhuma interface PTP")
            setStatus(
                if (device.vendorId == Cameras.VENDOR_SONY) "A câmera não está no modo PC Remoto. Mude a Conexão USB para \"PC Remoto\"; o app conecta sozinho."
                else "A câmera não aparece como câmera no USB. Na Nikon, escolha USB: MTP/PTP; na Canon, desligue o Wi-Fi da câmera. O app conecta sozinho.",
            )
            retryLater()
            return
        }
        val connection = usb.openDevice(device)
        if (connection == null) {
            setStatus("Não foi possível abrir a conexão USB. Tentando de novo…")
            retryLater()
            return
        }
        setStatus("Conectando a ${device.productName ?: "câmera"}…")
        camera = CameraSession(applicationContext, device, connection, iface, this) { shoot.target(it) }.also { it.start() }
        setLink(LINK_CONNECTING)
    }

    private fun findCamera(): UsbDevice? =
        usb.deviceList.values.firstOrNull { it.vendorId in Cameras.VENDORS && ptpInterface(it) != null }
            ?: usb.deviceList.values.firstOrNull { it.vendorId in Cameras.VENDORS }

    private fun ptpInterface(device: UsbDevice): UsbInterface? {
        val interfaces = (0 until device.interfaceCount).map { device.getInterface(it) }
        return interfaces.firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE }
            ?: interfaces.firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC && it.endpointCount >= 3 }
    }

    // ---- Avisos da câmera ----

    override fun onStatus(text: String) = setStatus(text)

    override fun onConnected(model: String) {
        retryDelay = RETRY_MIN_MS
        setLink(LINK_ON, model)
        setStatus("Conectada: $model. Fotografe na câmera: cada foto aparece aqui.")
        if (shoot.photos.isEmpty()) hint.text = "Pronto. Dispare na câmera para ver a primeira foto."
    }

    override fun onBattery(percent: Int) {
        if (cameraBattery == null) DiagLog.add("bateria da câmera: $percent%")
        cameraBattery = percent
        refreshAlerts()
    }

    override fun onShot(target: ShotTarget, data: ByteArray, original: Uri?) {
        // Média móvel do tamanho das fotos, para estimar quantas ainda cabem no tablet.
        photoBytes = (photoBytes * 3 + data.size) / 4
        refreshAlerts()
        val s = target.session
        // No modo RAW+JPEG chegam dois arquivos da mesma foto, com o mesmo número: fica um só, de preferência o JPEG.
        val twin = s.photos.lastOrNull { it.number == target.number }
        val photo = when {
            twin == null -> SessionPhoto(target.number, target.name).also {
                it.original = original
                s.photos += it
                if (s === shoot) addTile(it, atStart = true)
            }
            twin.isRaw && !PhotoStore.isRaw(target.name) -> twin.also {
                it.original?.let(it.extras::add)
                it.name = target.name
                it.original = original
            }
            else -> {
                original?.let(twin.extras::add)
                sessions.save(s)
                setStatus("${target.name} salva")
                return
            }
        }
        sessions.save(s)
        if (s !== shoot) return
        updateCounter()
        refreshGallery()
        develop(photo, data)
    }

    override fun onDisconnected(session: CameraSession, reason: String?) {
        if (session !== camera) return
        camera = null
        cameraBattery = null
        refreshAlerts()
        setLink(if (reason != null) LINK_ERROR else LINK_OFF)
        if (reason != null) {
            val delay = retryLater()
            setStatus("Desconectada: $reason. Tentando de novo em ${delay / 1000} s…")
        } else {
            setStatus("Câmera desconectada. Ligue o cabo de novo: o app conecta sozinho.")
            scheduleReconnect(RETRY_MIN_MS)
        }
    }

    // ---- Sessões ----

    private fun openSession(s: ShootSession) {
        shoot = s
        thumbCache.clear()
        tiles.clear()
        thumbs.removeAllViews()
        current = null
        currentOriginal = null
        currentShown = null
        viewer.setImage(null, 0, resetZoom = true)
        emptyState.visibility = View.VISIBLE
        hint.text = if (camera != null) "Pronto. Dispare na câmera para ver a primeira foto." else if (ftp?.running == true) "Pronto. Fotografe: as fotos chegam pelo Wi-Fi." else "Conecte a câmera pelo cabo USB ou pelo Wi-Fi"
        updateRatingBar()
        shareButton.isEnabled = false
        sessionButton.text = "${s.label}"
        for (p in s.photos) addTile(p, atStart = true)
        // Miniaturas pelo sistema, sem abrir cada foto inteira.
        val list = s.photos.toList()
        processor.execute {
            for (p in list.asReversed()) {
                val uri = p.edited ?: p.original ?: continue
                val thumb = PhotoStore.thumbnail(this, uri, Darkroom.THUMB_PX) ?: continue
                main.post { if (shoot === s) setThumb(p, thumb) }
            }
        }
        applyFilter()
        visiblePhotos().firstOrNull()?.let(::select)
    }

    private fun chooseSession() {
        val all = sessions.all().filter { it.id != shoot.id }
        val names = arrayOf("+ Nova sessão…", "${shoot.label} (aberta, ${shoot.photos.size} fotos)") +
            all.map { "${it.label} (${it.photos.size} fotos)" }
        AlertDialog.Builder(this)
            .setTitle("Sessão")
            .setItems(names) { _, which ->
                when (which) {
                    0 -> newSession()
                    1 -> Unit
                    else -> all[which - 2].let {
                        sessions.select(it)
                        openSession(it)
                        setStatus("Sessão \"${it.name}\" aberta.")
                    }
                }
            }
            .show()
    }

    private fun newSession() {
        val input = EditText(this).apply {
            hint = "Nome do cliente ou do ensaio"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine()
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Nova sessão")
            .setMessage("As fotos vão para uma pasta própria e ficam com o nome do cliente (ex.: Maria_001.jpg).")
            .setView(box)
            .setPositiveButton("Criar") { _, _ ->
                val s = sessions.create(input.text.toString())
                openSession(s)
                setStatus("Sessão \"${s.name}\" criada. Pasta: Imagens/${PhotoStore.FOLDER}/${s.folder}")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun saveSession() = sessions.save(shoot)

    // ---- Fotos ----

    private fun develop(photo: SessionPhoto, data: ByteArray) {
        val look = lookFor(photo)
        val s = shoot
        setStatus(if (look.preset != null) "Aplicando preset em ${photo.name}…" else "Abrindo ${photo.name}…")
        processor.execute {
            val needsJpeg = look.needsJpeg(photo.name)
            val result = Darkroom.develop(this, s.folder, photo.name, data, look, replacing = if (needsJpeg) photo.edited else null)
            if (result != null && needsJpeg) {
                photo.edited = result.edited
                photo.editedWith = look.signature
            }
            // Seleção automática na versão da tela (sem preset), antes de a foto ir para a Fotop.
            val measure = if (result != null && autoSelect && photo.sharpness < 0) {
                runCatching { PhotoCheck.measure(result.original, eyes) }.getOrNull()
            } else {
                null
            }
            main.post {
                if (result == null) {
                    setStatus("Não foi possível abrir ${photo.name}")
                    return@post
                }
                if (photo.deleted) {
                    result.edited?.let { uri -> processor.execute { PhotoStore.delete(this, uri) } }
                    return@post
                }
                photo.width = result.width
                photo.height = result.height
                val others = measure?.let { PhotoCheck.apply(photo, it, s.photos) }.orEmpty()
                sessions.save(s)
                if (shoot !== s) return@post
                setThumb(photo, result.thumb)
                show(photo, result.original, result.display, resetZoom = true)
                val why = PhotoCheck.describe(photo.issues)
                setStatus("${photo.name} pronta${if (look.preset != null) ", com preset" else ""}" + if (why.isEmpty()) "" else " · separada: ${why.joinToString(", ")}")
                updateMarks(photo)
                others.forEach { updateMarks(it); autoUpload(it) }
                autoUpload(photo)
            }
        }
    }

    private fun select(photo: SessionPhoto) {
        val uri = photo.original ?: return
        val look = lookFor(photo)
        val ticket = ++selecting
        processor.execute {
            if (ticket != selecting) return@execute // já pediram outra foto
            val result = Darkroom.preview(this, uri, look)
            main.post {
                if (result == null || ticket != selecting) return@post
                if (photo.width == 0) {
                    photo.width = result.width
                    photo.height = result.height
                }
                show(photo, result.original, result.display, resetZoom = true)
            }
        }
    }

    private fun show(photo: SessionPhoto, original: Bitmap, display: Bitmap, resetZoom: Boolean) {
        if (photo.deleted) return
        val changed = photo !== current
        if (changed) {
            closeEditor()
            closeCrop()
        }
        current = photo
        currentOriginal = original
        currentShown = display
        viewer.setImage(display, viewWidth(photo), resetZoom = resetZoom || changed)
        if (clientMode) followCurrentPhoto()
        if (changed) presetStrip.setPhoto(original)
        emptyState.visibility = View.GONE
        highlightTiles()
        shareButton.isEnabled = true
        updateRatingBar()
    }

    /**
     * Ao trocar de preset, intensidade, marca d'água ou ajuste, a foto da tela é refeita na hora.
     * [maxPx] menor deixa o arrastar dos sliders do editor fluido; a versão cheia vem logo depois.
     */
    private fun rerenderCurrent(maxPx: Int = Darkroom.DISPLAY_PX) {
        val original = currentOriginal ?: return
        val photo = current ?: return
        val base = look
        val ticket = latestRender.incrementAndGet()
        processor.execute {
            if (ticket != latestRender.get()) return@execute // já mudou de novo
            val display = lookFor(photo, base).apply(PhotoStore.scaled(original, maxPx))
            main.post {
                if (current === photo && ticket == latestRender.get()) {
                    currentShown = display
                    viewer.setImage(display, viewWidth(photo), resetZoom = false)
                }
            }
        }
    }

    /**
     * Arquivo para entregar: o JPEG com o visual atual (refeito se o preset ou a marca mudaram)
     * ou, sem nada a aplicar, o arquivo da câmera. Roda no [processor].
     */
    private fun prepare(photo: SessionPhoto, base: Look, s: ShootSession): Uri? {
        if (photo.deleted) return null
        val look = lookFor(photo, base)
        if (!look.needsJpeg(photo.name)) return photo.original?.takeIf { PhotoStore.canRead(this, it) }
        if (photo.edited != null && photo.editedWith == look.signature && PhotoStore.canRead(this, photo.edited)) return photo.edited
        val data = photo.original?.let { PhotoStore.readBytes(this, it) }
            ?: return listOf(photo.edited, photo.original).firstOrNull { PhotoStore.canRead(this, it) }
        val result = Darkroom.develop(this, s.folder, photo.name, data, look, replacing = photo.edited) ?: return photo.edited
        photo.edited = result.edited
        photo.editedWith = look.signature
        main.post {
            sessions.save(s)
            if (shoot === s) setThumb(photo, result.thumb)
        }
        return result.edited ?: photo.original
    }

    private fun share(list: List<SessionPhoto>) {
        if (list.isEmpty() || !requireLicense()) return
        val look = look
        val s = shoot
        setStatus("Preparando para compartilhar…")
        processor.execute {
            var failed = 0
            val uris = list.mapIndexedNotNull { i, photo ->
                if (list.size > 1) main.post { setStatus("Preparando ${i + 1} de ${list.size}…") }
                // Uma foto com problema (ou sem memória) não pode derrubar o app: compartilha as outras.
                try {
                    prepare(photo, look, s)
                } catch (e: Throwable) {
                    failed++
                    DiagLog.add("compartilhar: ${photo.name} falhou (${e.javaClass.simpleName}: ${e.message})")
                    System.gc()
                    listOf(photo.edited, photo.original).firstOrNull { PhotoStore.canRead(this, it) }
                }
            }
            val unreadable = list.count { !it.deleted } - uris.size
            if (unreadable > 0) DiagLog.add("compartilhar: $unreadable foto(s) sem permissão de leitura (salvas antes de reinstalar o app)")
            main.post {
                send(uris)
                if (unreadable > 0) {
                    Toast.makeText(
                        this,
                        "$unreadable foto(s) antiga(s) ficaram de fora: foram salvas antes de reinstalar o app e o Android não deixa mais o app abri-las. Elas continuam na Galeria.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                if (failed > 0) Toast.makeText(this, "$failed foto(s) foram com a versão anterior. Detalhes no Diagnóstico.", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ---- Impressão (Canon Selphy) ----

    /** Favoritas visíveis que ainda não foram impressas: a fila do ♥. */
    private fun favoritesToPrint() = visiblePhotos().filter { it.favorite && it.printed == 0 }.reversed()

    private fun updatePrintButtons() {
        if (!::printButton.isInitialized) return
        val queue = favoritesToPrint().size
        printButton.isEnabled = current != null
        printFavoritesButton.text = if (queue == 0) "Imprimir favoritas" else "Imprimir favoritas novas ($queue)"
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
    private fun printPhotos(list: List<SessionPhoto>) {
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
    private fun printPage(photo: SessionPhoto, look: Look, s: ShootSession, frame: PrintFrame.Snapshot, tag: PrintLayout.Tag?): Uri? {
        val uri = prepare(photo, look, s) ?: return null
        val data = PhotoStore.readBytes(this, uri) ?: return null
        val bitmap = PhotoStore.decodePreview(data, PRINT_SOURCE_PX) ?: return null
        val composed = PrintLayout.compose(bitmap, frame, tag)
        bitmap.recycle()
        val name = "${photo.base}_impressao_${System.currentTimeMillis() % 100_000}.jpg"
        return PhotoStore.saveJpeg(this, "${s.folder}/Impressas", name, composed).also { composed.recycle() }
    }

    // ---- Upload em tempo real (Fotop, Banlek) ----

    /** O visual da versão de venda: preset, edição e recorte, sem a marca d'água (o comprador recebe a foto limpa). */
    private fun saleLook(photo: SessionPhoto, base: Look = look): Look {
        val full = lookFor(photo, base)
        return Look(full.preset, null, "${presetSignature()}|${photo.edit.signature}", full.manual, full.shape)
    }

    private fun liveLine(target: LiveTarget): String {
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
        }
    }

    /** Recalcula os avisos; um aviso novo também aparece numa mensagem rápida. */
    private fun refreshAlerts() {
        if (!::alertBanner.isInitialized || isDestroyed) return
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

    private fun showAlerts() {
        if (alerts.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle("Avisos")
            .setMessage(alerts.joinToString("\n\n") { "${it.short}\n${it.detail}" })
            .setPositiveButton("OK", null)
            .show()
    }

    /** Só as plataformas em uso (ligadas ou com fotos na pasta); null se nenhuma. */
    private fun liveSummary(): String? = LiveTarget.values()
        .filter { t -> live.getValue(t).auto || shoot.photos.any { live.getValue(t).copy(it) != null } }
        .joinToString("\n") { liveLine(it) }.ifEmpty { null }

    /** Contadores embaixo dos cards: aparecem só quando há algo acontecendo. */
    private fun showOnly(view: TextView, text: String?) {
        view.text = text ?: ""
        view.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    /** Escolher a plataforma do upload em tempo real. */
    private fun chooseLive() {
        val targets = LiveTarget.values()
        AlertDialog.Builder(this)
            .setTitle("Upload em tempo real")
            .setItems(targets.map { liveLine(it) }.toTypedArray()) { _, i -> editLive(targets[i]) }
            .setNegativeButton("Fechar", null)
            .show()
    }

    /** Envio na hora: a foto entra (ou sai) da pasta de cada plataforma ligada, conforme as regras dela. */
    private fun autoUpload(photo: SessionPhoto) {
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

    private fun removeLive(target: LiveTarget, photo: SessionPhoto) {
        val copy = photo.uploads.remove(target.id) ?: return
        processor.execute { PhotoStore.delete(this, copy.uri) }
        sessions.save(shoot)
        updatePrintButtons()
    }

    /**
     * Gera (ou refaz, se o visual mudou) a cópia para a plataforma: 3000 px no lado maior, JPEG,
     * nome único sem acento, na pasta ao vivo dela. Roda no [processor].
     */
    private fun exportLive(target: LiveTarget, list: List<SessionPhoto>, announce: Boolean) {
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
                    val (w, h) = FotopExport.targetSize(edited.width, edited.height)
                    val out = if (w == edited.width && h == edited.height) edited else Bitmap.createScaledBitmap(edited, w, h, true).also { edited.recycle() }
                    // A cópia antiga sai (na pasta ao vivo, o nome igual substitui a foto na plataforma).
                    old?.let { PhotoStore.delete(this, it.uri) }
                    val uri = PhotoStore.saveJpeg(this, target.folder, FotopExport.fileName(s.name, s.created, photo.number), out, FotopExport.QUALITY)
                    out.recycle()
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
                        if (failed == 0) "${target.title}: $done foto(s) na pasta ${target.path}."
                        else "${target.title}: $done na pasta, $failed com problema (veja o Diagnóstico).",
                    )
                }
            }
        }
    }

    /** Os jeitos de mostrar as fotos ao cliente, num lugar só. */
    private fun chooseShow() {
        val on = server?.running == true
        val options = listOf(
            "Passar sozinho no tablet (exibição em tela cheia)" to { choosePresentation() },
            "O cliente navega no tablet (modo cliente)" to { setClientMode(true) },
            "No celular do cliente (QR Code da galeria)${if (on) " · no ar" else ""}" to { showQr() },
            "Na TV ou no notebook (slideshow)${if (on) " · no ar" else ""}" to { showSlideshow() },
        )
        AlertDialog.Builder(this)
            .setTitle("Mostrar ao cliente")
            .setItems(options.map { it.first }.toTypedArray()) { _, i -> options[i].second() }
            .setNegativeButton("Fechar", null)
            .show()
    }

    /** A sua marca em cada saída: fotos, galeria do cliente e impressão. */
    private var watermarkLabel = "marca d'água desligada"

    private fun chooseBrand() {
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

    // ---- Modo evento ----

    private var eventMode: Boolean
        get() = prefs().getBoolean(KEY_EVENT_MODE, false)
        set(value) = prefs().edit().putBoolean(KEY_EVENT_MODE, value).apply()

    /** O que o Modo evento liga (fica lembrado para a próxima vez). */
    private fun eventWants(item: String) = prefs().getBoolean("$KEY_EVENT_MODE.$item", item == "select" || item == "gallery")

    private fun updateEventButton() {
        if (!::eventButton.isInitialized) return
        val on = eventMode
        val parts = buildList {
            if (autoSelect) add("seleção")
            LiveTarget.values().filter { live.getValue(it).auto }.forEach { add(it.title) }
            if (server?.running == true) add("galeria")
        }
        eventButton.text = if (on) "Ligado: ${parts.joinToString(", ").ifEmpty { "nada marcado" }}" else "Desligado · tocar para ligar"
        eventButton.setTextColor(if (on) Palette.GOLD else Palette.TEXT)
    }

    /** Um interruptor para o evento: seleção automática, upload na hora e galeria por QR de uma vez. */
    private fun chooseEventMode() {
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

    private fun switchEventMode(on: Boolean) {
        eventMode = on
        if (on) {
            if (eventWants("select")) autoSelect = true
            for (target in LiveTarget.values()) {
                val settings = live.getValue(target)
                settings.auto = eventWants(target.id)
                if (settings.auto) shoot.photos.filter { settings.wants(it) }.takeIf { it.isNotEmpty() }?.let { exportLive(target, it, announce = false) }
            }
            if (eventWants("gallery")) startServer()
            setStatus("Modo evento ligado.")
        } else {
            LiveTarget.values().forEach { live.getValue(it).auto = false }
            server?.stop()
            server = null
            updateQrButton()
            setStatus("Modo evento desligado. A seleção automática continua como estava.")
        }
        updatePrintButtons()
        updateEventButton()
    }

    /** Dicas de gestos: uma vez só, no primeiro uso. */
    private fun showTipsOnce() {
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
    private fun editLive(target: LiveTarget) {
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
            addView(ui.text("Quais fotos", 13f, Palette.TEXT, bold = true))
            addView(group)
            addView(skip)
            addView(ui.text("Como funciona", 13f, Palette.TEXT, bold = true), ui.wrap(14))
            liveSteps(target).forEachIndexed { i, step -> addView(ui.text("${i + 1}.  $step", 13f, Palette.TEXT2), ui.wrap(6)) }
            addView(label(
                "As fotos vão em JPEG de 3000 px no lado maior, com o seu preset, edições e recorte, sem a sua marca d'água, e com nomes únicos " +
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
            .setNeutralButton("Abrir o app da ${target.title}") { _, _ -> openLiveApp(target) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun liveSteps(target: LiveTarget): List<String> = when (target) {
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
    }

    private fun openLiveApp(target: LiveTarget) {
        val intent = target.launchIntent(this)
        if (intent != null) {
            runCatching { startActivity(intent) }
            return
        }
        Toast.makeText(this, "App da ${target.title} não encontrado no tablet. Abrindo a loja.", Toast.LENGTH_LONG).show()
        runCatching { startActivity(target.storeIntent()) }.onFailure { runCatching { startActivity(target.siteIntent()) } }
    }

    /** Depois que a plataforma terminou de subir o evento: a pasta fica limpa para o próximo. */
    private fun confirmEmptyLive(target: LiveTarget) {
        AlertDialog.Builder(this)
            .setTitle("Esvaziar a pasta da ${target.title}?")
            .setMessage(
                "Faça isso só depois que o app da ${target.title} terminar de subir as fotos deste evento. " +
                    "Saem só as cópias da pasta ${target.path}; as fotos da sessão e o que já está na ${target.title} ficam.",
            )
            .setPositiveButton("Esvaziar") { _, _ ->
                val settings = live.getValue(target)
                settings.round = settings.round + 1
                processor.execute {
                    val gone = PhotoStore.emptyFolder(this, target.folder)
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

    // ---- Vendas ----

    private fun salesSummary(): String {
        val count = sales.soldCount(shoot.id)
        val auto = if (sales.autoPrint) " · ♥ imprime sozinho" else ""
        return (if (count == 0) "Nenhuma venda nesta sessão" else "Vendido nesta sessão: ${SalesSettings.money(sales.soldCents(shoot.id))} ($count)") + auto
    }

    /** Escolher o que cobrar: os preços dos ajustes ou outro valor. */
    private fun showCharge() {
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

    private fun askAmount() {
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
    private fun showPix(label: String, cents: Long) {
        val payload = Pix.payload(sales.pixKey, sales.pixName, sales.pixCity, cents)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
            addView(ui.text(SalesSettings.money(cents), 40f, Palette.GOLD, bold = true).apply { gravity = Gravity.CENTER })
            addView(ui.text(label, 15f, Palette.TEXT2).apply { gravity = Gravity.CENTER }, ui.wrap(6))
            addView(ImageView(this@MainActivity).apply {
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
    private fun editSales() {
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
    private fun editPrintFrame() {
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
            addView(Button(this@MainActivity).apply {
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
            if (arts.isNotEmpty()) addView(Button(this@MainActivity).apply {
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
    private fun samplePhoto(): Bitmap {
        val b = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        c.drawPaint(android.graphics.Paint().apply {
            shader = android.graphics.LinearGradient(0f, 0f, 0f, 600f, intArrayOf(0xFF22305A.toInt(), 0xFFE07A4F.toInt(), 0xFFF3C27A.toInt()), null, android.graphics.Shader.TileMode.CLAMP)
        })
        return b
    }

    private fun send(uris: List<Uri>, title: String = "Compartilhar") {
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

    // ---- Editor ----

    /** O visual de uma foto: o geral (preset e marca d'água) mais os ajustes feitos nela no editor. */
    private fun lookFor(photo: SessionPhoto, base: Look = look): Look {
        val edit = photo.edit
        if (edit.isEmpty) return base
        if (manualLooks.size > 48) manualLooks.clear()
        val tones = edit.tonesOnly()
        val manual = if (tones.isEmpty) null else manualLooks.getOrPut(tones.signature) { PresetLook(tones.toPreset(), 1f) }
        return Look(base.preset, base.stamp, "${base.signature}|${edit.signature}", manual, edit.takeIf { it.hasGeometry })
    }

    /**
     * Largura da foto inteira para o zoom. Girada ou recortada, o zoom fica só na imagem da tela
     * (0 desliga os trechos em resolução cheia, que vêm da foto original).
     */
    private fun viewWidth(photo: SessionPhoto) = if (photo.edit.hasGeometry) 0 else photo.width

    private fun toggleEditor() = if (editor != null) closeEditor() else openEditor()

    /** Sliders de luz e cor ao lado da foto; a foto da tela acompanha cada mudança. */
    private fun openEditor() {
        val photo = current ?: return
        if (clientMode || !requireLicense()) return
        closeEditor()
        editStart = photo.edit.signature
        val values = HashMap(photo.edit.values)
        fun changed() {
            photo.edit = PhotoEdit(values)
            updateMarks(photo)
            rerenderCurrent(EDIT_PREVIEW_PX)
            main.removeCallbacks(fullRender)
            main.postDelayed(fullRender, 400)
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        column.addView(ui.text("Editar foto", 16f, Color.WHITE, bold = true))
        column.addView(ui.text("Vai por cima do preset. Toque no número para zerar e segure a foto para ver o original.", 12f, Palette.TEXT2), ui.wrap(4))
        column.addView(ui.row(R.drawable.ic_crop, "Recortar e girar") { openCrop() }, ui.matchWidth(48, 10))
        for (s in PhotoEdit.SLIDERS) {
            val value = ui.text(s.format(values[s.key] ?: 0), 13f, Color.WHITE).apply {
                gravity = Gravity.END
                setPadding(dp(12), dp(4), 0, dp(4))
            }
            column.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text(s.label, 13f, Palette.TEXT2), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(value)
            }, ui.wrap(8))
            var ready = false
            val bar = slider(s.min, s.max, values[s.key] ?: 0) { v ->
                value.text = s.format(v)
                if (ready && (values[s.key] ?: 0) != v) {
                    values[s.key] = v
                    changed()
                }
            }
            ready = true
            value.setOnClickListener { bar.progress = -s.min }
            column.addView(bar)
        }

        fun action(text: String, onClick: () -> Unit) = ui.text(text, 13f, Palette.GOLD, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(12), dp(4), dp(12))
            background = ui.ripple(null, 8)
            setOnClickListener { onClick() }
        }
        column.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(action("Zerar") { setEdit(photo, photo.edit.geometryOnly()) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(action("Copiar") {
                copiedEdit = PhotoEdit(values).tonesOnly()
                Toast.makeText(this@MainActivity, "Luz e cor copiadas (o recorte não vai junto). Abra outra foto e toque em Colar.", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(action("Colar") {
                copiedEdit?.let { setEdit(photo, withTones(photo, it)) }
                    ?: Toast.makeText(this@MainActivity, "Copie os ajustes de uma foto primeiro.", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(action("Em todas") { editAll(PhotoEdit(values).tonesOnly()) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }, ui.wrap(8))
        column.addView(ui.primary(null, "Pronto") { closeEditor() }, ui.matchWidth(48, 6))

        val panel = ScrollView(this).apply {
            background = ui.rounded(0xF01B1B21.toInt(), 16, 0x26FFFFFF)
            isVerticalScrollBarEnabled = false
            addView(column)
        }
        val width = if (stage.width > 0) minOf(dp(320), stage.width * 9 / 10) else dp(320)
        stage.addView(panel, FrameLayout.LayoutParams(width, MATCH_PARENT, Gravity.END).apply {
            setMargins(0, dp(76), dp(12), dp(112))
        })
        editor = panel
    }

    /** Fecha o editor; se algo mudou, salva e refaz a foto em tamanho cheio e a miniatura. */
    private fun closeEditor() {
        val panel = editor ?: return
        editor = null
        stage.removeView(panel)
        main.removeCallbacks(fullRender)
        val photo = current ?: return
        if (photo.edit.signature == editStart) return
        rerenderCurrent()
        refreshThumb(photo)
        saveSession()
        autoUpload(photo)
    }

    /** Troca os ajustes de uma vez (zerar, colar) e reabre o editor com os sliders no lugar. */
    private fun setEdit(photo: SessionPhoto, edit: PhotoEdit) {
        val start = editStart
        photo.edit = edit
        updateMarks(photo)
        closeEditor()
        openEditor()
        editStart = start
        rerenderCurrent()
    }

    /** A luz e a cor de [tones] com o recorte que a foto já tinha. */
    private fun withTones(photo: SessionPhoto, tones: PhotoEdit) = PhotoEdit(photo.edit.geometryOnly().values + tones.values)

    private fun editAll(edit: PhotoEdit) {
        val list = visiblePhotos()
        AlertDialog.Builder(this)
            .setTitle("Usar em todas?")
            .setMessage("A luz e a cor desta foto vão para as ${list.size} fotos do filtro \"${FILTERS[filter]}\". Os ajustes de luz e cor que elas já tinham são trocados; o recorte de cada uma continua.")
            .setPositiveButton("Usar em todas") { _, _ ->
                for (p in list) {
                    p.edit = withTones(p, edit)
                    updateMarks(p)
                    if (p !== current) refreshThumb(p)
                }
                saveSession()
                setStatus("Ajustes aplicados em ${list.size} fotos.")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /**
     * Tela de recorte por cima da foto: girar 90°, endireitar, proporção e a moldura para arrastar.
     * A prévia sai da imagem da tela com cor e luz, sem o recorte, para dar para aumentar de novo.
     */
    private fun openCrop() {
        val photo = current ?: return
        val original = currentOriginal ?: return
        if (clientMode || !requireLicense()) return
        closeEditor()
        closeCrop()
        var quarters = photo.edit.quarters
        var straighten = photo.edit.straighten
        val view = CropView(this).apply { crop = photo.edit.crop }
        val base = look
        val renders = AtomicInteger()
        var toned: Bitmap? = null
        fun render() {
            val ticket = renders.incrementAndGet()
            val q = quarters
            val st = straighten
            processor.execute {
                if (ticket != renders.get()) return@execute
                val source = toned ?: lookFor(photo, base).tones(PhotoStore.scaled(original, CROP_PREVIEW_PX)).also { toned = it }
                val shaped = PhotoEdit.NONE.withGeometry(q, st, RectF(0f, 0f, 1f, 1f)).shape(source, cropped = false)
                main.post { if (ticket == renders.get() && cropper != null) view.setImage(shaped) }
            }
        }

        val angleLabel = ui.text("", 13f, Color.WHITE)
        fun showAngle() {
            angleLabel.text = String.format(java.util.Locale("pt", "BR"), "%+.1f°", straighten / 10f)
        }
        showAngle()
        var ready = false
        val angleBar = slider(-PhotoEdit.MAX_STRAIGHTEN, PhotoEdit.MAX_STRAIGHTEN, straighten) { v ->
            if (ready && v != straighten) {
                straighten = v
                showAngle()
                render()
            }
        }
        ready = true
        angleLabel.setPadding(dp(12), dp(4), 0, dp(4))
        angleLabel.setOnClickListener { angleBar.progress = PhotoEdit.MAX_STRAIGHTEN }

        val aspects = linkedMapOf<String, () -> Float?>(
            "Livre" to { null },
            "Original" to { view.imageAspect },
            "1:1" to { 1f },
            "4:5" to { 4f / 5f },
            "3:2" to { if (view.imageAspect >= 1f) 3f / 2f else 2f / 3f },
            "16:9" to { if (view.imageAspect >= 1f) 16f / 9f else 9f / 16f },
        )
        var aspectName = "Livre"
        val chips = ArrayList<TextView>()
        fun chip(text: String, onClick: () -> Unit) = ui.text(text, 13f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = ui.rounded(0x26FFFFFF, 18)
            setOnClickListener { onClick() }
        }
        fun paintChips() = chips.forEach {
            val on = it.text == aspectName
            it.setTextColor(if (on) 0xFF1A1307.toInt() else Color.WHITE)
            it.background = ui.rounded(if (on) Palette.GOLD else 0x26FFFFFF, 18)
        }
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipRow.addView(chip("⟳ Girar 90°") {
            quarters = (quarters + 1) % 4
            aspectName = "Livre"
            paintChips()
            view.aspect = null
            view.crop = RectF(0f, 0f, 1f, 1f)
            render()
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(16) })
        for ((name, ratio) in aspects) {
            chips += chip(name) {
                aspectName = name
                paintChips()
                view.aspect = ratio()
            }.also { chipRow.addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) }) }
        }
        paintChips()

        fun button(text: String, primary: Boolean, onClick: () -> Unit): View =
            if (primary) ui.primary(null, text, onClick) else ui.text(text, 14f, Color.WHITE, bold = true).apply {
                gravity = Gravity.CENTER
                background = ui.rounded(Palette.ROW, 12, Palette.STROKE)
                setOnClickListener { onClick() }
            }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.PANEL)
            setPadding(dp(16), dp(10), dp(16), dp(14))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text("Endireitar", 13f, Palette.TEXT2), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(angleLabel)
            })
            addView(angleBar)
            addView(HorizontalScrollView(this@MainActivity).apply {
                isHorizontalScrollBarEnabled = false
                addView(chipRow)
            }, ui.wrap(6))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(button("Desfazer recorte", false) {
                    quarters = 0
                    straighten = 0
                    angleBar.progress = PhotoEdit.MAX_STRAIGHTEN
                    aspectName = "Livre"
                    paintChips()
                    view.aspect = null
                    view.crop = RectF(0f, 0f, 1f, 1f)
                    render()
                }, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(button("Cancelar", false) { closeCrop() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
                addView(button("Aplicar", true) {
                    val edit = photo.edit.withGeometry(quarters, straighten, view.crop)
                    closeCrop()
                    if (edit.signature == photo.edit.signature) return@button
                    photo.edit = edit
                    updateMarks(photo)
                    rerenderCurrent()
                    refreshThumb(photo)
                    saveSession()
                    autoUpload(photo)
                }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
            }, ui.wrap(10))
        }
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            isClickable = true
            addView(view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(controls)
        }
        stage.addView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        cropper = overlay
        render()
    }

    private fun closeCrop() {
        val overlay = cropper ?: return
        cropper = null
        stage.removeView(overlay)
    }

    /** Miniatura da faixa refeita com o visual atual da foto (depois de editar). */
    private fun refreshThumb(photo: SessionPhoto) {
        val uri = photo.original ?: return
        val base = look
        processor.execute {
            if (photo.deleted) return@execute
            val thumb = PhotoStore.thumbnail(this, uri, Darkroom.THUMB_PX) ?: return@execute
            val shown = runCatching { lookFor(photo, base).apply(thumb) }.getOrNull() ?: return@execute
            main.post { setThumb(photo, shown) }
        }
    }

    // ---- Zoom ----

    override fun onDetailNeeded(rect: RectF, widthPx: Int, token: Int) {
        val photo = current ?: return
        val uri = photo.original ?: return
        if (photo.edit.hasGeometry) return
        val look = lookFor(photo)
        val ticket = latestDetail.incrementAndGet()
        detailer.execute {
            if (ticket != latestDetail.get()) return@execute
            if (regionFor !== photo) {
                region?.close()
                region = PhotoStore.readBytes(this, uri)?.let(PhotoStore::region)
                regionFor = photo
            }
            val bitmap = region?.let { runCatching { Darkroom.detail(it, rect, widthPx, look) }.getOrNull() } ?: return@execute
            main.post { if (current === photo) viewer.setDetail(bitmap, rect, token) }
        }
    }

    override fun onHold(holding: Boolean) {
        val original = currentOriginal ?: return
        val photo = current ?: return
        if (!lookFor(photo).changesPhoto) return
        viewer.swapImage(if (holding) original else currentShown)
        badge.visibility = if (holding) View.VISIBLE else View.GONE
    }

    override fun onSwipe(direction: Int) {
        val list = visiblePhotos()
        if (list.isEmpty()) return
        val index = list.indexOf(current)
        val next = list.getOrNull(if (index < 0) 0 else index + direction) ?: return
        select(next)
        tiles[next]?.frame?.let { strip.smoothScrollTo((it.left - strip.width / 2 + it.width / 2).coerceAtLeast(0), 0) }
    }

    // ---- Estrelas, favoritas e filtro ----

    /** As escondidas só aparecem no filtro "Escondidas". */
    private fun matches(p: SessionPhoto) = when (filter) {
        FILTER_HIDDEN -> p.hidden
        1 -> !p.hidden && p.favorite
        2 -> !p.hidden && p.rating >= 3
        3 -> !p.hidden && p.rating >= 5
        FILTER_GOOD -> !p.hidden && !p.rejected
        FILTER_REJECTED -> !p.hidden && p.rejected
        else -> !p.hidden
    }

    /** Fotos do filtro, na ordem das miniaturas (a mais nova primeiro). */
    private fun visiblePhotos() = shoot.photos.asReversed().filter(::matches)

    private fun rate(stars: Int) {
        val photo = current ?: return
        photo.rating = if (photo.rating == stars) 0 else stars
        ratingChanged(photo)
    }

    private fun toggleFavorite() {
        val photo = current ?: return
        photo.favorite = !photo.favorite
        ratingChanged(photo)
        // Impressão automática: marcou ♥, já vai para a impressora (uma vez por foto).
        if (photo.favorite && sales.autoPrint && photo.printed == 0) printPhotos(listOf(photo))
    }

    private fun toggleHidden(photo: SessionPhoto? = current) {
        photo ?: return
        val before = visiblePhotos()
        photo.hidden = !photo.hidden
        ratingChanged(photo)
        if (photo.hidden) {
            Toast.makeText(this, "${photo.name} escondida. Para ver de novo: Mostrar → Escondidas.", Toast.LENGTH_SHORT).show()
        }
        if (photo === current && !matches(photo)) showNeighbor(photo, before)
    }

    private fun confirmDelete(photo: SessionPhoto? = current) {
        photo ?: return
        val files = 1 + (if (photo.edited != null) 1 else 0) + photo.extras.size
        AlertDialog.Builder(this)
            .setTitle("Apagar ${photo.name}?")
            .setMessage(
                "Apaga do tablet o arquivo da câmera e a versão com preset ($files ${if (files == 1) "arquivo" else "arquivos"}). " +
                    "A cópia no cartão da câmera não é apagada. Não dá para desfazer.",
            )
            .setPositiveButton("Apagar") { _, _ -> delete(photo) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun delete(photo: SessionPhoto) {
        if (current === photo) {
            closeEditor()
            closeCrop()
        }
        val s = shoot
        val before = visiblePhotos()
        photo.deleted = true
        s.photos.remove(photo)
        tiles.remove(photo)?.let { thumbs.removeView(it.frame) }
        saveSession()
        thumbCache.clear()
        updateCounter()
        refreshGallery()
        if (current === photo) showNeighbor(photo, before)
        // No processador: espera o que já estava sendo feito com a foto (preset, compartilhar) terminar antes.
        processor.execute {
            val uris = listOfNotNull(photo.original, photo.edited) + photo.uploads.values.map { it.uri } + photo.extras
            val failed = uris.count { !PhotoStore.delete(this, it) }
            main.post {
                setStatus(
                    if (failed == 0) "${photo.name} apagada."
                    else "${photo.name} saiu da sessão, mas $failed arquivo(s) não puderam ser apagados (o app foi reinstalado?). Apague pela Galeria.",
                )
            }
        }
    }

    /** Depois de esconder ou apagar: mostra a próxima foto do filtro (ou a anterior, se era a última). */
    private fun showNeighbor(photo: SessionPhoto, before: List<SessionPhoto>) {
        val after = visiblePhotos().toSet()
        val i = before.indexOf(photo)
        val next = before.drop(i + 1).firstOrNull { it in after } ?: before.take(maxOf(i, 0)).lastOrNull { it in after }
        if (next != null) {
            select(next)
            return
        }
        selecting++
        current = null
        currentOriginal = null
        currentShown = null
        viewer.setImage(null, 0, resetZoom = true)
        hint.text = "Nenhuma foto neste filtro."
        emptyState.visibility = View.VISIBLE
        shareButton.isEnabled = false
        updateRatingBar()
    }

    private fun ratingChanged(photo: SessionPhoto) {
        saveSession()
        autoUpload(photo)
        updateRatingBar()
        updateMarks(photo)
        applyFilter()
    }

    private fun updateRatingBar() {
        updatePhotoButtons()
        val photo = current
        updatePhotoInfo()
        if (photo == null) return
        heart.setImageResource(if (photo.favorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
        heart.imageTintList = ColorStateList.valueOf(if (photo.favorite) Palette.PINK else Color.WHITE)
        stars.forEachIndexed { i, star ->
            star.setImageResource(if (i < photo.rating) R.drawable.ic_star else R.drawable.ic_star_border)
            star.imageTintList = ColorStateList.valueOf(if (i < photo.rating) Palette.GOLD else Color.WHITE)
        }
    }

    /** Botões do painel para a foto da tela; ficam desligados sem foto. */
    private fun updatePhotoButtons() {
        val photo = current
        editPanelButton.isEnabled = photo != null
        cropPanelButton.isEnabled = photo != null
        updatePrintButtons()
    }

    /** "⋯" da barra da foto: o que se usa menos (recortar, esconder, apagar). */
    private fun photoMore(anchor: View) {
        val photo = current ?: return
        android.widget.PopupMenu(this, anchor).apply {
            menu.add(0, 4, 0, "Imprimir")
            menu.add(0, 1, 0, "Recortar e girar")
            menu.add(0, 2, 1, if (photo.hidden) "Mostrar de novo" else "Esconder")
            menu.add(0, 3, 2, "Apagar…")
            if (photo.rejected) menu.add(0, 5, 3, "É boa: tirar da seleção (${PhotoCheck.short(photo.issues)})")
            setOnMenuItemClickListener {
                when (it.itemId) {
                    5 -> markGood(photo)
                    4 -> printPhotos(listOf(photo))
                    1 -> openCrop()
                    2 -> toggleHidden(photo)
                    else -> confirmDelete(photo)
                }
                true
            }
        }.show()
    }

    /** Segurar uma miniatura: esconder ou apagar sem precisar abrir a foto. */
    private fun photoMenu(photo: SessionPhoto) {
        val items = listOfNotNull(
            if (photo.hidden) "👁  Mostrar de novo" else "⊘  Esconder",
            "🗑  Apagar…",
            if (photo.rejected) "✓  É boa: tirar da seleção (${PhotoCheck.short(photo.issues)})" else null,
        )
        AlertDialog.Builder(this)
            .setTitle(listOf(photo.name, PhotoCheck.describe(photo.issues).joinToString(", ")).filter { it.isNotEmpty() }.joinToString(" · "))
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    0 -> toggleHidden(photo)
                    1 -> confirmDelete(photo)
                    else -> markGood(photo)
                }
            }
            .show()
    }

    /** O fotógrafo discorda da seleção: a foto volta para as boas e não é mais marcada. */
    private fun markGood(photo: SessionPhoto) {
        photo.keep = true
        photo.issues = 0
        saveSession()
        updateMarks(photo)
        autoUpload(photo)
        if (photo === current) applyFilter()
        setStatus("${photo.name} marcada como boa.")
    }

    /** Analisa as fotos da sessão que ainda não passaram pela seleção (de antes, ou importadas). */
    private fun analyzeSession() {
        if (analyzing) return
        val s = shoot
        val pending = s.photos.filter { it.sharpness < 0 && !it.deleted && it.original != null }
        if (pending.isEmpty()) {
            val n = s.photos.count { it.rejected }
            Toast.makeText(this, "Todas já foram analisadas. $n separada(s).", Toast.LENGTH_LONG).show()
            return
        }
        analyzing = true
        pending.forEachIndexed { i, photo ->
            analyzer.execute {
                val data = photo.original?.let { PhotoStore.readBytes(this, it) }
                val bitmap = data?.let { PhotoStore.decodePreview(it, 1280) }
                val measure = bitmap?.let { runCatching { PhotoCheck.measure(it, eyes) }.getOrNull() }
                main.post {
                    if (measure != null && !photo.deleted) {
                        PhotoCheck.apply(photo, measure, s.photos).forEach { updateMarks(it); autoUpload(it) }
                        updateMarks(photo)
                        autoUpload(photo)
                    }
                    setStatus("Seleção automática: ${i + 1} de ${pending.size}…")
                    if (i == pending.size - 1) {
                        analyzing = false
                        sessions.save(s)
                        applyFilter()
                        setStatus("Seleção automática pronta: ${s.photos.count { it.rejected }} separada(s) de ${s.photos.size}.")
                    }
                }
            }
        }
    }

    private fun updateMarks(photo: SessionPhoto) {
        val marks = tiles[photo]?.marks ?: return
        val text = listOfNotNull(
            if (photo.hidden) "⊘" else null,
            if (photo.favorite) "♥" else null,
            if (photo.rating > 0) "${photo.rating}★" else null,
            if (!photo.edit.isEmpty) "✎" else null,
            if (photo.printed > 0) "🖨" else null,
            PhotoCheck.short(photo.issues),
        ).joinToString(" ")
        marks.text = text
        marks.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        // Separadas pela seleção ficam apagadinhas na fileira.
        tiles[photo]?.image?.alpha = if (photo.rejected) 0.4f else 1f
    }

    private fun chooseFilter() {
        AlertDialog.Builder(this)
            .setTitle("Mostrar")
            .setSingleChoiceItems(FILTERS, filter) { dialog, which ->
                filter = which
                prefs().edit().putInt(KEY_FILTER, which).apply()
                applyFilter()
                dialog.dismiss()
            }
            .setNeutralButton("Analisar a sessão") { _, _ -> analyzeSession() }
            .show()
    }

    private fun applyFilter() {
        for ((p, tile) in tiles) tile.frame.visibility = if (matches(p)) View.VISIBLE else View.GONE
        filterButton.text = "Mostrar: ${FILTERS[filter]}"
        updateCounter()
        refreshGallery()
    }

    // ---- Galeria do cliente (QR code) ----

    private fun refreshGallery() {
        galleryPhotos = visiblePhotos()
        slidePhotos = shoot.photos.filter { !it.hidden && (slideMode == 1 || it.favorite) && !(showOnlyGood && it.rejected) }
    }

    override val galleryTitle: String get() = shoot.name

    override fun items(): List<Pair<Int, String>> = galleryPhotos.map { it.number to it.name }

    /** Prepara no [processor] (o mesmo que revela as fotos) e espera; roda numa thread do servidor. */
    private fun sharedPhoto(number: Int) = galleryPhotos.firstOrNull { it.number == number } ?: slidePhotos.firstOrNull { it.number == number }

    private fun preparedUri(number: Int): Uri? {
        val photo = sharedPhoto(number) ?: return null
        val look = look
        val s = shoot
        return runCatching { processor.submit<Uri?> { prepare(photo, look, s) }.get(2, TimeUnit.MINUTES) }.getOrNull()
    }

    override fun photo(number: Int): ByteArray? = preparedUri(number)?.let { PhotoStore.readBytes(this, it) }

    override fun thumbnail(number: Int): ByteArray? {
        val key = "$number|${look.signature}|${sharedPhoto(number)?.edit?.signature}"
        thumbCache[key]?.let { return it }
        val uri = preparedUri(number) ?: return null
        val bitmap = PhotoStore.thumbnail(this, uri, GALLERY_THUMB_PX) ?: return null
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
        thumbCache[key] = bytes
        return bytes
    }

    private fun showQr() {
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

    private fun updateQrButton() {
        val on = server?.running == true
        showCounter.text = if (on) "Galeria do cliente e slideshow no ar" else ""
        showCounter.visibility = if (on) View.VISIBLE else View.GONE
        updateEventButton()
    }

    // ---- Slideshow, marca e moldura ----

    override val brand: GalleryServer.Brand
        get() = GalleryServer.Brand(brandSettings.studio, brandSettings.instagram, brandSettings.whatsapp, brandSettings.useLogo && watermark.hasLogo)

    override fun slideshowItems(): List<Int> = slidePhotos.map { it.number }

    override fun screen(number: Int): ByteArray? {
        val key = "s$number|${look.signature}|${sharedPhoto(number)?.edit?.signature}"
        thumbCache[key]?.let { return it }
        val uri = preparedUri(number) ?: return null
        val data = PhotoStore.readBytes(this, uri) ?: return null
        val bitmap = PhotoStore.decodePreview(data, SCREEN_PX) ?: return null
        val bytes = ByteArrayOutputStream().also { PhotoStore.scaled(bitmap, SCREEN_PX).compress(Bitmap.CompressFormat.JPEG, 86, it) }.toByteArray()
        thumbCache[key] = bytes
        return bytes
    }

    override fun logo(): ByteArray? = if (brandSettings.useLogo) logoCache ?: watermark.logoPng().also { logoCache = it } else null

    /** O servidor local, ligado na primeira vez que a galeria ou o slideshow são abertos. */
    private fun startServer(): GalleryServer? {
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

    private fun qrImage(text: String) = ImageView(this).apply {
        setImageBitmap(QrCode.encode(text).toBitmap(12))
        scaleType = ImageView.ScaleType.FIT_CENTER
    }

    // ---- Exibição em tela cheia no tablet ----

    override fun presentationPhotos(): List<SessionPhoto> = shoot.photos.filter { !it.hidden && (slideMode == 1 || it.favorite) && !(showOnlyGood && it.rejected) }

    override fun renderForPresentation(photo: SessionPhoto, done: (Bitmap?) -> Unit) {
        val uri = photo.original ?: return done(null)
        val look = lookFor(photo)
        processor.execute {
            val result = runCatching { Darkroom.preview(this, uri, look) }.getOrNull()
            main.post { done(result?.display) }
        }
    }

    override fun onPresentationPhoto(bitmap: Bitmap) {
        if (autoRotate) PhotoOrientation.follow(this, bitmap.width, bitmap.height)
    }

    /** Nos modos de mostrar fotos, a tela gira conforme a foto (vertical em pé, horizontal deitada). */
    private var autoRotate: Boolean
        get() = prefs().getBoolean(KEY_AUTO_ROTATE, true)
        set(value) = prefs().edit().putBoolean(KEY_AUTO_ROTATE, value).apply()

    /** Gira para a foto da tela no modo cliente; fora dos modos de mostrar, a tela volta a ser livre. */
    private fun followCurrentPhoto() {
        val shown = currentShown
        if ((clientMode || presentation != null) && autoRotate && shown != null) PhotoOrientation.follow(this, shown.width, shown.height)
        else if (!clientMode && presentation == null) PhotoOrientation.release(this)
    }

    override fun exitPresentation() {
        val view = presentation ?: return
        presentation = null
        view.stop()
        followCurrentPhoto()
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        if (!clientMode) setFullScreen(false)
        setStatus("Exibição encerrada.")
    }

    /** O que exibir (favoritas ou todas), por quanto tempo cada foto e se mostra o número. */
    private fun choosePresentation() {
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

    private fun startPresentation(intervalMs: Long, showNumbers: Boolean) {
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

    private fun showSlideshow() {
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

    private fun editBrand() {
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
            addView(Button(this@MainActivity).apply {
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

    private fun chooseFrame() {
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

    private fun updateFrameButton() {
        frameButton.text = "Guia na tela: ${Frames.ALL[frameIndex].name}"
    }

    // ---- Wi-Fi (FTP) ----

    private fun ftpPrefs() = prefs()

    private var ftpUser: String
        get() = ftpPrefs().getString("ftp.user", "camera") ?: "camera"
        set(value) = ftpPrefs().edit().putString("ftp.user", value).apply()

    /** Senha de 6 números, criada na primeira vez (a câmera digita com os botões, então curta). */
    private var ftpPassword: String
        get() = ftpPrefs().getString("ftp.password", null) ?: newFtpPassword().also { ftpPassword = it }
        set(value) = ftpPrefs().edit().putString("ftp.password", value).apply()

    private var ftpEnabled: Boolean
        get() = ftpPrefs().getBoolean("ftp.on", false)
        set(value) = ftpPrefs().edit().putBoolean("ftp.on", value).apply()

    private fun newFtpPassword() = (100000 + java.security.SecureRandom().nextInt(900000)).toString()

    private fun startFtp() {
        if (ftp?.running == true) return
        if (!requireLicense()) {
            updateFtpButton()
            return
        }
        val server = FtpServer(ftpUser, ftpPassword, object : FtpServer.Listener {
            override fun onFile(name: String, data: ByteArray, from: String) = receiveFromWifi(name, data)

            override fun onLog(text: String) {
                DiagLog.add(text)
                main.post {
                    if (isDestroyed) return@post
                    setStatus(text.removePrefix("FTP: ").replaceFirstChar { it.uppercase() })
                    if (text.contains("entrou")) updateFtpButton()
                }
            }

            override fun onTrace(text: String) = DiagLog.add(text)
        })
        try {
            server.start()
        } catch (e: Exception) {
            Toast.makeText(this, "Não foi possível ligar o FTP: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }
        ftp = server
        DiagLog.add("FTP ligado na porta ${server.port}")
        updateFtpButton()
    }

    private fun stopFtp() {
        ftp?.stop()
        ftp = null
        updateFtpButton()
    }

    /** Foto que chegou pelo Wi-Fi: mesmo caminho de uma foto do cabo. Roda na thread da conexão FTP. */
    private fun receiveFromWifi(name: String, data: ByteArray) {
        val to = shoot.target(name)
        DiagLog.add("foto por Wi-Fi $name → ${to.name}, ${data.size} bytes")
        val uri = PhotoStore.saveOriginal(applicationContext, to.session.folder, to.name, data)
        main.post {
            if (isDestroyed) return@post
            setStatus("Foto recebida pelo Wi-Fi: ${to.name}")
            onShot(to, data, uri)
        }
    }

    private fun updateFtpButton() {
        val server = ftp
        ftpButton.text = if (server?.running == true) {
            "Wi-Fi (FTP): ${server.cameraAddress ?: GalleryServer.localAddress() ?: "sem rede"}:${server.port}"
        } else {
            "Receber pelo Wi-Fi (FTP)"
        }
        if (camera == null) setLink(LINK_OFF)
        if (server?.running == true && camera == null && shoot.photos.isEmpty()) hint.text = "Pronto. Fotografe: as fotos chegam pelo Wi-Fi."
    }

    private fun ftpDialog() {
        val enabled = Switch(this).apply {
            text = "Receber fotos pelo Wi-Fi"
            isChecked = ftp?.running == true
            setTextColor(Palette.TEXT)
            textSize = 16f
        }
        val ip = ftp?.cameraAddress ?: GalleryServer.localAddress()
        fun field(label: String, value: String) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
            addView(ui.text(label, 14f, Palette.TEXT2), LinearLayout.LayoutParams(dp(150), WRAP_CONTENT))
            addView(ui.text(value, 16f, Palette.GOLD, bold = true).apply { setTextIsSelectable(true) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        lateinit var dialog: AlertDialog
        val port = ftp?.port?.takeIf { it > 0 } ?: FtpServer.DEFAULT_PORT
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.rounded(Palette.ROW, 12)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            addView(field("Servidor (host)", ip ?: "ligue o Wi-Fi do tablet"))
            addView(field("Porta", port.toString()))
            addView(field("Usuário", ftpUser))
            addView(field("Senha", ftpPassword))
            addView(field("Modo passivo", "Ligado"))
            addView(field("Protocolo seguro", "Desligado"))
            addView(field("Pasta", "deixe vazia"))
        }
        val steps = label(
            "A câmera e o tablet precisam estar no mesmo Wi-Fi, ou a câmera conectada ao ponto de acesso " +
                "do tablet (funciona sem internet). Deixe o app aberto.\n\n" +
                "SONY (A7R III, A7 III, A9, A7 IV, A1…): MENU → Rede → Função de transferência FTP → " +
                "Configurações do servidor: Destino/Host = servidor acima, Porta, Protocolo seguro desligado, " +
                "Usuário e senha. Depois ligue a Função FTP e a Transferência automática (nomes variam por modelo).\n\n" +
                "CANON (R3, R5, R6 Mark II, R7, R10, R8, 1D X Mark III…): Menu Rede → Configurações de transferência " +
                "FTP → assistente de conexão: Modo FTP, endereço do servidor, porta, Modo passivo ativado, sem proxy, " +
                "login com usuário e senha, pasta raiz. Depois ative a Transferência automática.\n\n" +
                "NIKON (Z6III, Z8, Z9, Zf, ou Z6/Z7 II e D850/D780 com WT-7): Menu Rede → Conectar ao servidor FTP → " +
                "Configurações de rede → Criar perfil: tipo FTP, endereço, porta, PASV ligado, usuário e senha. " +
                "Depois, em Opções, ligue o Upload automático.",
            13f, MUTED,
        )
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(enabled)
            addView(label("Para câmeras com transferência FTP pelo Wi-Fi: cada foto chega aqui sozinha, sem cabo. Configure a câmera com estes dados:", 13f, MUTED).apply {
                setPadding(0, dp(10), 0, dp(10))
            })
            addView(details)
            addView(Button(this@MainActivity).apply {
                isAllCaps = false
                text = "Gerar outra senha"
                setOnClickListener {
                    ftpPassword = newFtpPassword()
                    if (ftp?.running == true) {
                        stopFtp()
                        startFtp()
                    }
                    Toast.makeText(this@MainActivity, "Senha nova: $ftpPassword (troque também na câmera)", Toast.LENGTH_LONG).show()
                    dialog.dismiss()
                    ftpDialog()
                }
            }, ui.wrap(8))
            addView(steps, ui.wrap(12))
        }
        enabled.setOnCheckedChangeListener { _, on ->
            ftpEnabled = on
            if (on) startFtp() else stopFtp()
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("Receber pelo Wi-Fi (FTP)")
            .setView(ScrollView(this).apply { addView(column) })
            .setPositiveButton("Fechar", null)
            .show()
    }

    // ---- Assinatura ----

    private var paywallShown = false

    /**
     * Libera as funções pagas (receber fotos, entregar). Sem assinatura ativa, mostra o aviso
     * (uma vez por abertura do app quando [quiet], para a reconexão automática não insistir).
     */
    private fun requireLicense(quiet: Boolean = false): Boolean {
        val state = license.state()
        if (state.active) return true
        if (!quiet || !paywallShown) showPaywall(state)
        return false
    }

    private fun updateLicense() {
        val state = license.state()
        val (title, detail, color) = when (state) {
            is LicenseManager.State.Trial -> Triple(
                "Teste grátis",
                if (state.daysLeft == 0L) "último dia" else "${state.daysLeft + 1} dias restantes",
                if (state.daysLeft <= 2) Palette.GOLD else Palette.TEXT2,
            )
            is LicenseManager.State.Licensed -> Triple(
                "Plano ${state.license.plan}",
                "Válida até ${LicenseManager.format(state.license.until)}" + (state.license.name.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") +
                    if (state.daysLeft <= 7) ". Renove para não parar." else ".",
                if (state.daysLeft <= 7) Palette.GOLD else Palette.TEXT2,
            )
            is LicenseManager.State.Expired -> Triple(
                "Assinatura vencida",
                state.license?.let { "Venceu em ${LicenseManager.format(it.until)}. Insira uma chave nova." } ?: "O teste grátis acabou. Assine para continuar recebendo fotos.",
                Palette.RED,
            )
            is LicenseManager.State.Revoked -> Triple("Chave cancelada", "Fale com o suporte do Revela.", Palette.RED)
        }
        // Só aparece quando pede atenção: teste, vencendo, vencida ou cancelada.
        val attention = state !is LicenseManager.State.Licensed || state.daysLeft <= 7
        licenseBanner.visibility = if (attention) View.VISIBLE else View.GONE
        licenseBanner.text = "$title · ${detail.trimEnd('.')}  ›"
        licenseBanner.setTextColor(if (color == Palette.TEXT2) Palette.GOLD else color)
    }

    /** Ajustes: assinatura, ajuda, diagnóstico e versão (o que não precisa ficar na tela). */
    private fun showSettings() {
        val state = license.state()
        val (title, detail) = when (state) {
            is LicenseManager.State.Trial -> "Teste grátis" to (if (state.daysLeft == 0L) "Último dia de teste." else "${state.daysLeft + 1} dias restantes.")
            is LicenseManager.State.Licensed -> "Plano ${state.license.plan}" to "Válida até ${LicenseManager.format(state.license.until)}" +
                (state.license.name.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
            is LicenseManager.State.Expired -> "Assinatura vencida" to "Insira uma chave nova para continuar."
            is LicenseManager.State.Revoked -> "Chave cancelada" to "Fale com o suporte do Revela."
        }
        lateinit var dialog: AlertDialog
        fun close(action: () -> Unit) = { dialog.dismiss(); action() }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(ui.cardTitle(R.drawable.ic_workspace_premium, "Assinatura"))
            addView(ui.text(title, 16f, Palette.TEXT, bold = true))
            addView(ui.text(detail, 13f, Palette.TEXT2), ui.wrap(4))
            addView(ui.row(R.drawable.ic_key, "Inserir chave de ativação", onClick = close { enterKey() }), ui.matchWidth(48, 14))
            addView(ui.row(R.drawable.ic_workspace_premium, if (state is LicenseManager.State.Licensed) "Renovar assinatura" else "Assinar o Revela", onClick = close { openSubscribe() }), ui.matchWidth(48, 8))
            addView(ui.text("Código deste tablet: ${license.deviceCode}", 12f, Palette.TEXT3).apply { setTextIsSelectable(true) }, ui.wrap(10))
            addView(ui.cardTitle(R.drawable.ic_filter_list, "Seleção automática").apply { setPadding(0, dp(24), 0, dp(6)) })
            addView(Switch(this@MainActivity).apply {
                text = "Separar sozinho as tremidas, de olhos fechados e repetidas"
                isChecked = autoSelect
                setTextColor(Palette.TEXT)
                setOnCheckedChangeListener { _, on -> autoSelect = on }
            })
            addView(ui.text(
                "Nada é apagado: as separadas ficam apagadinhas, com o motivo, e saem da Fotop e da exibição. " +
                    "Discordou? Segure a miniatura › É boa. Filtro \"Só as boas\" na fileira de fotos.",
                12f, Palette.TEXT3,
            ), ui.wrap(4))
            addView(ui.row(R.drawable.ic_filter_list, "Analisar as fotos desta sessão agora", onClick = close { analyzeSession() }), ui.matchWidth(48, 8))
            addView(Switch(this@MainActivity).apply {
                text = "No modo cliente e na exibição, girar a tela conforme a foto"
                isChecked = autoRotate
                setTextColor(Palette.TEXT)
                setPadding(0, dp(18), 0, dp(4))
                setOnCheckedChangeListener { _, on ->
                    autoRotate = on
                    followCurrentPhoto()
                }
            })
            addView(ui.row(R.drawable.ic_auto_awesome, "Trocar para a Revela Cabine (modo convidado)", onClick = close { HomeActivity.switchMode(this@MainActivity) }), ui.matchWidth(48, 22))
            // Diagnóstico escondido: cinco toques na versão (só para o suporte).
            var taps = 0
            addView(ui.text("Revela ${BuildConfig.VERSION_NAME}", 12f, Palette.TEXT3).apply {
                setOnClickListener { if (++taps == 5) close { showDiagnostics() }() }
            }, ui.wrap(14))
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("Ajustes")
            .setView(ScrollView(this).apply { addView(column) })
            .setPositiveButton("Fechar", null)
            .show()
    }

    private fun showPaywall(state: LicenseManager.State = license.state()) {
        paywallShown = true
        val (title, message) = when (state) {
            is LicenseManager.State.Revoked -> "Chave cancelada" to "Esta chave foi cancelada. Fale com o suporte do Revela."
            is LicenseManager.State.Expired -> if (state.license != null) {
                "Sua assinatura venceu" to "Ela valeu até ${LicenseManager.format(state.license.until)}. Renove e insira a chave nova para voltar a receber e entregar fotos."
            } else {
                "O teste grátis acabou" to "Assine o Revela para continuar recebendo fotos da câmera e entregando para os clientes."
            }
            else -> return
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage("$message\n\nSuas sessões e fotos continuam aqui. Código deste tablet: ${license.deviceCode}")
            .setPositiveButton("Inserir chave") { _, _ -> enterKey() }
            .setNeutralButton("Assinar") { _, _ -> openSubscribe() }
            .setNegativeButton("Agora não", null)
            .show()
    }

    private fun openSubscribe() {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${LicenseManager.SUBSCRIBE_URL}?aparelho=${license.deviceCode}"))) }
    }

    private fun enterKey() {
        val input = EditText(this).apply {
            hint = "Cole aqui a chave (começa com REVELA-)"
            minLines = 3
            maxLines = 6
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            textSize = 13f
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.takeIf { it.contains(LicenseVerifier.PREFIX) }?.let {
            input.setText(it.substring(it.indexOf(LicenseVerifier.PREFIX)).substringBefore("\n\n").trim())
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(label("Você recebe a chave depois de assinar. Para ela valer neste tablet, informe este código:", 13f, MUTED))
            addView(ui.text(license.deviceCode, 26f, Palette.GOLD, bold = true).apply {
                letterSpacing = 0.15f
                setTextIsSelectable(true)
                setPadding(0, dp(10), 0, dp(12))
            })
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Inserir chave de ativação")
            .setView(ScrollView(this).apply { addView(column) })
            .setPositiveButton("Ativar") { _, _ ->
                val text = input.text.toString()
                setStatus("Ativando a chave…")
                // A chave da Kiwify é ativada pela internet: fora da thread da tela.
                Thread {
                    val error = license.activate(text)
                    main.post { if (!isDestroyed) keyActivated(error) }
                }.start()
            }
            .setNeutralButton("Copiar código") { _, _ ->
                clipboard.setPrimaryClip(ClipData.newPlainText("Código do tablet", license.deviceCode))
                Toast.makeText(this, "Código ${license.deviceCode} copiado", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun keyActivated(error: String?) {
        if (error != null) {
            AlertDialog.Builder(this)
                .setTitle("A chave não foi aceita")
                .setMessage(error)
                .setPositiveButton("Tentar de novo") { _, _ -> enterKey() }
                .setNegativeButton("Fechar", null)
                .show()
        } else {
            updateLicense()
            Toast.makeText(this, "Revela ativado. Bom trabalho!", Toast.LENGTH_LONG).show()
            paywallShown = false
            if (ftpEnabled) startFtp()
            tryReconnect()
        }
    }

    // ---- Modo cliente ----

    private val exitClientMode = Runnable { setClientMode(false) }

    private fun setClientMode(on: Boolean) {
        if (on) {
            closeEditor()
            closeCrop()
        }
        clientMode = on
        panel.visibility = if (on) View.GONE else View.VISIBLE
        strip.visibility = if (on) View.GONE else View.VISIBLE
        lock.visibility = if (on) View.VISIBLE else View.GONE
        viewer.frame = if (on) 0 else frameIndex
        updateRatingBar()
        setFullScreen(on)
        followCurrentPhoto()
        if (on) Toast.makeText(this, "Modo cliente. Para sair, segure o cadeado por 2 segundos.", Toast.LENGTH_LONG).show()
    }

    private fun setFullScreen(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val controller = window.insetsController ?: return
            if (on) {
                controller.hide(WindowInsets.Type.systemBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                controller.show(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (on) {
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN
            } else {
                0
            }
        }
    }

    // ---- Presets e marca d'água ----

    private fun presetSignature(): String = library.activeFile?.let { "$it@${library.amount}" } ?: "none"

    private fun lookChanged(rerender: Boolean = true) {
        val entry = library.active()
        val stamp = watermark.snapshot()
        look = Look(entry?.let { PresetLook(it.preset, library.amount / 100f) }, stamp, "${presetSignature()}|${stamp?.signature ?: "-"}")
        presetButton.text = "Presets (${library.all().size})"
        amountBar.isEnabled = entry != null
        amountLabel.text = "${library.amount}%"
        val ignored = entry?.preset?.ignored.orEmpty()
        presetNote.text = if (ignored.isEmpty()) "" else "Não reproduzido neste app: ${ignored.joinToString(", ")}"
        presetNote.visibility = if (ignored.isEmpty()) View.GONE else View.VISIBLE
        watermarkButton.text = "Marca d'água, galeria e impressão"
        watermarkLabel = when {
            stamp == null && watermark.enabled -> "marca d'água sem logo nem texto"
            stamp == null -> "marca d'água desligada"
            watermark.hasLogo -> "marca d'água com logo"
            else -> "marca d'água \"${watermark.text.trim()}\""
        }
        presetStrip.highlight()
        if (lastAmount != library.amount) {
            if (lastAmount >= 0) presetStrip.refresh()
            lastAmount = library.amount
        }
        if (rerender) rerenderCurrent()
    }

    private fun choosePreset() {
        val entries = library.all()
        val names = arrayOf("Sem preset") + entries.map { it.preset.name }
        val selected = entries.indexOfFirst { it.file == library.activeFile } + 1
        AlertDialog.Builder(this)
            .setTitle("Preset")
            .setSingleChoiceItems(names, selected) { dialog, which ->
                library.activeFile = if (which == 0) null else entries[which - 1].file
                lookChanged()
                dialog.dismiss()
            }
            .setNeutralButton("Importar…") { _, _ -> importPreset() }
            .setNegativeButton("Remover o atual") { _, _ ->
                library.activeFile?.let {
                    library.remove(it)
                    presetStrip.rebuild()
                    lookChanged()
                }
            }
            .show()
    }

    private fun importPreset() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_IMPORT)
    }

    private fun chooseLogo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_LOGO)
    }

    private fun editWatermark() {
        val enabled = Switch(this).apply {
            text = "Usar marca d'água"
            isChecked = watermark.enabled
            setTextColor(Color.WHITE)
            textSize = 16f
        }
        val text = EditText(this).apply {
            hint = "Texto, usado quando não há logo (ex.: @seuestudio)"
            setText(watermark.text)
            setSingleLine()
        }
        var position = watermark.position
        val positionButton = Button(this).apply { isAllCaps = false }
        fun showPosition() {
            positionButton.text = "Posição: ${Watermark.POSITIONS[position]}  ▾"
        }
        showPosition()
        positionButton.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Posição")
                .setSingleChoiceItems(Watermark.POSITIONS, position) { d, which ->
                    position = which
                    showPosition()
                    d.dismiss()
                }
                .show()
        }
        val sizeLabel = label("", 14f, MUTED)
        val size = slider(5, 50, watermark.size) { sizeLabel.text = "Tamanho: $it% do lado menor da foto" }
        val opacityLabel = label("", 14f, MUTED)
        val opacity = slider(10, 100, watermark.opacity) { opacityLabel.text = "Opacidade: $it%" }

        lateinit var dialog: AlertDialog
        fun save() {
            watermark.enabled = enabled.isChecked
            watermark.text = text.text.toString()
            watermark.position = position
            watermark.size = size.progress + 5
            watermark.opacity = opacity.progress + 10
        }
        val logoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Button(this@MainActivity).apply {
                isAllCaps = false
                this.text = if (watermark.hasLogo) "Trocar logo…" else "Escolher logo (PNG)…"
                setOnClickListener {
                    save()
                    dialog.dismiss()
                    chooseLogo()
                }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (watermark.hasLogo) addView(Button(this@MainActivity).apply {
                isAllCaps = false
                this.text = "Remover logo"
                setOnClickListener {
                    watermark.setLogo(null)
                    save()
                    dialog.dismiss()
                    lookChanged()
                    editWatermark()
                }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(enabled)
            addView(label(if (watermark.hasLogo) "Logo escolhido. O texto só é usado sem logo." else "Sem logo: use um PNG com fundo transparente, ou escreva um texto.", 13f, MUTED).apply {
                setPadding(0, dp(12), 0, dp(4))
            })
            addView(logoRow)
            addView(text)
            addView(positionButton)
            addView(sizeLabel.apply { setPadding(0, dp(12), 0, 0) })
            addView(size)
            addView(opacityLabel.apply { setPadding(0, dp(8), 0, 0) })
            addView(opacity)
            addView(label("Vai nas fotos compartilhadas e na galeria do cliente. Os originais ficam sem marca.", 12f, MUTED).apply {
                setPadding(0, dp(12), 0, 0)
            })
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("Marca d'água")
            .setView(ScrollView(this).apply { addView(column) })
            .setPositiveButton("Aplicar") { _, _ ->
                save()
                lookChanged()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun slider(min: Int, max: Int, value: Int, onChange: (Int) -> Unit) = SeekBar(this).apply {
        ui.styleSlider(this)
        setPadding(dp(11), dp(12), dp(11), dp(12))
        this.max = max - min
        progress = (value - min).coerceIn(0, max - min)
        onChange(progress + min)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) = onChange(p + min)
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
    }

    @Deprecated("Activity sem AndroidX: o retorno do seletor de arquivos ainda chega por aqui.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) {
            if (requestCode == REQUEST_LOGO) if (logoFor == REQUEST_BRAND) editBrand() else editWatermark()
            return
        }
        when (requestCode) {
            REQUEST_IMPORT -> importedPresets(data)
            REQUEST_PRINT_ART -> {
                val saved = data.data?.let { PhotoStore.readBytes(this, it) }?.let { printFrame.setArt(it) }
                Toast.makeText(this, saved?.let { "Arte $it salva. Fotos nessa orientação saem com ela." } ?: "Não consegui abrir essa imagem.", Toast.LENGTH_LONG).show()
                editPrintFrame()
            }
            REQUEST_LOGO -> {
                val bytes = data.data?.let { PhotoStore.readBytes(this, it) }
                val forBrand = logoFor == REQUEST_BRAND
                logoFor = REQUEST_LOGO
                if (bytes != null && watermark.setLogo(bytes)) {
                    logoCache = null
                    if (forBrand) brandSettings.useLogo = true else watermark.enabled = true
                    lookChanged()
                } else {
                    Toast.makeText(this, "Não consegui abrir essa imagem.", Toast.LENGTH_LONG).show()
                }
                if (forBrand) editBrand() else editWatermark()
            }
        }
    }

    private fun importedPresets(data: Intent) {
        val uris = data.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } }
            ?: listOfNotNull(data.data)
        val imported = ArrayList<PresetLibrary.Entry>()
        var failed = 0
        for (uri in uris) {
            val bytes = PhotoStore.readBytes(this, uri)
            val found = bytes?.let { library.import(displayName(uri), it) }.orEmpty()
            if (found.isEmpty()) failed++ else imported += found
        }
        imported.lastOrNull()?.let {
            library.activeFile = it.file
            presetStrip.rebuild()
            lookChanged()
        }
        val message = when {
            imported.isEmpty() -> "Não reconheci esse arquivo como preset do Lightroom (.xmp, .lrtemplate, .dng ou .zip)."
            imported.size == 1 -> "Preset \"${imported[0].preset.name}\" importado."
            else -> "${imported.size} presets importados. Ativo: \"${imported.last().preset.name}\"."
        } + if (imported.isNotEmpty() && failed > 0) " $failed arquivo(s) não reconhecido(s)." else ""
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "preset"

    // ---- Tela ----

    private fun prefs() = getSharedPreferences("sony-tether", Context.MODE_PRIVATE)

    private fun setStatus(text: String) {
        status.text = text
        status.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Estado da conexão no cartão do topo: bolinha colorida, título e o botão de conectar. */
    private fun setLink(state: Int, model: String? = null) {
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

    private fun updateCounter() {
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
    private fun updatePhotoInfo() {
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

    private fun highlightTiles() {
        for ((p, tile) in tiles) {
            val selected = p === current
            tile.frame.alpha = if (selected) 1f else 0.6f
            tile.frame.foreground = if (selected) ui.rounded(Color.TRANSPARENT, 8, Palette.GOLD, 2) else null
        }
    }

    private fun addTile(photo: SessionPhoto, atStart: Boolean) {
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

    private fun setThumb(photo: SessionPhoto, bitmap: Bitmap) {
        val tile = tiles[photo] ?: return
        tile.image.setImageBitmap(bitmap)
        tile.frame.layoutParams = LinearLayout.LayoutParams(dp(THUMB_H) * bitmap.width / maxOf(1, bitmap.height), dp(THUMB_H)).apply {
            marginEnd = dp(8)
        }
    }

    /** Botão redondo de ícone, para a barra de cima da foto. */
    private fun iconButton(res: Int, description: String, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        contentDescription = description
        setPadding(dp(8), dp(8), dp(8), dp(8))
        background = ui.ripple(null, 20)
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        setOnClickListener { onClick() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        viewer = ZoomImageView(this).apply { listener = this@MainActivity }

        // Sem foto: ícone, título e o que fazer.
        hint = ui.text("Conecte a câmera pelo cabo USB ou pelo Wi-Fi", 20f, Palette.TEXT, bold = true).apply { gravity = Gravity.CENTER }
        emptyState = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), 0, dp(32), dp(40))
            addView(FrameLayout(this@MainActivity).apply {
                background = ui.rounded(Palette.CARD, 48, Palette.STROKE)
                addView(ui.icon(R.drawable.ic_camera, Palette.GOLD, 44), FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(96), dp(96)))
            addView(hint, ui.wrap(24))
            addView(ui.text(
                "Sony, Canon ou Nikon pelo cabo USB, ou qualquer câmera com FTP pelo Wi-Fi.\nCada foto aparece aqui assim que você dispara.",
                14f, Palette.TEXT2,
            ).apply { gravity = Gravity.CENTER }, ui.wrap(10))
            addView(LinearLayout(this@MainActivity).apply {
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
            addView(View(this@MainActivity).apply { setBackgroundColor(0x33FFFFFF) }, LinearLayout.LayoutParams(dp(1), dp(22)).apply {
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
            addView(LinearLayout(this@MainActivity).apply {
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
                            Toast.makeText(this@MainActivity, "Segure o cadeado por 2 segundos para sair.", Toast.LENGTH_SHORT).show()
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
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(FrameLayout(this@MainActivity).apply {
                    background = ui.gradient(GradientDrawable.Orientation.TL_BR, 0xFF2A2214.toInt(), 0xFF16130D.toInt(), radiusDp = 10)
                    addView(ui.icon(R.drawable.ic_camera, Palette.GOLD, 20), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                }, LinearLayout.LayoutParams(dp(34), dp(34)))
                addView(ui.text("Revela", 18f, Palette.TEXT, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
                addView(ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.ic_settings)
                    imageTintList = ColorStateList.valueOf(Palette.TEXT2)
                    contentDescription = "Ajustes"
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    background = ui.ripple(null, 18)
                    setOnClickListener { showSettings() }
                }, LinearLayout.LayoutParams(dp(40), dp(40)))
            })
            // Câmera: um selo que diz tudo de relance; tocar leva à aba Captura.
            addView(LinearLayout(this@MainActivity).apply {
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
            addView(LinearLayout(this@MainActivity).apply {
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
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(ui.text("Intensidade", 13f, Palette.TEXT2), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(amountLabel)
                }, ui.wrap(14))
                addView(amountBar, ui.wrap(4))
                addView(presetNote, ui.wrap(4))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(presetButton, LinearLayout.LayoutParams(0, dp(44), 1f))
                    addView(ui.row(R.drawable.ic_upload_file, "Importar", chevron = false) { importPreset() },
                        LinearLayout.LayoutParams(WRAP_CONTENT, dp(44)).apply { marginStart = dp(8) })
                }, ui.wrap(10))
            }, ui.wrap())
            addView(ui.card().apply {
                addView(ui.cardTitle(R.drawable.ic_photo_camera, "Esta foto"))
                addView(LinearLayout(this@MainActivity).apply {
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
            addView(FrameLayout(this@MainActivity).apply { pages.forEach { addView(it) } })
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

    private fun selectTab(index: Int) {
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

    private fun showDiagnostics() {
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

    private fun applyOrientation(config: Configuration) {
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

    private fun label(text: String, sp: Float, color: Int) = TextView(this).apply {
        this.text = text
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    @Suppress("DEPRECATION")
    private fun Intent.usbDevice(): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else getParcelableExtra(UsbManager.EXTRA_DEVICE)

    private companion object {
        const val ACTION_USB_PERMISSION = "com.phill.sonytether.USB_PERMISSION"
        const val REQUEST_IMPORT = 1
        const val REQUEST_LOGO = 2
        const val REQUEST_BRAND = 4
        const val REQUEST_PRINT_ART = 5
        const val KEY_SLIDE_MODE = "slideMode"
        const val KEY_FRAME = "frame"
        const val KEY_TAB = "tab"
        const val KEY_PRES_SECONDS = "presSeconds"
        const val KEY_PRES_NUMBERS = "presNumbers"
        const val KEY_AUTO_ROTATE = "autoRotate"

        /** Lado maior da foto lida para imprimir: sobra para 1800 px do papel 10×15. */
        const val PRINT_SOURCE_PX = 2400
        val PREVIEW_TOKEN = Any()
        const val TAB_CAPTURE = 0
        const val SCREEN_PX = 1920

        /** Enquanto um slider do editor é arrastado, a prévia sai menor para acompanhar o dedo. */
        const val EDIT_PREVIEW_PX = 1024
        const val CROP_PREVIEW_PX = 1600
        const val KEY_FILTER = "filter"
        const val RETRY_MIN_MS = 3000L
        const val RETRY_MAX_MS = 20000L
        const val GALLERY_THUMB_PX = 480
        val FILTERS = arrayOf("Todas", "Favoritas", "3★ ou mais", "5★", "Escondidas", "Só as boas (seleção automática)", "Separadas: tremidas, olhos fechados, repetidas")
        const val FILTER_HIDDEN = 4
        const val FILTER_GOOD = 5
        const val FILTER_REJECTED = 6
        const val KEY_AUTO_SELECT = "autoSelect"
        const val KEY_EVENT_MODE = "eventMode"
        const val ALERT_TICK_MS = 30_000L
        const val KEY_TIPS_SHOWN = "tipsShown"
        const val KEY_SHOW_GOOD = "showOnlyGood"
        const val MUTED = Palette.TEXT2
        const val THUMB_H = 64
        const val LINK_OFF = 0
        const val LINK_CONNECTING = 1
        const val LINK_ON = 2
        const val LINK_ERROR = 3
    }
}
