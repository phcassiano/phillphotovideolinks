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

    internal lateinit var usb: UsbManager
    internal lateinit var library: PresetLibrary
    internal lateinit var sessions: SessionStore
    internal lateinit var watermark: Watermark
    internal lateinit var printFrame: PrintFrame
    internal lateinit var sales: SalesSettings
    internal lateinit var live: Map<LiveTarget, LiveSettings>
    internal lateinit var liveCounter: TextView
    internal lateinit var salesCounter: TextView
    internal lateinit var printButton: Button
    internal lateinit var printFavoritesButton: Button
    internal lateinit var printCounter: TextView
    internal lateinit var brandSettings: BrandSettings
    internal lateinit var license: LicenseManager
    internal lateinit var licenseBanner: TextView
    internal lateinit var alertBanner: TextView
    internal lateinit var eventStatus: TextView

    // ---- Avisos do evento ----
    internal var cameraBattery: Int? = null
    internal var cameraModel: String? = null
    internal var photoBytes = Alerts.DEFAULT_PHOTO_BYTES
    internal var alerts: List<Alerts.Alert> = emptyList()
    internal val alertTick = object : Runnable {
        override fun run() {
            refreshAlerts()
            main.postDelayed(this, ALERT_TICK_MS)
        }
    }
    internal val networkWatch = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) { main.post { refreshAlerts() } }
        override fun onLost(network: android.net.Network) { main.post { refreshAlerts() } }
        override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) { main.post { refreshAlerts() } }
    }

    /** Fila do upload em tempo real: fotos esperando a vez e as que deram problema nesta execução. */
    internal val livePending = LiveTarget.values().associateWith { java.util.concurrent.atomic.AtomicInteger() }
    internal val liveFailed = LiveTarget.values().associateWith { java.util.concurrent.atomic.AtomicInteger() }
    internal lateinit var presetStrip: PresetStrip
    internal var camera: CameraSession? = null

    /** Envio direto para o álbum da Banlek (FTP do app da Banlek no tablet). */
    internal lateinit var banlek: com.phill.sonytether.banlek.BanlekUploader
    internal val main = Handler(Looper.getMainLooper())

    /** Decodificar, aplicar preset e salvar: uma foto por vez, fora da thread da tela. */
    internal val processor = Executors.newSingleThreadExecutor()

    /** Trechos em resolução cheia para o zoom: separado para não esperar fotos sendo reveladas. */
    internal val detailer = Executors.newSingleThreadExecutor()
    internal val latestDetail = AtomicInteger()
    internal var region: PhotoStore.Region? = null
    internal var regionFor: SessionPhoto? = null

    @Volatile
    internal lateinit var shoot: ShootSession

    @Volatile
    internal var look = Look(null, null, "none")

    /** Tabelas dos ajustes do editor, pela assinatura: mexer num slider não refaz as outras. */
    internal val manualLooks = ConcurrentHashMap<String, PresetLook>()
    internal var editor: View? = null
    internal var cropper: View? = null
    internal var copiedEdit: PhotoEdit? = null
    internal val latestRender = AtomicInteger()
    internal var editStart = ""
    internal val fullRender = Runnable { rerenderCurrent() }

    internal val ui by lazy { Ui(this) }
    internal lateinit var root: LinearLayout
    internal lateinit var stage: FrameLayout
    internal lateinit var panel: LinearLayout
    internal lateinit var pageScroll: ScrollView
    internal val tabs = ArrayList<TextView>()
    internal val pages = ArrayList<LinearLayout>()
    internal lateinit var viewer: ZoomImageView
    internal lateinit var hint: TextView
    internal lateinit var badge: TextView
    internal lateinit var ratingBar: LinearLayout
    internal lateinit var heart: ImageView
    internal lateinit var stars: List<ImageView>
    internal lateinit var moreButton: ImageView
    internal lateinit var emptyState: LinearLayout
    internal lateinit var topBar: LinearLayout
    internal lateinit var photoTitle: TextView
    internal lateinit var photoInfo: TextView
    internal lateinit var statusDot: View
    internal lateinit var statusTitle: TextView
    internal lateinit var editPanelButton: Button
    internal lateinit var cropPanelButton: Button
    internal lateinit var strip: HorizontalScrollView
    internal lateinit var thumbs: LinearLayout
    internal lateinit var lock: ImageView
    internal lateinit var status: TextView
    internal lateinit var connectButton: Button
    internal lateinit var ftpButton: Button
    internal lateinit var sessionButton: Button
    internal lateinit var filterButton: Button
    internal lateinit var presetButton: Button
    internal lateinit var amountLabel: TextView
    internal lateinit var amountBar: SeekBar
    internal lateinit var presetNote: TextView
    internal lateinit var watermarkButton: Button
    internal lateinit var shareButton: Button
    internal lateinit var qrButton: Button
    internal lateinit var showCounter: TextView
    internal lateinit var eventButton: Button
    internal lateinit var counter: TextView
    internal lateinit var frameButton: Button

    // As views são montadas em buildUi; antes disso, as atualizações de tela não fazem nada.
    internal val hasEventButton get() = ::eventButton.isInitialized
    internal val hasAlertBanner get() = ::alertBanner.isInitialized
    internal val hasPrintButton get() = ::printButton.isInitialized

    internal class Tile(val frame: FrameLayout, val image: ImageView, val marks: TextView)

    internal val tiles = HashMap<SessionPhoto, Tile>()
    internal var current: SessionPhoto? = null
    internal var currentOriginal: Bitmap? = null
    internal var currentShown: Bitmap? = null
    @Volatile
    internal var selecting = 0

    /** Índice em [FILTERS]. */
    internal var filter = 0

    /** O que a galeria do QR code mostra: as fotos do filtro, da mais nova para a mais antiga. */
    @Volatile
    internal var galleryPhotos: List<SessionPhoto> = emptyList()
    internal var server: GalleryServer? = null
    internal var ftp: FtpServer? = null
    internal val thumbCache = ConcurrentHashMap<String, ByteArray>()

    /** O que o slideshow mostra: favoritas (ou todas), da mais antiga para a mais nova. */
    @Volatile
    internal var slidePhotos: List<SessionPhoto> = emptyList()
    internal var presentation: PresentationView? = null
    internal var slideMode = 0

    /** Seleção automática: marca tremidas, olhos fechados e repetidas assim que a foto chega. */
    internal var autoSelect: Boolean
        get() = prefs().getBoolean(KEY_AUTO_SELECT, true)
        set(value) = prefs().edit().putBoolean(KEY_AUTO_SELECT, value).apply()

    /** Na exibição e no slideshow, pula as fotos que a seleção separou. */
    internal var showOnlyGood: Boolean
        get() = prefs().getBoolean(KEY_SHOW_GOOD, true)
        set(value) = prefs().edit().putBoolean(KEY_SHOW_GOOD, value).apply()

    internal val eyes by lazy { EyeCheck(this) }

    /** Corridas: lê o número de peito de cada foto (vai no nome do arquivo e na busca). */
    internal var readBibs: Boolean
        get() = prefs().getBoolean(KEY_READ_BIBS, true)
        set(value) = prefs().edit().putBoolean(KEY_READ_BIBS, value).apply()

    internal val bibReader by lazy { BibReader() }

    /** Busca por número de peito na fileira de fotos (null = sem busca). Não mexe na galeria do cliente. */
    internal var bibQuery: String? = null

    /** Análise da sessão inteira numa fila própria: as fotos novas da câmera não esperam por ela. */
    internal val analyzer = java.util.concurrent.Executors.newSingleThreadExecutor()
    internal var analyzing = false

    @Volatile
    internal var logoCache: ByteArray? = null

    /** Para onde volta a escolha do logo: marca d'água ou sua marca. */
    internal var logoFor = REQUEST_LOGO
    internal var frameIndex = 0
    internal var lastAmount = -1

    internal var clientMode = false

    // Reconexão automática
    internal var retryDelay = RETRY_MIN_MS
    internal var askedPermissionFor: String? = null
    internal val reconnect = Runnable { tryReconnect() }

    internal val usbReceiver = object : BroadcastReceiver() {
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
        HomeActivity.takeCamera(this)
        usb = getSystemService(Context.USB_SERVICE) as UsbManager
        library = PresetLibrary(this)
        sessions = SessionStore(this)
        watermark = Watermark(this)
        printFrame = PrintFrame(this)
        sales = SalesSettings(this)
        live = LiveTarget.values().associateWith { LiveSettings(this, it) }
        banlek = com.phill.sonytether.banlek.BanlekUploader.get(this)
        banlek.onChange = { main.post { if (!isDestroyed) updatePrintButtons() } }
        banlek.kick()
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

    override fun onResume() {
        super.onResume()
        // Voltou do app da Banlek (talvez com o FTP ligado agora): tenta mandar a fila.
        if (::banlek.isInitialized) banlek.kick()
    }

    override fun onDestroy() {
        if (banlek.onChange != null) banlek.onChange = null
        presentation?.stop()
        unregisterReceiver(usbReceiver)
        main.removeCallbacks(reconnect)
        main.removeCallbacks(alertTick)
        runCatching { getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(networkWatch) }
        // Sem câmera e sem reconexão: o aviso de desconexão que chega depois não religa esta tela.
        camera?.shutdown()
        camera = null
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

    internal fun handleUsbIntent(intent: Intent?): Boolean {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return false
        val device = intent.usbDevice() ?: return false
        if (usb.hasPermission(device)) open(device) else requestPermission(device)
        return true
    }

    internal fun connect() {
        val device = findCamera()
        if (device == null) {
            setStatus("Nenhuma câmera encontrada no cabo. Ligue a Sony, Canon ou Nikon pelo USB (Sony: Conexão USB em PC Remoto).")
            return
        }
        if (usb.hasPermission(device)) open(device) else requestPermission(device)
    }

    internal fun requestPermission(device: UsbDevice) {
        askedPermissionFor = device.deviceName
        setStatus("Autorize o acesso à câmera na janela do Android.")
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(packageName)
        val flags = PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        usb.requestPermission(device, PendingIntent.getBroadcast(this, 0, intent, flags))
    }

    internal fun scheduleReconnect(delayMs: Long) {
        main.removeCallbacks(reconnect)
        main.postDelayed(reconnect, delayMs)
    }

    /**
     * Fica de olho na câmera enquanto ela não está conectada: quando o cabo volta ou a câmera
     * liga de novo, conecta sozinho (pedindo autorização uma vez, se o Android exigir).
     */
    internal fun tryReconnect() {
        if (camera != null || isFinishing || isDestroyed) return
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
    internal fun retryLater(): Long {
        val delay = retryDelay
        retryDelay = (retryDelay * 2).coerceAtMost(RETRY_MAX_MS)
        scheduleReconnect(delay)
        return delay
    }

    internal fun open(device: UsbDevice) {
        if (camera != null || isFinishing || isDestroyed) return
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

    internal fun findCamera(): UsbDevice? =
        usb.deviceList.values.firstOrNull { it.vendorId in Cameras.VENDORS && ptpInterface(it) != null }
            ?: usb.deviceList.values.firstOrNull { it.vendorId in Cameras.VENDORS }

    internal fun ptpInterface(device: UsbDevice): UsbInterface? {
        val interfaces = (0 until device.interfaceCount).map { device.getInterface(it) }
        return interfaces.firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE }
            ?: interfaces.firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC && it.endpointCount >= 3 }
    }

    // ---- Avisos da câmera ----

    override fun onStatus(text: String) = setStatus(text)

    override fun onConnected(model: String) {
        retryDelay = RETRY_MIN_MS
        cameraModel = model
        setLink(LINK_ON, model)
        setStatus("Conectada: $model. Fotografe na câmera: cada foto aparece aqui.")
        if (shoot.photos.isEmpty()) hint.text = "Pronto. Dispare na câmera para ver a primeira foto."
    }

    override fun onBattery(percent: Int) {
        if (cameraBattery == null) DiagLog.add("bateria da câmera: $percent%")
        cameraBattery = percent
        if (camera != null) setLink(LINK_ON, cameraModel)
        refreshAlerts()
    }

    override fun onShot(target: ShotTarget, data: ByteArray, original: Uri?) {
        if (isDestroyed) return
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
        if (session !== camera || isFinishing || isDestroyed) return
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

    internal fun openSession(s: ShootSession) {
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
        sessionButton.text = tileText("Sessão", s.label)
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

    internal fun chooseSession() {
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

    internal fun newSession() {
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

    internal fun saveSession() = sessions.save(shoot)

    // ---- Fotos ----

    internal fun develop(photo: SessionPhoto, data: ByteArray) {
        val look = lookFor(photo)
        val s = shoot
        setStatus(if (look.preset != null) "Aplicando preset em ${photo.name}…" else "Abrindo ${photo.name}…")
        if (processor.isShutdown) return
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
            val bibs = if (result != null && readBibs && photo.bibs.isEmpty()) runCatching { bibReader.read(result.original) }.getOrNull() else null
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
                if (!bibs.isNullOrEmpty()) photo.bibs = bibs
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

    internal fun select(photo: SessionPhoto) {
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

    internal fun show(photo: SessionPhoto, original: Bitmap, display: Bitmap, resetZoom: Boolean) {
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
    internal fun rerenderCurrent(maxPx: Int = Darkroom.DISPLAY_PX) {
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
    internal fun prepare(photo: SessionPhoto, base: Look, s: ShootSession): Uri? {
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

    internal fun share(list: List<SessionPhoto>) {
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

    // ---- Upload em tempo real (Fotop, Banlek) ----

    /** A sua marca em cada saída: fotos, galeria do cliente e impressão. */
    internal var watermarkLabel = "marca d'água desligada"

    // ---- Modo evento ----

    internal var eventMode: Boolean
        get() = prefs().getBoolean(KEY_EVENT_MODE, false)
        set(value) = prefs().edit().putBoolean(KEY_EVENT_MODE, value).apply()

    // ---- Vendas ----

    // ---- Editor ----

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
    internal fun matches(p: SessionPhoto) = matchesFilter(p) && bibQuery.let { it == null || Bibs.matches(p.bibs, it) }

    internal fun matchesFilter(p: SessionPhoto) = when (filter) {
        FILTER_HIDDEN -> p.hidden
        1 -> !p.hidden && p.favorite
        2 -> !p.hidden && p.rating >= 3
        3 -> !p.hidden && p.rating >= 5
        FILTER_GOOD -> !p.hidden && !p.rejected
        FILTER_REJECTED -> !p.hidden && p.rejected
        else -> !p.hidden
    }

    /** Fotos do filtro, na ordem das miniaturas (a mais nova primeiro). */
    internal fun visiblePhotos() = shoot.photos.asReversed().filter(::matches)

    internal fun rate(stars: Int) {
        val photo = current ?: return
        photo.rating = if (photo.rating == stars) 0 else stars
        ratingChanged(photo)
    }

    internal fun toggleFavorite() {
        val photo = current ?: return
        photo.favorite = !photo.favorite
        ratingChanged(photo)
        // Impressão automática: marcou ♥, já vai para a impressora (uma vez por foto).
        if (photo.favorite && sales.autoPrint && photo.printed == 0) printPhotos(listOf(photo))
    }

    internal fun toggleHidden(photo: SessionPhoto? = current) {
        photo ?: return
        val before = visiblePhotos()
        photo.hidden = !photo.hidden
        ratingChanged(photo)
        if (photo.hidden) {
            Toast.makeText(this, "${photo.name} escondida. Para ver de novo: Mostrar → Escondidas.", Toast.LENGTH_SHORT).show()
        }
        if (photo === current && !matches(photo)) showNeighbor(photo, before)
    }

    internal fun confirmDelete(photo: SessionPhoto? = current) {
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

    internal fun delete(photo: SessionPhoto) {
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
    internal fun showNeighbor(photo: SessionPhoto, before: List<SessionPhoto>) {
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

    internal fun ratingChanged(photo: SessionPhoto) {
        saveSession()
        autoUpload(photo)
        updateRatingBar()
        updateMarks(photo)
        applyFilter()
    }

    internal fun updateRatingBar() {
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
    internal fun updatePhotoButtons() {
        val photo = current
        editPanelButton.isEnabled = photo != null
        cropPanelButton.isEnabled = photo != null
        updatePrintButtons()
    }

    /** "⋯" da barra da foto: o que se usa menos (recortar, esconder, apagar). */
    internal fun photoMore(anchor: View) {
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
    internal fun photoMenu(photo: SessionPhoto) {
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
    internal fun markGood(photo: SessionPhoto) {
        photo.keep = true
        photo.issues = 0
        saveSession()
        updateMarks(photo)
        autoUpload(photo)
        if (photo === current) applyFilter()
        setStatus("${photo.name} marcada como boa.")
    }

    /** Analisa as fotos da sessão que ainda não passaram pela seleção (de antes, ou importadas). */
    internal fun analyzeSession() {
        if (analyzing) return
        val s = shoot
        val pending = s.photos.filter { (it.sharpness < 0 || (readBibs && it.bibs.isEmpty())) && !it.deleted && it.original != null }
        if (pending.isEmpty()) {
            val n = s.photos.count { it.rejected }
            Toast.makeText(this, "Todas já foram analisadas. $n separada(s).", Toast.LENGTH_LONG).show()
            return
        }
        analyzing = true
        pending.forEachIndexed { i, photo ->
            analyzer.execute {
                val data = photo.original?.let { PhotoStore.readBytes(this, it) }
                val bitmap = data?.let { PhotoStore.decodePreview(it, 2000) }
                val measure = if (photo.sharpness < 0) bitmap?.let { runCatching { PhotoCheck.measure(it, eyes) }.getOrNull() } else null
                val bibs = if (readBibs && photo.bibs.isEmpty()) bitmap?.let { runCatching { bibReader.read(it) }.getOrNull() } else null
                bitmap?.recycle()
                main.post {
                    if (!bibs.isNullOrEmpty() && !photo.deleted) {
                        photo.bibs = bibs
                        updateMarks(photo)
                    }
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

    internal fun updateMarks(photo: SessionPhoto) {
        val marks = tiles[photo]?.marks ?: return
        val text = listOfNotNull(
            if (photo.hidden) "⊘" else null,
            if (photo.favorite) "♥" else null,
            if (photo.rating > 0) "${photo.rating}★" else null,
            if (!photo.edit.isEmpty) "✎" else null,
            if (photo.printed > 0) "🖨" else null,
            PhotoCheck.short(photo.issues),
            Bibs.label(photo.bibs).ifEmpty { null },
        ).joinToString(" ")
        marks.text = text
        marks.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        // Separadas pela seleção ficam apagadinhas na fileira.
        tiles[photo]?.image?.alpha = if (photo.rejected) 0.4f else 1f
    }

    internal fun chooseFilter() {
        AlertDialog.Builder(this)
            .setTitle("Mostrar")
            .setSingleChoiceItems(FILTERS, filter) { dialog, which ->
                filter = which
                prefs().edit().putInt(KEY_FILTER, which).apply()
                applyFilter()
                dialog.dismiss()
            }
            .setNeutralButton("Analisar a sessão") { _, _ -> analyzeSession() }
            .setPositiveButton("Número de peito…") { _, _ -> searchBib() }
            .show()
    }

    /** Corridas: mostra só as fotos de um número de peito. Vazio volta a mostrar todas. */
    internal fun searchBib() {
        val field = EditText(this).apply {
            hint = "Ex.: 1234"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(bibQuery.orEmpty())
            setSingleLine()
        }
        val read = shoot.photos.count { it.bibs.isNotEmpty() }
        AlertDialog.Builder(this)
            .setTitle("Número de peito")
            .setMessage("$read de ${shoot.photos.size} fotos com número lido." + if (!readBibs) " A leitura está desligada nos Ajustes." else "")
            .setView(LinearLayout(this).apply {
                setPadding(dp(20), 0, dp(20), 0)
                addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            })
            .setPositiveButton("Buscar") { _, _ ->
                bibQuery = field.text.toString().filter { it.isDigit() }.ifEmpty { null }
                applyFilter()
                bibQuery?.let { q -> Toast.makeText(this, "${visiblePhotos().size} foto(s) do número $q", Toast.LENGTH_SHORT).show() }
            }
            .setNeutralButton("Limpar") { _, _ ->
                bibQuery = null
                applyFilter()
            }
            .show()
    }

    internal fun applyFilter() {
        for ((p, tile) in tiles) tile.frame.visibility = if (matches(p)) View.VISIBLE else View.GONE
        filterButton.text = tileText("Mostrar", bibQuery?.let { "Nº $it" + if (filter != 0) " · ${FILTERS[filter]}" else "" } ?: FILTERS[filter])
        updateCounter()
        refreshGallery()
    }

    // ---- Galeria do cliente (QR code) ----

    override val galleryTitle: String get() = shoot.name

    override fun items(): List<Pair<Int, String>> = galleryPhotos.map { it.number to it.name }

    override fun bibs(number: Int): List<String> = galleryPhotos.firstOrNull { it.number == number }?.bibs.orEmpty()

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
    internal var autoRotate: Boolean
        get() = prefs().getBoolean(KEY_AUTO_ROTATE, true)
        set(value) = prefs().edit().putBoolean(KEY_AUTO_ROTATE, value).apply()

    override fun exitPresentation() {
        val view = presentation ?: return
        presentation = null
        view.stop()
        followCurrentPhoto()
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        if (!clientMode) setFullScreen(false)
        setStatus("Exibição encerrada.")
    }

    // ---- Wi-Fi (FTP) ----

    internal var ftpUser: String
        get() = ftpPrefs().getString("ftp.user", "camera") ?: "camera"
        set(value) = ftpPrefs().edit().putString("ftp.user", value).apply()

    /** Senha de 6 números, criada na primeira vez (a câmera digita com os botões, então curta). */
    internal var ftpPassword: String
        get() = ftpPrefs().getString("ftp.password", null) ?: newFtpPassword().also { ftpPassword = it }
        set(value) = ftpPrefs().edit().putString("ftp.password", value).apply()

    internal var ftpEnabled: Boolean
        get() = ftpPrefs().getBoolean("ftp.on", false)
        set(value) = ftpPrefs().edit().putBoolean("ftp.on", value).apply()

    // ---- Assinatura ----

    internal var paywallShown = false

    // ---- Modo cliente ----

    internal val exitClientMode = Runnable { switchClientMode(false) }

    internal fun switchClientMode(on: Boolean) {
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

    internal fun setFullScreen(on: Boolean) {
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

    // ---- Tela ----

    internal companion object {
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
        const val KEY_READ_BIBS = "readBibs"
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
