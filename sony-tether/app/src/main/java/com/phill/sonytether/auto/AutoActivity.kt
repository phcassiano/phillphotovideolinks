package com.phill.sonytether.auto

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.camera2.CaptureRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.phill.sonytether.BibReader
import com.phill.sonytether.Bibs
import com.phill.sonytether.BuildConfig
import com.phill.sonytether.CabineFilters
import com.phill.sonytether.DiagLog
import com.phill.sonytether.FotopExport
import com.phill.sonytether.HomeActivity
import com.phill.sonytether.LicenseManager
import com.phill.sonytether.LiveTarget
import com.phill.sonytether.Palette
import com.phill.sonytether.PhotoCheck
import com.phill.sonytether.PhotoStore
import com.phill.sonytether.PresetLibrary
import com.phill.sonytether.R
import com.phill.sonytether.SessionPhoto
import com.phill.sonytether.SessionStore
import com.phill.sonytether.ShootSession
import com.phill.sonytether.Ui
import com.phill.sonytether.banlek.BanlekState
import com.phill.sonytether.banlek.BanlekUploader
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max

/**
 * Revela Auto: o celular sozinho no tripé, sem câmera profissional. A câmera do próprio celular
 * vê a pessoa cruzar a linha e fotografa (uma rajada curta). Cada foto entra numa sessão do
 * Revela, passa pela seleção automática, recebe o preset e vai para a fila de envio.
 *
 * Nunca arma sozinho: ao abrir, ao voltar ao app ou depois de uma parada, fica desarmado até o
 * fotógrafo tocar em ARMAR.
 */
class AutoActivity : Activity(), AutoCamera.Listener {

    enum class Detector(val label: String) { PERSON("Pessoas (detector do Google, no celular; vários atletas)"), MOTION("Movimento (sem modelo; celular fraco)") }

    private val ui by lazy { Ui(this) }
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("auto", Context.MODE_PRIVATE) }
    private val store by lazy { SessionStore(this) }
    private val banlek by lazy { BanlekUploader.get(this) }
    private val presets by lazy { PresetLibrary(this) }
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "auto-fotos").apply { isDaemon = true } }
    private val logWriter = Executors.newSingleThreadExecutor { Thread(it, "auto-log").apply { isDaemon = true } }
    private lateinit var license: LicenseManager
    private lateinit var engine: AutoEngine
    @Volatile private lateinit var session: ShootSession
    private val report = AutoReport()

    private var camera: AutoCamera? = null
    private var caps: AutoCamera.Capabilities? = null
    @Volatile private var detector = Detector.PERSON
    @Volatile private var person: PersonDetector? = null
    private val bibReader by lazy { BibReader() }
    private val motion = MotionDetector()
    private var surfaceReady = false
    private var surfaceSize: android.util.Size? = null
    private var waitingForSurface = false

    private lateinit var surfaceView: SurfaceView
    private lateinit var preview: AspectFrame
    private lateinit var lineView: AutoOverlay
    private lateinit var statePill: TextView
    private lateinit var counters: TextView
    private lateinit var status: TextView
    private lateinit var warnings: TextView
    private lateinit var armButton: TextView
    private lateinit var testChip: TextView
    private lateinit var manualButton: TextView
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private lateinit var editBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var dimView: FrameLayout
    private lateinit var dimText: TextView
    private var dimmed = false
    private var lastTouch = 0L

    private var testMode = false
    private var frames = 0
    private var fps = 0
    private var fpsSince = 0L
    private val pendingJobs = AtomicInteger()
    private val burstIds = AtomicInteger()
    private val photosSaved = AtomicInteger()
    private val recentSharpness = ArrayList<Float>()
    private val pending = HashMap<Int, MutableList<Pending>>()
    private var lastWarnings: List<String> = emptyList()
    private var lastBibs: List<String> = emptyList()
    private var lastPhotoAt = 0L
    private var lastSave = 0L

    private class Pending(val number: Int, val name: String, val uri: Uri, val sharpness: Float, val hash: Long, val width: Int, val height: Int)
    /** [subject]: onde a pessoa que disparou deve estar na foto (0..1, de pé), para escolher a mais nítida nela. */
    private class Trigger(val id: Int, val frameTime: Long, val subject: Box?)

    // --- Ciclo de vida -------------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DiagLog.install(this)
        HomeActivity.takeCamera(this)
        requestedOrientation = if (prefs.getBoolean("portrait", true)) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        license = LicenseManager(this)
        Thread { runCatching { license.sync() } }.start()
        session = openSession()
        // Até a 0.29 o detector de pessoas via uma pessoa só, e muita gente escolheu o de movimento
        // (que dispara com árvore ao vento e junta grupos). O novo acha várias: volta para ele uma vez.
        if (prefs.getInt("detectorVersion", 0) < 2) prefs.edit().putString("detector", Detector.PERSON.name).putInt("detectorVersion", 2).apply()
        detector = runCatching { Detector.valueOf(prefs.getString("detector", Detector.PERSON.name)!!) }.getOrDefault(Detector.PERSON)
        motion.sensitivity = prefs.getFloat("sensitivity", 0.5f)
        testMode = false
        engine = AutoEngine(loadSettings()) { onEvent(it) }
        buildUi()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA)
        }
        DiagLog.add("auto: aberto (${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}), sessão ${session.name}")
        main.post(tick)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_CAMERA) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) openCamera()
        else showBanner("O Revela Auto precisa da câmera do celular. Libere em Ajustes do Android › Apps › Revela › Permissões.")
    }

    override fun onResume() {
        super.onResume()
        banlek.kick()
        refreshPresetLabel()
        openCamera()
    }

    override fun onPause() {
        super.onPause()
        // Saiu da tela: desarma e solta a câmera. Volta sempre desarmado.
        engine.disarm(SystemClock.elapsedRealtime())
        camera?.close()
        camera = null
        saveSession(force = true)
        updateState()
    }

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
        camera?.release()
        camera = null
        worker.execute { person?.close(); if (prefs.getBoolean("bibs", true)) runCatching { bibReader.close() } }
        worker.shutdown()
        logWriter.shutdown()
    }

    // --- Sessão e ajustes ----------------------------------------------------------------------

    private fun openSession(): ShootSession {
        val id = prefs.getString("session", null)
        store.all().firstOrNull { it.id == id }?.let { return it }
        return newSession("Auto ${SimpleDateFormat("dd/MM", Locale.US).format(Date())}")
    }

    private fun newSession(name: String): ShootSession =
        store.create(name).also { prefs.edit().putString("session", it.id).apply() }

    private fun saveSession(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastSave < 5000) return
        lastSave = now
        val s = session
        worker.execute { store.save(s) }
    }

    private fun loadSettings(): AutoSettings {
        val d = AutoSettings()
        val p = prefs
        return AutoSettings(
            Line(p.getFloat("ax", d.line.ax), p.getFloat("ay", d.line.ay), p.getFloat("bx", d.line.bx), p.getFloat("by", d.line.by)),
            Zone(p.getFloat("zl", 0f), p.getFloat("zt", 0f), p.getFloat("zr", 1f), p.getFloat("zb", 1f)),
            runCatching { Direction.valueOf(p.getString("direction", d.direction.name)!!) }.getOrDefault(d.direction),
            p.getFloat("minHeight", d.minHeight), p.getFloat("minConfidence", d.minConfidence),
            p.getLong("cooldown", d.cooldownMs), p.getInt("burst", d.burst),
            p.getInt("burstInterval", d.burstIntervalMs), p.getInt("keepPerBurst", d.keepPerBurst),
            p.getInt("maxPerMinute", d.maxPerMinute), p.getInt("maxPerSession", d.maxPerSession),
            // Sem escolha salva, vale a do perfil (salto usa o centro do corpo).
            feet = p.getBoolean("feet", p.getString("profile", null)?.let { n -> runCatching { AutoProfile.valueOf(n).settings.feet }.getOrNull() } ?: d.feet),
        )
    }

    private fun saveSettings(s: AutoSettings) {
        engine.settings = s
        lineView.settings = engine.settings
        camera?.let { it.controls.focusArea = focusArea(engine.settings); it.update() }
        prefs.edit()
            .putFloat("ax", s.line.ax).putFloat("ay", s.line.ay).putFloat("bx", s.line.bx).putFloat("by", s.line.by)
            .putFloat("zl", s.zone.left).putFloat("zt", s.zone.top).putFloat("zr", s.zone.right).putFloat("zb", s.zone.bottom)
            .putString("direction", s.direction.name).putFloat("minHeight", s.minHeight).putFloat("minConfidence", s.minConfidence)
            .putLong("cooldown", s.cooldownMs).putInt("burst", s.burst).putInt("burstInterval", s.burstIntervalMs).putInt("keepPerBurst", s.keepPerBurst).putInt("maxPerMinute", s.maxPerMinute).putInt("maxPerSession", s.maxPerSession).putBoolean("feet", s.feet)
            .apply()
    }

    private fun loadControls(c: AutoCamera.Controls) {
        c.zoom = prefs.getFloat("zoom", 1f)
        c.focusLocked = prefs.getBoolean("focusLocked", false)
        c.ev = prefs.getInt("ev", 0)
        c.shutterPriority = prefs.getBoolean("shutterPriority", false)
        c.minShutterNs = prefs.getLong("minShutter", 1_000_000_000L / 1000)
        c.maxIso = prefs.getInt("maxIso", 3200)
        c.awb = prefs.getInt("awb", CaptureRequest.CONTROL_AWB_MODE_AUTO)
        c.needsNv21 = detector == Detector.PERSON
        c.focusArea = focusArea(engine.settings)
    }

    /** Onde o atleta estará na foto: em volta da linha, dentro da zona. Foco e luz medidos ali. */
    private fun focusArea(s: AutoSettings): Box {
        val l = s.line
        val pad = 0.12f
        val left = (minOf(l.ax, l.bx) - pad).coerceAtLeast(s.zone.left)
        val right = (maxOf(l.ax, l.bx) + pad).coerceAtMost(s.zone.right)
        val top = (minOf(l.ay, l.by) - pad).coerceAtLeast(s.zone.top)
        val bottom = (maxOf(l.ay, l.by) + pad).coerceAtMost(s.zone.bottom)
        return if (right - left < 0.05f || bottom - top < 0.05f) Box(0.3f, 0.3f, 0.7f, 0.7f, 1f) else Box(left, top, right, bottom, 1f)
    }

    private fun saveControls() {
        val c = camera?.controls ?: return
        prefs.edit().putFloat("zoom", c.zoom).putBoolean("focusLocked", c.focusLocked).putInt("ev", c.ev)
            .putBoolean("shutterPriority", c.shutterPriority).putLong("minShutter", c.minShutterNs).putInt("maxIso", c.maxIso)
            .putInt("awb", c.awb).apply()
        camera?.update()
    }

    // --- Câmera --------------------------------------------------------------------------------

    private fun openCamera() {
        if (camera != null || isFinishing || isDestroyed) return
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        if (!surfaceReady) return
        val cam = AutoCamera(this, this)
        val lenses = cam.lenses()
        if (lenses.isEmpty()) {
            showBanner("Não achei a câmera traseira deste aparelho.")
            cam.release()
            return
        }
        val id = prefs.getString("lens", null)?.takeIf { want -> lenses.any { it.id == want } }
            ?: lenses.firstOrNull { it.equivalentMm in 20..35 }?.id ?: lenses.first().id
        cam.ratio = if (prefs.getBoolean("classicRatio", false)) AutoCamera.CLASSIC else AutoCamera.WIDE
        val k = cam.prepare(id) ?: return cam.release()
        loadControls(cam.controls)
        camera = cam
        motion.reset()
        // A área da prévia com a proporção da imagem já de pé (em pé: 3:4; deitado: 4:3).
        val p = k.previewSize
        preview.aspect = if (cam.uprightRotation(displayDegrees()) % 180 == 90) p.height.toFloat() / p.width else p.width.toFloat() / p.height
        preview.requestLayout()
        if (surfaceSize == p) startCamera()
        else {
            waitingForSurface = true
            surfaceView.holder.setFixedSize(p.width, p.height)
        }
    }

    /** A superfície da prévia já está no tamanho certo: abre de verdade. */
    private fun startCamera() {
        waitingForSurface = false
        val cam = camera ?: return
        cam.open(surfaceView.holder.surface, displayDegrees())
    }

    @Suppress("DEPRECATION")
    private fun displayDegrees() = when (windowManager.defaultDisplay.rotation) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }

    override fun onOpened(caps: AutoCamera.Capabilities) {
        main.post {
            if (isDestroyed) return@post
            this.caps = caps
            hideBanner()
            DiagLog.add(
                "auto: câmera pronta. manual=${caps.manualSensor} iso=${caps.isoRange} zoom=${caps.zoomRange} " +
                    "foco=${caps.canFocus} raw=${caps.raw} rajada=${caps.burst}",
            )
            updateState()
        }
    }

    override fun onError(message: String) {
        DiagLog.add("auto: $message")
        main.post {
            if (isDestroyed) return@post
            val now = SystemClock.elapsedRealtime()
            if (engine.armed) engine.stop(now, message)
            showBanner(message)
            camera?.close()
            camera = null
            // Tenta abrir de novo, mas desarmado.
            main.postDelayed({ if (!isFinishing) openCamera() }, 3000)
            updateState()
        }
    }

    override fun onFrame(frame: AutoCamera.Frame) {
        val boxes = when (detector) {
            Detector.PERSON -> {
                val nv21 = frame.nv21 ?: return
                val d = person ?: PersonDetector(applicationContext).also { person = it }
                d.detect(nv21, frame.width, frame.height, frame.rotation)
            }
            Detector.MOTION -> motion.detect(frame.y, frame.width, frame.height).map { MotionDetector.rotate(it, frame.rotation) }
        }
        main.post { handleFrame(frame.time, boxes) }
    }

    private fun handleFrame(frameTime: Long, boxes: List<Box>) {
        if (isDestroyed) return
        val now = SystemClock.elapsedRealtime()
        frames++
        if (now - fpsSince >= 1000) {
            fps = frames
            frames = 0
            fpsSince = now
        }
        // O tempo do quadro (não o da tela): a velocidade de cada atleta sai certa mesmo com a tela atrasada.
        val n = engine.onFrame(frameTime, boxes)
        lineView.boxes = boxes.map { b -> b to (engine.tracker.tracks.firstOrNull { it.box === b }?.id ?: 0) }
        if (n > 0) {
            lineView.flash(test = false)
            val cam = camera
            if (cam == null) engine.captureDone(now, ok = false, photos = 0)
            else cam.capture(n, Trigger(burstIds.incrementAndGet(), frameTime, engine.lastTrigger), engine.settings.burstIntervalMs)
        }
        updateState()
    }

    override fun onPhoto(jpeg: ByteArray, index: Int, burst: AutoCamera.Burst) {
        val trigger = burst.trigger as? Trigger ?: return
        main.post { lastPhotoAt = SystemClock.elapsedRealtime() }
        if (index == 1 && burst.shutterAt > 0) {
            val latency = burst.shutterAt - trigger.frameTime
            main.post {
                report.latencies += latency
                // Dispara antes o quanto a câmera demora: mediana das últimas rajadas.
                val last = report.latencies.takeLast(9).sorted()
                engine.leadMs = last[last.size / 2].coerceIn(0, 400)
            }
        }
        pendingJobs.incrementAndGet()
        worker.execute {
            try {
                savePhoto(jpeg, trigger.id, trigger.subject)
            } finally {
                pendingJobs.decrementAndGet()
            }
        }
    }

    override fun onBurstDone(burst: AutoCamera.Burst, photos: Int, failed: Int) {
        val trigger = burst.trigger as? Trigger
        main.post {
            if (!isDestroyed) engine.captureDone(SystemClock.elapsedRealtime(), ok = photos > 0, photos = photos)
            updateState()
        }
        if (trigger != null) {
            pendingJobs.incrementAndGet()
            worker.execute {
                try {
                    finishBurst(trigger.id)
                } finally {
                    pendingJobs.decrementAndGet()
                }
            }
        }
    }

    // --- Fotos: sessão, seleção automática, preset e envio (thread "auto-fotos") ---------------

    private fun savePhoto(jpeg: ByteArray, burstId: Int, subject: Box?) {
        val target = session.target("auto${System.nanoTime()}.jpg")
        val uri = PhotoStore.saveOriginal(this, session.folder, target.name, jpeg)
        if (uri == null) {
            DiagLog.add("auto: não consegui salvar ${target.name}")
            return
        }
        photosSaved.incrementAndGet()
        val small = PhotoStore.decodePreview(jpeg, 1024)
        // Nitidez no atleta que disparou, não no prédio atrás: a melhor da rajada é a dele nítido.
        val sharp = small?.let { subjectSharpness(it, subject) } ?: -1f
        val hash = small?.let { PhotoCheck.hash(it) } ?: 0L
        val w = small?.width ?: 0
        val h = small?.height ?: 0
        small?.recycle()
        pending.getOrPut(burstId) { ArrayList() } += Pending(target.number, target.name, uri, sharp, hash, w, h)
    }

    private fun subjectSharpness(small: Bitmap, subject: Box?): Float {
        val b = subject ?: return PhotoCheck.sharpness(small)
        val padX = (b.right - b.left) * 0.15f
        val padY = (b.bottom - b.top) * 0.05f
        val l = ((b.left - padX).coerceIn(0f, 1f) * small.width).toInt()
        val t = ((b.top - padY).coerceIn(0f, 1f) * small.height).toInt()
        val r = ((b.right + padX).coerceIn(0f, 1f) * small.width).toInt()
        val bo = ((b.bottom + padY).coerceIn(0f, 1f) * small.height).toInt()
        if (r - l < 32 || bo - t < 32) return PhotoCheck.sharpness(small)
        val crop = Bitmap.createBitmap(small, l, t, r - l, bo - t)
        return PhotoCheck.sharpness(crop).also { if (crop !== small) crop.recycle() }
    }

    private fun finishBurst(burstId: Int) {
        val list = pending.remove(burstId) ?: return
        val best = list.maxByOrNull { it.sharpness } ?: return
        val recent = recentSharpness.takeLast(30)
        val keep = engine.settings.keepPerBurst
        val ranked = list.sortedByDescending { it.sharpness }
        val results = list.map { p ->
            val blurry = p.sharpness >= 0 && PhotoCheck.isBlurry(p.sharpness, recent)
            // "As N mais nítidas": as outras da rajada ficam guardadas, marcadas como repetidas.
            val duplicate = p !== best && if (keep > 0) ranked.indexOf(p) >= keep else PhotoCheck.similar(p.hash, best.hash)
            Triple(p, blurry, duplicate)
        }
        list.forEach { if (it.sharpness >= 0) recentSharpness += it.sharpness }
        while (recentSharpness.size > 60) recentSharpness.removeAt(0)
        val sendRejected = prefs.getBoolean("sendRejected", false)
        val readBibs = prefs.getBoolean("bibs", true)
        var burstBibs: List<String> = emptyList()
        for ((p, blurry, duplicate) in results) {
            val issues = (if (blurry) PhotoCheck.BLURRY else 0) or (if (duplicate) PhotoCheck.DUPLICATE else 0)
            // Número de peito: lido nas fotos que valem (a melhor da rajada); as repetidas herdam.
            if (readBibs && (issues == 0 || burstBibs.isEmpty())) {
                val read = runCatching {
                    PhotoStore.readBytes(this, p.uri)?.let { PhotoStore.decodePreview(it, 2000) }?.let { b -> bibReader.read(b).also { b.recycle() } }
                }.getOrNull().orEmpty()
                if (read.isNotEmpty()) burstBibs = read
            }
            val bibs = burstBibs
            val photo = SessionPhoto(p.number, p.name).apply {
                this.bibs = bibs
                original = p.uri
                sharpness = p.sharpness
                hash = p.hash
                this.issues = issues
            }
            main.post {
                synchronized(session) { session.photos += photo }
                report.shots += AutoReport.Shot(burstId, blurry, duplicate)
                saveSession()
            }
            if (issues == 0 || sendRejected) send(p, bibs)
            if (bibs.isNotEmpty()) main.post { lastBibs = bibs }
        }
    }

    private fun filters() = CabineFilters.ALL + presets.all().map { CabineFilters.Filter("preset:${it.file}", it.preset.name, it.preset) }

    /**
     * O preset do Auto. Sem escolha própria, vale o preset ativo do modo fotógrafo: quem já importou
     * o preset do Lightroom lá não precisa escolher de novo aqui.
     */
    private fun presetId(): String = prefs.getString("preset", null)
        ?: presets.activeFile?.let { "preset:$it" }
        ?: "original"

    private fun selectedFilter() = presetId().let { id -> filters().firstOrNull { it.id == id } }

    private fun selectedLook() = selectedFilter()?.let { CabineFilters.look(it) }

    /** Nome do preset para o painel (lido do disco só quando a escolha muda, não a cada 2 s). */
    private var presetLabel: String? = null

    private fun refreshPresetLabel() {
        presetLabel = selectedFilter()?.takeIf { it.id != "original" }?.name
        updateState()
    }

    private fun send(p: Pending, bibs: List<String>) {
        val banlekOn = prefs.getBoolean("banlek", false) && banlek.settings.ready
        val driveOn = prefs.getBoolean("drive", false)
        val fotopOn = prefs.getBoolean("fotop", false)
        val name = Bibs.fileName(bibs, FotopExport.fileName(session.name, session.created, p.number))
        val look = selectedLook()
        // Sem envio ligado e sem preset, nada a fazer; com preset, a foto sai com ele em "Com preset".
        if (!banlekOn && !driveOn && !fotopOn && look == null) return
        var bytes: ByteArray? = null
        var uri = p.uri
        if (look != null) {
            val full = PhotoStore.readBytes(this, p.uri)?.let { PhotoStore.decodePreview(it, EXPORT_PX) }
            val out = full?.let { look.apply(it).also { o -> if (o !== it) it.recycle() } }
            bytes = out?.let { ByteArrayOutputStream().also { o -> it.compress(Bitmap.CompressFormat.JPEG, 92, o) }.toByteArray() }
            out?.recycle()
            bytes?.let { PhotoStore.saveJpegBytes(this, "${session.folder}/Com preset", name, it) }?.let { uri = it }
        }
        if (banlekOn) {
            banlek.enqueue("auto/${session.id}/${p.number}", name, uri, bytes)
            main.post { report.uploads["Banlek"] = (report.uploads["Banlek"] ?: 0) + 1 }
        }
        val data by lazy { bytes ?: PhotoStore.readBytes(this, p.uri) }
        if (driveOn) data?.let { PhotoStore.saveJpegBytes(this, LiveTarget.DRIVE.folderFor(session.name), name, it) }
            ?.also { main.post { report.uploads["Drive"] = (report.uploads["Drive"] ?: 0) + 1 } }
        if (fotopOn) data?.let { PhotoStore.saveJpegBytes(this, LiveTarget.FOTOP.folder, name, it) }
            ?.also { main.post { report.uploads["Fotop"] = (report.uploads["Fotop"] ?: 0) + 1 } }
    }

    // --- Log de decisões -----------------------------------------------------------------------

    private fun onEvent(e: AutoEvent) {
        report.add(e)
        when (e.kind) {
            AutoEvent.Kind.TEST_FIRE -> if (::lineView.isInitialized) lineView.flash(test = true)
            AutoEvent.Kind.STOP -> {
                wake()
                showBanner("Revela Auto parou: ${e.detail}. Resolva e toque em ARMAR de novo.")
                alarm()
            }
            else -> {}
        }
        if (e.kind in setOf(AutoEvent.Kind.ARM, AutoEvent.Kind.ARM_TEST, AutoEvent.Kind.DISARM, AutoEvent.Kind.STOP, AutoEvent.Kind.CAPTURE_ERROR)) {
            DiagLog.add("auto: ${e.kind.label}${if (e.detail.isNotEmpty()) " (${e.detail})" else ""}")
        }
        val file = File(filesDir, "auto/${session.id}.csv")
        val wall = System.currentTimeMillis()
        logWriter.execute {
            runCatching {
                file.parentFile?.mkdirs()
                if (!file.exists()) file.writeText("hora;evento;pessoa;detalhe\n")
                file.appendText("${SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(wall))};${e.kind.name};${e.track};${e.detail.replace(';', ',')}\n")
            }
        }
    }

    private fun alarm() = runCatching {
        ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90).apply {
            startTone(ToneGenerator.TONE_PROP_BEEP2, 600)
            main.postDelayed({ release() }, 900)
        }
    }

    // --- Estado na tela e parada segura --------------------------------------------------------

    private val tick = object : Runnable {
        override fun run() {
            if (isDestroyed) return
            safety()
            updateState()
            autoDim()
            main.postDelayed(this, 2000)
        }
    }

    private fun reading(): AutoSafety.Reading {
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }?.let { it / 10f }
        val thermal = (getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus
        val free = runCatching { StatFs(filesDir.path).availableBytes }.getOrDefault(-1L)
        return AutoSafety.Reading(if (level >= 0) level * 100 / scale else -1, plugged, temp, thermal, free, queueWaiting())
    }

    private fun queueWaiting(): Int {
        val c = runCatching { banlek.queue.counts() }.getOrDefault(emptyMap())
        return (c[BanlekState.WAITING] ?: 0) + (c[BanlekState.RETRY] ?: 0) + (c[BanlekState.SENDING] ?: 0) + pendingJobs.get()
    }

    private var lastReading: AutoSafety.Reading? = null

    private fun safety() {
        val r = reading()
        lastReading = r
        val result = AutoSafety.check(r)
        lastWarnings = result.warnings + listOfNotNull("pouca luz para essa velocidade: suba o ISO máximo".takeIf { camera?.tooDark == true })
        if (result.stop != null && engine.armed) engine.stop(SystemClock.elapsedRealtime(), result.stop)
    }

    private fun network(): String {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val c = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "sem rede"
        return when {
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "dados móveis"
            else -> "rede"
        }
    }

    private fun updateState() {
        if (!::statePill.isInitialized) return
        val now = SystemClock.elapsedRealtime()
        val state = engine.state
        val (color, bg) = when (state) {
            AutoState.DISARMED -> Palette.TEXT to 0xFF3A3A3A.toInt()
            AutoState.ARMED, AutoState.CAPTURING -> Palette.BACKGROUND to Palette.GREEN
            AutoState.TEST -> Palette.BACKGROUND to 0xFF6FA8FF.toInt()
            AutoState.COOLDOWN -> Palette.BACKGROUND to Palette.GOLD
            AutoState.STOPPED -> Palette.BACKGROUND to Palette.RED
        }
        val left = engine.cooldownLeft(now)
        statePill.text = (if (state == AutoState.COOLDOWN) "${state.label} ${"%.1f".format(Locale.US, left / 1000f)} s" else state.label).uppercase()
        statePill.setTextColor(color)
        statePill.background = ui.rounded(bg, 14)
        val crosses = report.count(AutoEvent.Kind.CROSS)
        counters.text = "${photosSaved.get()} fotos · $crosses cruzamentos · ${engine.sessionShots}/${engine.settings.maxPerSession}" +
            if (report.manualCount > 0) " · ${report.manualCount} contados" else ""
        val r = lastReading
        status.text = listOfNotNull(
            if (camera == null || caps == null) "câmera fechada" else "${if (detector == Detector.PERSON) "pessoas" else "movimento"} $fps qps",
            engine.leadMs.takeIf { it > 0 }?.let { "antecipa $it ms" },
            "fila ${queueWaiting()}",
            r?.takeIf { it.batteryPercent >= 0 }?.let { "bateria ${it.batteryPercent}%${if (it.charging) " carregando" else ""}" },
            r?.batteryTempC?.let { "${it.toInt()} °C" },
            r?.freeBytes?.takeIf { it >= 0 }?.let { "${it / (1024 * 1024 * 1024)} GB livres" },
            network(),
            presetLabel?.let { "preset $it" },
        ).joinToString(" · ")
        warnings.text = lastWarnings.joinToString(" · ")
        warnings.visibility = if (lastWarnings.isEmpty()) View.GONE else View.VISIBLE
        val armed = engine.armed
        armButton.text = if (armed) "DESARMAR" else "ARMAR"
        armButton.background = ui.ripple(ui.rounded(if (armed) Palette.RED else Palette.GREEN, 32), 32)
        testChip.text = if (testMode) "Modo teste: ligado" else "Modo teste: desligado"
        testChip.background = ui.rounded(if (testMode) 0xFF6FA8FF.toInt() else 0xCC000000.toInt(), 18, if (testMode) null else Palette.STROKE)
        testChip.setTextColor(if (testMode) Palette.BACKGROUND else Palette.TEXT2)
        manualButton.visibility = if (prefs.getBoolean("manualCount", false)) View.VISIBLE else View.GONE
        manualButton.text = "+1 real (${report.manualCount})"
    }

    private fun showBanner(text: String) {
        if (!::banner.isInitialized) return
        bannerText.text = text
        banner.visibility = View.VISIBLE
    }

    private fun hideBanner() {
        if (::banner.isInitialized && engine.state != AutoState.STOPPED) banner.visibility = View.GONE
    }

    // --- Tela apagada enquanto armado ----------------------------------------------------------

    /**
     * Armado e sem ninguém mexer por [DIM_AFTER_MS]: a tela fica preta, com o brilho no mínimo e
     * só um resumo pequeno. A tela é o que mais esquenta e gasta bateria no tripé ao sol. A
     * detecção e as fotos continuam iguais. Um toque acende (e não aperta nada por baixo).
     */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        lastTouch = SystemClock.elapsedRealtime()
        if (dimmed) {
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP) wake()
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun autoDim() {
        if (!::dimView.isInitialized) return
        val now = SystemClock.elapsedRealtime()
        if (dimmed && !engine.armed) wake()
        // Na contagem manual do teste de campo a tela fica acesa (o botão "+1 real" precisa responder no primeiro toque).
        if (!dimmed && engine.armed && prefs.getBoolean("dim", true) && !prefs.getBoolean("manualCount", false) && now - lastTouch >= DIM_AFTER_MS) dim()
        if (dimmed) {
            val ago = if (lastPhotoAt > 0) " · última foto há ${AutoReport.duration(now - lastPhotoAt)}" else ""
            dimText.text = "${engine.state.label.uppercase()} · ${photosSaved.get()} fotos$ago" +
                (if (lastBibs.isNotEmpty()) " · ${Bibs.label(lastBibs)}" else "") +
                (lastReading?.let { r -> "\nbateria ${r.batteryPercent}% · ${r.batteryTempC?.toInt() ?: "?"} °C" } ?: "") +
                "\n\nToque para acender"
        }
    }

    private fun dim() {
        dimmed = true
        dimView.visibility = View.VISIBLE
        window.attributes = window.attributes.apply { screenBrightness = 0.01f }
    }

    private fun wake() {
        dimmed = false
        lastTouch = SystemClock.elapsedRealtime()
        if (::dimView.isInitialized) dimView.visibility = View.GONE
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }

    // --- Armar ---------------------------------------------------------------------------------

    private fun toggleArm() {
        val now = SystemClock.elapsedRealtime()
        if (engine.armed) {
            engine.disarm(now)
            updateState()
            offerLineTip()
            return
        }
        if (!license.state().active) {
            askForKey()
            return
        }
        if (camera == null || caps == null) {
            Toast.makeText(this, "A câmera ainda não abriu.", Toast.LENGTH_LONG).show()
            return
        }
        if (lineView.editing) setEditing(false)
        banner.visibility = View.GONE
        lastTouch = now
        engine.arm(now, testMode)
        updateState()
    }

    /** Ao desarmar: se outra linha pegaria bem mais gente do que passou, avisa. */
    private fun offerLineTip() {
        val tip = engine.advisor.suggest(engine.settings) ?: return
        if (tip.people < 3 || tip.caught < tip.currentCaught + 2) return
        AlertDialog.Builder(this)
            .setTitle("Dá para pegar mais gente")
            .setMessage(
                "Passaram ${tip.people} pessoas. Com a linha onde está, ${tip.currentCaught} seriam fotografadas inteiras e grandes. " +
                    "Com a linha que o Revela sugere, ${tip.caught}. Quer usar a sugerida? Dá para ajustar depois em Linha.",
            )
            .setPositiveButton("Usar a sugerida") { _, _ -> applyLineTip(tip) }
            .setNegativeButton("Deixar como está", null)
            .show()
    }

    private fun applyLineTip(tip: LineAdvisor.Suggestion) {
        saveSettings(engine.settings.copy(line = tip.line))
        Toast.makeText(this, "Linha nova: pega ${tip.caught} de ${tip.people} pessoas que passaram.", Toast.LENGTH_LONG).show()
    }

    /** O botão SUGERIR da edição da linha. */
    private fun suggestLine() {
        val tip = engine.advisor.suggest(engine.settings)
        if (tip == null || tip.people < 2) {
            Toast.makeText(this, "Arme no modo teste e deixe passar alguns atletas: o Revela aprende por onde eles vêm e sugere a linha.", Toast.LENGTH_LONG).show()
            return
        }
        if (tip.caught <= tip.currentCaught) {
            Toast.makeText(this, "A linha atual já é a melhor para as ${tip.people} pessoas que passaram (${tip.currentCaught} pegas).", Toast.LENGTH_LONG).show()
            return
        }
        applyLineTip(tip)
    }

    private fun setEditing(on: Boolean) {
        if (on && engine.armed) {
            Toast.makeText(this, "Desarme para mudar a linha e a zona.", Toast.LENGTH_SHORT).show()
            return
        }
        lineView.editing = on
        editBar.visibility = if (on) View.VISIBLE else View.GONE
        // A ponta B costuma ficar embaixo: some com os botões de baixo enquanto ajusta.
        bottomBar.visibility = if (on) View.GONE else View.VISIBLE
    }

    // --- Tela ----------------------------------------------------------------------------------

    private fun dp(v: Int) = ui.dp(v)

    private val portrait get() = prefs.getBoolean("portrait", true)

    /** Em pé (o normal para atleta) ou deitado. Recria a tela, que volta desarmada. */
    private fun rotate() {
        if (engine.armed) {
            Toast.makeText(this, "Desarme para girar.", Toast.LENGTH_SHORT).show()
            return
        }
        val next = !portrait
        prefs.edit().putBoolean("portrait", next).apply()
        requestedOrientation = if (next) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    }

    private fun buildUi() {
        surfaceView = SurfaceView(this).apply {
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(h: SurfaceHolder) {
                    surfaceReady = true
                    openCamera()
                }

                override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, height: Int) {
                    surfaceSize = android.util.Size(w, height)
                    val p = camera?.caps?.previewSize
                    if (waitingForSurface && p != null && p.width == w && p.height == height) startCamera()
                }

                override fun surfaceDestroyed(h: SurfaceHolder) {
                    surfaceReady = false
                    surfaceSize = null
                    camera?.close()
                    camera = null
                }
            })
        }
        lineView = AutoOverlay(this).apply {
            settings = engine.settings
            onChange = { saveSettings(it) }
        }
        preview = AspectFrame(this).apply {
            val r = if (prefs.getBoolean("classicRatio", false)) AutoCamera.CLASSIC else AutoCamera.WIDE
            aspect = if (portrait) 1f / r else r
            addView(surfaceView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(lineView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        statePill = ui.text("", 12f, Palette.TEXT, bold = true).apply { setPadding(dp(12), dp(5), dp(12), dp(5)); letterSpacing = 0.06f }
        counters = ui.text("", 13f, Palette.TEXT, bold = true)
        status = ui.text("", 11f, Palette.TEXT2)
        warnings = ui.text("", 12f, Palette.GOLD, bold = true)
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = ui.rounded(0xB3000000.toInt(), 16)
            addView(LinearLayout(this@AutoActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(statePill)
                addView(counters, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
            })
            addView(status, ui.wrap(4))
            addView(warnings, ui.wrap(2))
        }
        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = ui.rounded(0x99000000.toInt(), 18)
            addView(sideButton(R.drawable.ic_directions_run, "Perfil") { chooseProfile() })
            addView(sideButton(R.drawable.ic_crop, "Linha") { setEditing(!lineView.editing) })
            addView(sideButton(R.drawable.ic_screen_rotation, if (portrait) "Deitar" else "Em pé") { rotate() })
            addView(sideButton(R.drawable.ic_tune, "Disparo") { showTriggerSettings() })
            addView(sideButton(R.drawable.ic_photo_camera, "Câmera") { showCameraSettings() })
            addView(sideButton(R.drawable.ic_upload_file, "Envios") { showUploadSettings() })
            addView(sideButton(R.drawable.ic_filter_list, "Relatório") { showReport() })
            addView(sideButton(R.drawable.ic_more_vert, "Mais") { showMore() })
        }
        armButton = ui.text("ARMAR", 20f, Palette.BACKGROUND, bold = true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.1f
            isClickable = true
            contentDescription = "Armar ou desarmar o disparo automático"
            setOnClickListener { toggleArm() }
        }
        testChip = ui.text("", 13f, Palette.TEXT2, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            isClickable = true
            setOnClickListener {
                testMode = !testMode
                if (engine.armed) engine.arm(SystemClock.elapsedRealtime(), testMode)
                updateState()
            }
        }
        manualButton = ui.text("", 13f, Palette.BACKGROUND, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = ui.rounded(Palette.GOLD, 18)
            isClickable = true
            setOnClickListener {
                report.manualCount++
                updateState()
            }
        }
        // Em pé, a tela é estreita: ARMAR em cima e o modo teste embaixo.
        bottomBar = LinearLayout(this).apply {
            orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            if (portrait) {
                addView(armButton, LinearLayout.LayoutParams(dp(220), dp(64)))
                addView(LinearLayout(this@AutoActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    addView(testChip)
                    addView(manualButton, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(10) })
                }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(10) })
            } else {
                addView(testChip)
                addView(armButton, LinearLayout.LayoutParams(dp(220), dp(64)).apply { marginStart = dp(14); marginEnd = dp(14) })
                addView(manualButton)
            }
        }
        bannerText = ui.text("", 14f, Palette.TEXT, bold = true)
        banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(12), dp(12))
            background = ui.rounded(0xEE7A1F1F.toInt(), 16, Palette.RED)
            visibility = View.GONE
            addView(bannerText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(ui.text("OK", 14f, Palette.TEXT, bold = true).apply {
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener { banner.visibility = View.GONE }
            })
        }
        editBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(10), dp(10))
            background = ui.rounded(0xEE242424.toInt(), 16, Palette.GOLD_DEEP)
            visibility = View.GONE
            addView(ui.text("Arraste A e B para mover a linha. SUGERIR põe a linha onde passou mais gente (no teste).", 13f, Palette.TEXT), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(ui.text("SUGERIR", 14f, Palette.TEXT, bold = true).apply {
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener { suggestLine() }
            })
            addView(ui.text("PRONTO", 14f, Palette.GOLD, bold = true).apply {
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener { setEditing(false) }
            })
        }
        dimText = ui.text("", 13f, 0xFF5A5A5A.toInt()).apply { gravity = Gravity.CENTER }
        dimView = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            visibility = View.GONE
            addView(dimText, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(preview, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
            addView(top, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { topMargin = dp(10); marginStart = dp(10); marginEnd = dp(110) })
            addView(side, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(10) })
            addView(bottomBar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { bottomMargin = dp(18); if (portrait) marginEnd = dp(96) })
            addView(banner, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP).apply { topMargin = dp(86); marginStart = dp(16); marginEnd = dp(110) })
            // No meio, em cima: as pontas da linha e os cantos da zona ficam livres para arrastar.
            addView(dimView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(editBar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP).apply { topMargin = dp(100); marginStart = dp(16); marginEnd = dp(110) })
        })
        updateState()
    }

    private fun sideButton(icon: Int, label: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(4), dp(6), dp(4), dp(6))
        isClickable = true
        contentDescription = label
        background = ui.ripple(null, 12)
        setOnClickListener { onClick() }
        addView(ui.icon(icon, Palette.TEXT, 24), LinearLayout.LayoutParams(dp(24), dp(24)))
        addView(ui.text(label, 10f, Palette.TEXT2).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(64), WRAP_CONTENT).apply { topMargin = dp(2) })
    }

    // --- Ajustes (diálogos) --------------------------------------------------------------------

    private fun sheet(title: String, build: LinearLayout.() -> Unit, onClose: () -> Unit = {}) {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(4), dp(22), dp(12))
            build()
        }
        openSheet = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(ScrollView(this).apply { addView(column) })
            .setPositiveButton("Fechar", null)
            .setOnDismissListener { onClose(); updateState() }
            .show()
    }

    private var openSheet: AlertDialog? = null
    private var updateBurstNote: () -> Unit = {}

    // --- Preset do Lightroom -------------------------------------------------------------------

    private fun importPresets() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_PRESETS)
    }

    @Deprecated("startActivityForResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PRESETS || resultCode != RESULT_OK || data == null) return
        val uris = data.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } } ?: listOfNotNull(data.data)
        worker.execute {
            var failed = 0
            val found = ArrayList<PresetLibrary.Entry>()
            for (uri in uris) {
                val bytes = PhotoStore.readBytes(this, uri)
                val got = bytes?.let { runCatching { presets.import(displayName(uri), it) }.getOrNull() }.orEmpty()
                if (got.isEmpty()) failed++ else found += got
            }
            main.post {
                val last = found.lastOrNull()
                // O último importado já fica escolhido para as próximas fotos.
                last?.let { prefs.edit().putString("preset", "preset:${it.file}").apply(); refreshPresetLabel() }
                val message = when {
                    last == null -> "Não reconheci como preset do Lightroom (.xmp, .lrtemplate, .dng ou .zip)."
                    found.size == 1 -> "Preset \"${last.preset.name}\" importado e escolhido: as próximas fotos já saem com ele."
                    else -> "${found.size} presets importados. Escolhido: \"${last.preset.name}\"."
                } + if (last != null && failed > 0) " $failed arquivo(s) não reconhecido(s)." else ""
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                if (last != null) {
                    DiagLog.add("auto: preset importado ${last.preset.name}")
                    openSheet?.dismiss()
                    showUploadSettings()
                }
            }
        }
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "preset"


    private fun LinearLayout.heading(text: String) = addView(ui.text(text, 14f, Palette.GOLD, bold = true), ui.wrap(16))
    private fun LinearLayout.note(text: String, color: Int = Palette.TEXT3) = addView(ui.text(text, 12f, color), ui.wrap(4))

    /** Controle deslizante de [min] a [max] passos; [label] mostra o valor. */
    private fun LinearLayout.slider(steps: Int, value: Int, label: (Int) -> String, onChange: (Int) -> Unit) {
        val text = ui.text(label(value), 13f, Palette.TEXT)
        addView(text, ui.wrap(10))
        addView(SeekBar(this@AutoActivity).apply {
            max = steps
            progress = value
            ui.styleSlider(this)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                    text.text = label(p)
                    if (fromUser) onChange(p)
                }

                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }, ui.wrap(2))
    }

    private fun LinearLayout.choice(options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val views = ArrayList<TextView>()
        options.forEachIndexed { i, o ->
            views += ui.text(o, 14f, Palette.TEXT).apply {
                setPadding(dp(12), dp(10), dp(12), dp(10))
                isClickable = true
                setOnClickListener {
                    views.forEachIndexed { j, v -> v.background = ui.rounded(if (j == i) 0x33E9B45A else 0x00000000, 10, if (j == i) Palette.GOLD else null) }
                    onPick(i)
                }
                background = ui.rounded(if (i == selected) 0x33E9B45A else 0x00000000, 10, if (i == selected) Palette.GOLD else null)
            }
            addView(views.last(), ui.wrap(4))
        }
    }

    private fun LinearLayout.toggle(text: String, on: Boolean, onChange: (Boolean) -> Unit) =
        addView(android.widget.Switch(this@AutoActivity).apply {
            this.text = text
            isChecked = on
            setTextColor(Palette.TEXT)
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }, ui.wrap(8))

    private fun chooseProfile() {
        if (engine.armed) {
            Toast.makeText(this, "Desarme para trocar o perfil.", Toast.LENGTH_SHORT).show()
            return
        }
        val profiles = AutoProfile.values()
        AlertDialog.Builder(this)
            .setTitle("Perfil")
            .setItems(profiles.map { "${it.title}\n${it.hint}" }.toTypedArray()) { _, i ->
                val p = profiles[i]
                saveSettings(p.settings)
                prefs.edit().putString("profile", p.name).putLong("minShutter", p.minShutter).apply()
                camera?.controls?.minShutterNs = p.minShutter
                camera?.update()
                Toast.makeText(this, "${p.title}: confira a linha na tela e ajuste se precisar.", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showTriggerSettings() {
        if (engine.armed) {
            Toast.makeText(this, "Desarme para mudar o disparo.", Toast.LENGTH_SHORT).show()
            return
        }
        var s = engine.settings
        sheet("Disparo", {
            heading("Detecção")
            choice(Detector.values().map { it.label }, detector.ordinal) { i ->
                detector = Detector.values()[i]
                prefs.edit().putString("detector", detector.name).apply()
                camera?.controls?.needsNv21 = detector == Detector.PERSON
                motion.reset()
            }
            note("Pessoas (recomendado): acha cada atleta, mesmo em grupo, e ignora árvore, sombra e carro. Movimento: só para celular que não aguenta o de pessoas; dispara com folha ao vento e junta quem passa junto numa caixa só.")
            slider(100, (prefs.getFloat("sensitivity", 0.5f) * 100).toInt(), { "Sensibilidade do movimento: $it%" }) {
                motion.sensitivity = it / 100f
                prefs.edit().putFloat("sensitivity", it / 100f).apply()
            }
            heading("Quem conta")
            slider(90, (s.minHeight * 100).toInt(), { "Tamanho mínimo da pessoa: $it% da altura" }) { s = s.copy(minHeight = it / 100f) }
            slider(100, (s.minConfidence * 100).toInt(), { "Confiança mínima: $it%" }) { s = s.copy(minConfidence = it / 100f) }
            heading("O que cruza a linha")
            choice(listOf("Os pés (corrida, chegada)", "O centro do corpo (salto: crossfit, beach tennis)"), if (s.feet) 0 else 1) { s = s.copy(feet = it == 0) }
            note("Pés: quem vem de frente para o celular cresce na imagem e o centro do corpo quase não anda; os pés andam. Use a linha deitada atravessando a pista.")
            heading("Sentido")
            choice(Direction.values().map { it.label }, s.direction.ordinal) { s = s.copy(direction = Direction.values()[it]) }
            note("A seta dourada na linha mostra o sentido que dispara.")
            heading("Fotos")
            slider(MAX_BURST - 1, s.burst - 1, { "Rajada: ${it + 1} foto(s) por disparo" }) { s = s.copy(burst = it + 1); updateBurstNote() }
            heading("Tempo entre as fotos da rajada")
            choice(BURST_INTERVALS.map { if (it == 0) "O mais rápido que o celular faz" else "$it ms (${"%.1f".format(Locale.US, 1000f / it)} fotos/s)" },
                BURST_INTERVALS.indexOf(s.burstIntervalMs).coerceAtLeast(0)) { s = s.copy(burstIntervalMs = BURST_INTERVALS[it]); updateBurstNote() }
            heading("De cada rajada, enviar")
            choice(KEEP_OPTIONS.map { if (it == 0) "Todas as nítidas e diferentes" else if (it == 1) "Só a mais nítida" else "As $it mais nítidas" },
                KEEP_OPTIONS.indexOf(s.keepPerBurst).coerceAtLeast(0)) { s = s.copy(keepPerBurst = KEEP_OPTIONS[it]); updateBurstNote() }
            val burstNote = ui.text("", 12f, Palette.TEXT3)
            addView(burstNote, ui.wrap(6))
            updateBurstNote = {
                val span = if (s.burstIntervalMs > 0) "${s.burstIntervalMs * (s.burst - 1)} ms" else "uns ${s.burst * 70} ms (depende do celular)"
                burstNote.text = "A rajada cobre $span. Todas ficam guardadas na sessão; " +
                    (if (s.keepPerBurst == 0) "vão para a venda as nítidas que não forem repetidas." else "vão para a venda as ${minOf(s.keepPerBurst, s.burst)} mais nítidas no atleta.") +
                    " Espaçar 100 a 150 ms pega momentos diferentes da passada; o mais rápido pega o mesmo instante e deixa escolher a mais nítida."
            }
            updateBurstNote()
            slider(100, (s.cooldownMs / 100).toInt(), { "Pausa entre disparos: ${"%.1f".format(Locale.US, it / 10f)} s" }) { s = s.copy(cooldownMs = it * 100L) }
            note("Em grupo ninguém fica sem foto: quem cruza durante a rajada ou a pausa ganha a sua assim que a câmera fica livre, se ainda estiver inteiro na imagem.")
            slider(599, s.maxPerMinute - 1, { "Máximo por minuto: ${it + 1} fotos" }) { s = s.copy(maxPerMinute = it + 1) }
            slider(99, (s.maxPerSession / 100 - 1).coerceAtLeast(0), { "Máximo na sessão: ${(it + 1) * 100} fotos" }) { s = s.copy(maxPerSession = (it + 1) * 100) }
        }, onClose = { saveSettings(s) })
    }

    private fun showCameraSettings() {
        val cam = camera
        val k = caps
        if (cam == null || k == null) {
            Toast.makeText(this, "A câmera ainda não abriu.", Toast.LENGTH_SHORT).show()
            return
        }
        val c = cam.controls
        sheet("Câmera", {
            heading("Lente")
            val lenses = cam.lenses()
            choice(lenses.map { it.label }, lenses.indexOfFirst { it.id == k.id }.coerceAtLeast(0)) { i ->
                if (lenses[i].id != k.id) {
                    if (engine.armed) engine.disarm(SystemClock.elapsedRealtime())
                    prefs.edit().putString("lens", lenses[i].id).apply()
                    camera?.close()
                    camera = null
                    caps = null
                    main.postDelayed({ openCamera() }, 400)
                }
            }
            if (lenses.size <= 1) note("O Android só mostra uma câmera traseira para outros apps neste aparelho; as outras lentes entram pelo zoom, se ele permitir.")
            heading("Proporção da foto")
            val classic = prefs.getBoolean("classicRatio", false)
            choice(listOf(if (portrait) "9:16 (story, Reels, celular)" else "16:9", if (portrait) "3:4 (sensor inteiro)" else "4:3 (sensor inteiro)"), if (classic) 1 else 0) { i ->
                if ((i == 1) != prefs.getBoolean("classicRatio", false)) {
                    if (engine.armed) engine.disarm(SystemClock.elapsedRealtime())
                    prefs.edit().putBoolean("classicRatio", i == 1).apply()
                    camera?.close()
                    camera = null
                    caps = null
                    main.postDelayed({ openCamera() }, 400)
                }
            }
            note("9:16 corta em cima e embaixo do sensor (é o que o próprio celular faz no modo 16:9); 3:4 usa o sensor inteiro, com mais resolução.")
            heading("Zoom")
            val zr = k.zoomRange
            if (zr.upper <= zr.lower + 0.01f) note("Este aparelho não permite zoom para outros apps.", Palette.RED)
            else {
                val steps = ((zr.upper - zr.lower) * 10).toInt()
                slider(steps, ((c.zoom - zr.lower) * 10).toInt().coerceIn(0, steps), { "Zoom: ${"%.1f".format(Locale.US, zr.lower + it / 10f)}×" }) {
                    c.zoom = zr.lower + it / 10f
                    saveControls()
                }
                note(if (k.opticalZoom) "Zoom do sistema: o aparelho troca de lente sozinho quando há tele ou grande-angular (${"%.1f".format(Locale.US, zr.lower)}× a ${"%.0f".format(Locale.US, zr.upper)}×)." else "Só zoom digital (corta a imagem): perde resolução.")
            }
            heading("Foco")
            if (!k.canFocus) note("Esta lente tem foco fixo: não dá para travar.", Palette.RED)
            else {
                toggle("Foco travado (não procura de novo)", c.focusLocked) {
                    c.focusLocked = it
                    saveControls()
                }
                note(if (k.canLockFocusExactly) "Trava na distância em que está agora. Mire no ponto da linha antes de travar." else "Este aparelho não permite foco manual: a trava segura o último foco, mas pode variar.")
            }
            heading("Exposição")
            if (k.evRange.upper > k.evRange.lower) {
                val span = k.evRange.upper - k.evRange.lower
                slider(span, c.ev - k.evRange.lower, { "Compensação: ${"%+.1f".format(Locale.US, (k.evRange.lower + it) * k.evStep)} EV" }) {
                    c.ev = k.evRange.lower + it
                    saveControls()
                }
            } else note("Este aparelho não permite compensar a exposição.", Palette.RED)
            if (!k.manualSensor || k.isoRange == null || k.exposureRange == null) {
                note("Velocidade mínima e ISO máximo: este aparelho não dá controle manual da câmera para outros apps (sem MANUAL_SENSOR). Fica no automático do celular, que pode usar velocidade lenta com pouca luz.", Palette.RED)
            } else {
                toggle("Prioridade de velocidade (congelar o movimento)", c.shutterPriority) {
                    c.shutterPriority = it
                    saveControls()
                }
                val speeds = listOf(250, 500, 640, 1000, 1600, 2000, 4000).filter { 1_000_000_000L / it >= k.exposureRange.lower }
                note("Velocidade mínima:")
                choice(speeds.map { "1/$it s" }, speeds.indexOfFirst { 1_000_000_000L / it == c.minShutterNs }.coerceAtLeast(0)) {
                    c.minShutterNs = 1_000_000_000L / speeds[it]
                    saveControls()
                }
                val isos = listOf(800, 1600, 3200, 6400, 12800).filter { it <= k.isoRange.upper }.ifEmpty { listOf(k.isoRange.upper) }
                note("ISO máximo (o aparelho vai até ${k.isoRange.upper}):")
                choice(isos.map { "ISO $it" }, isos.indexOf(c.maxIso).coerceAtLeast(0)) {
                    c.maxIso = isos[it]
                    saveControls()
                }
            }
            heading("Balanço de branco")
            val names = mapOf(
                CaptureRequest.CONTROL_AWB_MODE_AUTO to "Automático", CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT to "Sol",
                CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT to "Nublado", CaptureRequest.CONTROL_AWB_MODE_SHADE to "Sombra",
                CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT to "Fluorescente", CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT to "Incandescente",
            )
            val modes = names.keys.filter { it in k.awbModes }
            if (modes.size <= 1) note("Este aparelho só tem o balanço de branco automático.", Palette.RED)
            else choice(modes.map { names[it]!! }, modes.indexOf(c.awb).coerceAtLeast(0)) {
                c.awb = modes[it]
                saveControls()
            }
            heading("RAW (DNG)")
            note(
                if (k.raw) "O aparelho grava RAW, mas o Revela Auto salva só JPEG nesta versão: RAW deixa a rajada lenta e esquenta o celular. Vamos liberar depois de testar por aparelho."
                else "Este aparelho não grava RAW para outros apps. O Revela Auto salva JPEG em qualidade alta.",
            )
            heading("Sobre esta câmera")
            note("Foto ${k.jpegSize.width}×${k.jpegSize.height} · nível ${k.levelName} · rajada rápida: ${if (k.burst) "sim" else "não garantida"}")
        })
    }

    private fun showUploadSettings() {
        val filters = filters()
        sheet("Envios e preset", {
            heading("Preset em cada foto")
            choice(filters.map { it.name }, filters.indexOfFirst { it.id == presetId() }.coerceAtLeast(0)) {
                prefs.edit().putString("preset", filters[it].id).apply()
                refreshPresetLabel()
            }
            addView(ui.row(R.drawable.ic_upload_file, "Importar preset do Lightroom (.xmp, .zip, .dng)…") { importPresets() }, ui.matchWidth(48, 8))
            note("O preset importado já fica escolhido: cada foto boa sai com ele na pasta \"Com preset\" da sessão, e é essa versão que vai para a Banlek, o Drive e a Fotop. O original fica sempre guardado. Os presets importados no modo fotógrafo e na Cabine também aparecem aqui.")
            heading("Para onde vai")
            val st = banlek.settings
            toggle("Banlek: álbum ${st.album.ifBlank { "(sem álbum)" }}", prefs.getBoolean("banlek", false)) { on ->
                if (on && !st.ready) Toast.makeText(this@AutoActivity, "Configure o álbum da Banlek no modo fotógrafo (Upload em tempo real) ou nos ajustes da Cabine.", Toast.LENGTH_LONG).show()
                prefs.edit().putBoolean("banlek", on).apply()
            }
            toggle("Google Drive (pasta do DriveSync › ${LiveTarget.eventFolder(session.name)})", prefs.getBoolean("drive", false)) { prefs.edit().putBoolean("drive", it).apply() }
            toggle("Fotop (pasta “${LiveTarget.FOTOP.folder}”)", prefs.getBoolean("fotop", false)) { prefs.edit().putBoolean("fotop", it).apply() }
            heading("Número de peito")
            toggle("Ler o número de peito de cada foto", prefs.getBoolean("bibs", true)) { prefs.edit().putBoolean("bibs", it).apply() }
            note("Vai no começo do nome do arquivo enviado (1234_…) e na busca do modo fotógrafo e da galeria do QR. Lido no celular, sem internet.")
            heading("Seleção automática")
            toggle("Enviar também as tremidas e as repetidas da rajada", prefs.getBoolean("sendRejected", false)) { prefs.edit().putBoolean("sendRejected", it).apply() }
            note("Desligado (recomendado): de cada rajada vai a mais nítida, e as tremidas ficam só no celular.")
            heading("Sessão")
            note("Agora: ${session.name} · ${photosSaved.get()} fotos nesta abertura. Ela aparece no modo fotógrafo para revisar, vender e entregar.")
            val name = EditText(this@AutoActivity).apply {
                hint = "Nome do evento (ex.: Corrida da Ponte)"
                setSingleLine()
                setTextColor(Palette.TEXT)
                setHintTextColor(Palette.TEXT3)
            }
            addView(name, ui.wrap(6))
            addView(ui.row(R.drawable.ic_folder, "Começar uma sessão nova com esse nome") {
                if (engine.armed) {
                    Toast.makeText(this@AutoActivity, "Desarme antes.", Toast.LENGTH_SHORT).show()
                    return@row
                }
                saveSession(force = true)
                session = newSession(name.text.toString().ifBlank { "Auto ${SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date())}" })
                report.events.clear(); report.shots.clear(); report.latencies.clear(); report.uploads.clear(); report.manualCount = 0
                photosSaved.set(0)
                Toast.makeText(this@AutoActivity, "Sessão nova: ${session.name}", Toast.LENGTH_SHORT).show()
            }, ui.matchWidth(48, 8))
        })
    }

    private fun reportText(): String {
        val k = caps
        return report.text(
            SystemClock.elapsedRealtime(),
            listOf(
                "Revela Auto · relatório (${BuildConfig.VERSION_NAME})",
                "Sessão: ${session.name} · perfil ${prefs.getString("profile", null)?.let { runCatching { AutoProfile.valueOf(it).title }.getOrNull() } ?: "personalizado"}",
                "Detecção: ${detector.label}",
                "Aparelho: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}" + (k?.let { " · câmera ${it.id} ${it.levelName}, ${it.jpegSize.width}×${it.jpegSize.height}" } ?: ""),
                lastReading?.let { "Agora: bateria ${it.batteryPercent}%, ${it.batteryTempC?.toInt() ?: "?"} °C, aviso térmico ${it.thermalStatus}" } ?: "",
            ).filter { it.isNotEmpty() },
        )
    }

    private fun showReport() {
        val text = reportText()
        File(filesDir, "auto/${session.id}-relatorio.txt").runCatching { parentFile?.mkdirs(); writeText(text) }
        AlertDialog.Builder(this)
            .setTitle("Relatório de aproveitamento")
            .setView(ScrollView(this).apply {
                addView(ui.text(text, 13f, Palette.TEXT2).apply {
                    setTextIsSelectable(true)
                    setPadding(dp(22), dp(8), dp(22), dp(8))
                })
            })
            .setPositiveButton("Fechar", null)
            .setNeutralButton("Compartilhar") { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Relatório"))
            }
            .show()
    }

    private fun showMore() {
        sheet("Mais", {
            toggle("Contagem manual (botão “+1 real” para o teste de campo)", prefs.getBoolean("manualCount", false)) {
                prefs.edit().putBoolean("manualCount", it).apply()
                updateState()
            }
            note("Toque a cada cruzamento real que você vir. O relatório compara com o que o Auto fotografou.")
            toggle("Apagar a tela 15 s depois de armar", prefs.getBoolean("dim", true)) { prefs.edit().putBoolean("dim", it).apply() }
            note("Economiza bateria e esquenta bem menos ao sol. Continua detectando e fotografando; um toque acende a tela.")
            addView(ui.row(R.drawable.ic_bug_report, "Diagnóstico") { showDiagnostics() }, ui.matchWidth(48, 14))
            addView(ui.row(R.drawable.ic_key, "Chave de ativação") { askForKey() }, ui.matchWidth(48, 8))
            addView(ui.row(R.drawable.ic_photo_camera, "Trocar de modo (Revela ou Cabine)") { HomeActivity.switchMode(this@AutoActivity) }, ui.matchWidth(48, 8))
            note("Revela Auto ${BuildConfig.VERSION_NAME}. Não substitui o fotógrafo nem tem a qualidade de uma câmera profissional: serve para cobrir um ponto fixo.")
        })
    }

    private fun showDiagnostics() {
        val text = (person?.description?.takeIf { it.isNotEmpty() }?.let { "Detector: $it\n\n" } ?: "") + DiagLog.text()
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
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Diagnóstico", text))
            }
            .show()
    }

    private fun askForKey() {
        val field = EditText(this).apply {
            hint = "REVELA-…"
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Chave de ativação")
            .setMessage("Cole a sua chave do Revela. Código deste aparelho: ${license.deviceCode}")
            .setView(LinearLayout(this).apply {
                setPadding(dp(20), 0, dp(20), 0)
                addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            })
            .setPositiveButton("Ativar") { _, _ ->
                val text = field.text.toString()
                Thread {
                    val error = license.activate(text)
                    main.post { Toast.makeText(this, error ?: "Revela ativado.", Toast.LENGTH_LONG).show() }
                }.start()
            }
            .setNegativeButton("Agora não", null)
            .show()
    }

    /** Área da prévia: o maior retângulo com a proporção da câmera que cabe na tela, centralizado. */
    class AspectFrame(context: Context) : FrameLayout(context) {
        var aspect = 4f / 3f

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            var cw = w
            var ch = (w / aspect).toInt()
            if (ch > h) {
                ch = h
                cw = (h * aspect).toInt()
            }
            super.onMeasure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
        }
    }

    private companion object {
        const val REQ_CAMERA = 41
        const val EXPORT_PX = 3000
        const val DIM_AFTER_MS = 15_000L
        val BURST_INTERVALS = listOf(0, 50, 100, 150, 200, 300, 500)
        val KEEP_OPTIONS = listOf(1, 2, 3, 0)
        const val REQUEST_PRESETS = 41
    }
}
