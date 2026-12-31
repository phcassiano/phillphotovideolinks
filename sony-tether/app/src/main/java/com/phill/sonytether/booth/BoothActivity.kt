package com.phill.sonytether.booth

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioManager
import android.media.MediaActionSound
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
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
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.phill.sonytether.BrandSettings
import com.phill.sonytether.BuildConfig
import com.phill.sonytether.DiagLog
import com.phill.sonytether.GalleryServer
import com.phill.sonytether.HomeActivity
import com.phill.sonytether.LicenseManager
import com.phill.sonytether.Palette
import com.phill.sonytether.PhotoPrinting
import com.phill.sonytether.PhotoQrScreen
import com.phill.sonytether.PhotoStore
import com.phill.sonytether.Pix
import com.phill.sonytether.QrCode
import com.phill.sonytether.SalesSettings
import com.phill.sonytether.SessionNames
import com.phill.sonytether.SessionPhoto
import com.phill.sonytether.SessionStore
import com.phill.sonytether.ShootSession
import com.phill.sonytether.Ui
import com.phill.sonytether.Watermark
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Cabine de Fotos: o convidado entra, faz 4 fotos guiadas com contagem, monta a tirinha e leva
 * impressa, no celular (QR, sem internet) ou em versão story. Cada sessão vai para a galeria do
 * Revela (uma sessão por evento), com as 4 fotos e a tirinha.
 */
class BoothActivity : Activity(), BoothCamera.Listener {

    enum class Screen { HOME, PAY, PREPARE, SHOOT, CUSTOMIZE, DELIVER }

    private val ui by lazy { Ui(this) }
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var settings: BoothSettings
    private lateinit var license: LicenseManager
    private var camera: BoothCamera? = null
    private val sound by lazy { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) } }
    private var beeper: ToneGenerator? = null

    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var cameraBox: AspectFrame
    private lateinit var surfaceView: SurfaceView
    private lateinit var guide: GuideView
    private lateinit var flash: View
    private lateinit var cover: FrameLayout

    private var screen = Screen.HOME
    private var surfaceReady = false
    private var wantCamera = false
    private var cameraOpen = false

    // A sessão do convidado.
    private var theme: BoothTheme = BoothTheme.ALL.last()
    private var unlocked = false
    private var paid = false
    private val jpegs = arrayOfNulls<ByteArray>(4)
    private val photos = arrayOfNulls<Bitmap>(4)
    private var index = 0
    private var style = StripStyle()
    private var strip: Bitmap? = null
    private var stripUri: Uri? = null
    private var storyUri: Uri? = null
    private var shooting = false
    private var group = 0

    private val links by lazy { GalleryServer(GalleryServer.linksOnly { settings.event }) }
    private val published = HashMap<Uri, String>()
    private var gallery: ShootSession? = null

    private var lastTouch = 0L
    private val tick = object : Runnable {
        override fun run() {
            if (screen == Screen.DELIVER) {
                val left = settings.returnSeconds - ((SystemClock.elapsedRealtime() - lastTouch) / 1000).toInt()
                returnLabel?.text = "Volta para o início em ${left.coerceAtLeast(0)} s"
                if (left <= 0) {
                    goHome()
                    return
                }
            } else if (screen != Screen.HOME && screen != Screen.SHOOT) {
                // Ninguém mexe há muito tempo (o grupo foi embora no meio): volta para o início.
                if (SystemClock.elapsedRealtime() - lastTouch > ABANDON_MS) {
                    goHome()
                    return
                }
            }
            main.postDelayed(this, 1000)
        }
    }
    private var returnLabel: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = BoothSettings(this)
        license = LicenseManager(this)
        theme = settings.theme
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildRoot()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
        }
        showHome()
    }

    override fun onResume() {
        super.onResume()
        immersive()
        if (wantCamera) openCamera()
        if (settings.kiosk && screen == Screen.HOME) runCatching { startLockTask() }
    }

    override fun onPause() {
        super.onPause()
        closeCamera()
    }

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
        camera?.release()
        links.stop()
        beeper?.release()
        runCatching { sound.release() }
        worker.shutdown()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // O convidado não sai da cabine pelo voltar: volta uma tela, e no início não faz nada.
        when (screen) {
            Screen.HOME -> if (!settings.kiosk) withPin { super.onBackPressed() }
            Screen.SHOOT -> {}
            else -> goHome()
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastTouch = SystemClock.elapsedRealtime()
        return super.dispatchTouchEvent(ev)
    }

    private fun immersive() {
        if (android.os.Build.VERSION.SDK_INT < 30) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            return
        }
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun dp(v: Int) = ui.dp(v)
    private val portrait get() = resources.configuration.screenHeightDp > resources.configuration.screenWidthDp
    private val event get() = settings.event.ifBlank { "Cabine de Fotos" }
    private val today get() = SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date())

    // --- Estrutura --------------------------------------------------------------------------

    private fun buildRoot() {
        surfaceView = SurfaceView(this)
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                surfaceReady = true
                if (wantCamera) openCamera()
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                surfaceReady = false
                closeCamera()
            }
        })
        guide = GuideView(this)
        cameraBox = AspectFrame(this).apply {
            addView(surfaceView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(guide, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            visibility = View.INVISIBLE
        }
        content = FrameLayout(this)
        flash = View(this).apply {
            setBackgroundColor(Color.WHITE)
            visibility = View.GONE
        }
        cover = FrameLayout(this).apply { visibility = View.GONE }
        root = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(cameraBox, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
            addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(flash, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(cover, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        setContentView(root)
    }

    private fun setScreen(s: Screen) {
        screen = s
        content.removeAllViews()
        cover.visibility = View.GONE
        cover.removeAllViews()
        val live = s == Screen.PREPARE || s == Screen.SHOOT
        cameraBox.visibility = if (live) View.VISIBLE else View.INVISIBLE
        wantCamera = live
        if (live) openCamera() else closeCamera()
        content.setBackgroundColor(if (live) Color.TRANSPARENT else Palette.BACKGROUND)
        // Durante a sessão a tela não gira (o tablet pode balançar no suporte).
        requestedOrientation = if (s == Screen.HOME) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_LOCKED
        lastTouch = SystemClock.elapsedRealtime()
        main.removeCallbacks(tick)
        if (s != Screen.HOME) main.postDelayed(tick, 1000)
    }

    private fun big(text: String, sp: Float, color: Int = Color.WHITE, bold: Boolean = true) =
        ui.text(text, sp, color, bold).apply { gravity = Gravity.CENTER }

    /** Botão grande de festa: dá para acertar de longe e com pressa. */
    private fun button(text: String, primary: Boolean = true, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 24f
        typeface = ui.medium
        gravity = Gravity.CENTER
        setTextColor(if (primary) 0xFF1A1307.toInt() else Color.WHITE)
        setPadding(dp(30), dp(18), dp(30), dp(18))
        minWidth = dp(220)
        background = ui.ripple(ui.rounded(if (primary) Palette.GOLD else 0xCC2E2E2E.toInt(), 40, if (primary) null else 0x66FFFFFF), 40)
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun chips(options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun paint() {
            for (i in 0 until row.childCount) {
                val on = row.getChildAt(i).tag == selectedHolder[row]
                (row.getChildAt(i) as TextView).apply {
                    setTextColor(if (on) 0xFF1A1307.toInt() else Palette.TEXT)
                    background = ui.rounded(if (on) Palette.GOLD else Palette.ROW, 24)
                }
            }
        }
        selectedHolder[row] = selected
        options.forEachIndexed { i, label ->
            row.addView(TextView(this).apply {
                text = label
                tag = i
                textSize = 18f
                typeface = ui.medium
                setPadding(dp(18), dp(12), dp(18), dp(12))
                setOnClickListener {
                    selectedHolder[row] = i
                    paint()
                    onPick(i)
                }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(10) })
        }
        paint()
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private val selectedHolder = HashMap<View, Int>()

    // --- Início -----------------------------------------------------------------------------

    private fun goHome() {
        shooting = false
        main.removeCallbacksAndMessages(null)
        flash.visibility = View.GONE
        showHome()
        if (settings.kiosk) runCatching { startLockTask() }
    }

    private fun showHome() {
        setScreen(Screen.HOME)
        unlocked = false
        paid = false
        jpegs.fill(null)
        photos.fill(null)
        index = 0
        strip = null
        stripUri = null
        storyUri = null
        theme = settings.theme
        style = StripStyle(text = BoothTheme.fill(settings.text(theme), event, today))
        val brand = BrandSettings(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(32), dp(40), dp(32), dp(32))
        }
        column.addView(View(this).apply { background = ui.rounded(Palette.GOLD, 2) }, LinearLayout.LayoutParams(dp(64), dp(5)))
        column.addView(big(event, if (portrait) 44f else 52f).apply {
            setOnLongClickListener {
                withPin { showSettings() }
                true
            }
        }, ui.wrap(18))
        val byline = brand.studio.ifBlank { brand.instagram.takeIf { it.isNotBlank() }?.let { "@" + it.removePrefix("@") } ?: "" }
        if (byline.isNotBlank()) column.addView(big("Fotos por $byline", 20f, Palette.GOLD, bold = false), ui.wrap(8))
        column.addView(button("Entrar na cabine") { enter() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(48); gravity = Gravity.CENTER_HORIZONTAL })
        when (settings.payMode) {
            PayMode.PAID -> column.addView(big("Sessão: ${com.phill.sonytether.SalesSettings.money(settings.priceCents)} · 4 fotos e a tirinha", 18f, Palette.TEXT2, bold = false), ui.wrap(16))
            PayMode.CODE -> column.addView(big("Tenha o seu código em mãos", 18f, Palette.TEXT2, bold = false), ui.wrap(16))
            PayMode.FREE -> column.addView(big("4 fotos, a sua tirinha e ela no seu celular", 18f, Palette.TEXT2, bold = false), ui.wrap(16))
        }
        if (settings.guestPicksTheme) {
            column.addView(big("Tema da tirinha", 16f, Palette.TEXT3, bold = false), ui.wrap(40))
            column.addView(chips(BoothTheme.ALL.map { it.name }, BoothTheme.ALL.indexOf(theme)) { i ->
                theme = BoothTheme.ALL[i]
                style = style.copy(text = BoothTheme.fill(settings.text(theme), event, today))
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(10); gravity = Gravity.CENTER_HORIZONTAL })
        }
        column.addView(big("Fotógrafo: segure o nome do evento para os ajustes", 12f, Palette.TEXT3, bold = false), ui.wrap(44))
        content.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(FrameLayout(this@BoothActivity).apply {
                addView(column, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
            })
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun enter() {
        if (!license.state().active) return askForKey()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
            return
        }
        if (Payment.needsGate(settings.payMode)) showPay() else showPrepare()
    }

    // --- Pagamento --------------------------------------------------------------------------

    private fun showPay() {
        setScreen(Screen.PAY)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        if (settings.payMode == PayMode.CODE) {
            column.addView(big("Digite o seu código", 36f))
            val field = EditText(this).apply {
                textSize = 32f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                setSingleLine()
                background = ui.rounded(Palette.CARD, 16, Palette.GOLD_DEEP)
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            column.addView(field, LinearLayout.LayoutParams(dp(360), WRAP_CONTENT).apply { topMargin = dp(24) })
            val msg = big("", 18f, Palette.RED, bold = false)
            column.addView(msg, ui.wrap(12))
            column.addView(button("Liberar") {
                val err = settings.useCode(field.text.toString())
                if (err != null) msg.text = err
                else {
                    unlocked = true
                    paid = true
                    showPrepare()
                }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        } else {
            val price = SalesSettings.money(settings.priceCents)
            column.addView(big("Sessão: $price", 40f))
            val sales = SalesSettings(this)
            if (sales.hasPix && settings.priceCents > 0) {
                val payload = Pix.payload(sales.pixKey, sales.pixName, sales.pixCity.ifBlank { "BRASIL" }, settings.priceCents)
                column.addView(ImageView(this).apply {
                    setImageBitmap(QrCode.encode(payload).toBitmap(10))
                    setBackgroundColor(Color.WHITE)
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                }, LinearLayout.LayoutParams(dp(260), dp(260)).apply { topMargin = dp(20) })
                column.addView(big("Pague no Pix e mostre ao fotógrafo", 20f, Palette.TEXT2, bold = false), ui.wrap(14))
            } else column.addView(big("Pague ao fotógrafo para começar", 22f, Palette.TEXT2, bold = false), ui.wrap(14))
            val confirm = button(if (settings.pin.isEmpty()) "Fotógrafo: segure para confirmar" else "Fotógrafo: confirmar pagamento", primary = false) {
                if (settings.pin.isNotEmpty()) withPin { unlockPaid() }
            }
            if (settings.pin.isEmpty()) confirm.setOnLongClickListener {
                unlockPaid()
                true
            }
            column.addView(confirm, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(28) })
        }
        column.addView(button("Voltar", primary = false) { goHome() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(18) })
        content.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(FrameLayout(this@BoothActivity).apply { addView(column, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER)) })
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun unlockPaid() {
        unlocked = true
        paid = true
        Toast.makeText(this, "Pagamento confirmado.", Toast.LENGTH_SHORT).show()
        showPrepare()
    }

    // --- Câmera -----------------------------------------------------------------------------

    private fun openCamera() {
        if (!wantCamera || !surfaceReady || cameraOpen) return
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        val cam = camera ?: BoothCamera(applicationContext, this).also { camera = it }
        val size = cam.previewSize(settings.frontCamera) ?: return onError("Nenhuma câmera encontrada.")
        surfaceView.holder.setFixedSize(size.width, size.height)
        cameraBox.aspect = if (portrait) size.height.toFloat() / size.width else size.width.toFloat() / size.height
        guide.portrait = portrait
        cameraBox.requestLayout()
        cameraOpen = true
        cam.open(surfaceView.holder.surface, settings.frontCamera, displayDegrees())
    }

    private fun closeCamera() {
        if (!cameraOpen) return
        cameraOpen = false
        camera?.close()
    }

    @Suppress("DEPRECATION")
    private fun displayDegrees() = when (windowManager.defaultDisplay.rotation) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }

    override fun onOpened(previewSize: Size) {}

    override fun onError(message: String) = main.post {
        DiagLog.add("cabine de fotos: $message")
        cameraOpen = false
        shooting = false
        flash.visibility = View.GONE
        if (screen != Screen.PREPARE && screen != Screen.SHOOT) return@post
        showMessage(message, "Tentar de novo") {
            camera?.close()
            openCamera()
            if (screen == Screen.SHOOT) main.postDelayed({ shootNext() }, 800)
        }
    }.let {}

    private fun showMessage(text: String, action: String, onAction: () -> Unit) {
        cover.removeAllViews()
        cover.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xDD000000.toInt())
            addView(big(text, 26f))
            addView(button(action) {
                cover.visibility = View.GONE
                onAction()
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(24) })
            addView(button("Voltar ao início", primary = false) { goHome() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(14) })
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        cover.visibility = View.VISIBLE
    }

    // --- Preparação e fotos -----------------------------------------------------------------

    private fun showPrepare() {
        setScreen(Screen.PREPARE)
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(30), dp(24), dp(30))
            addView(big("Todo mundo no quadro?", 40f).apply { setShadowLayer(14f, 0f, 2f, 0xCC000000.toInt()) })
            addView(big("A foto é o que está dentro do retângulo", 18f, Color.WHITE, bold = false).apply { setShadowLayer(10f, 0f, 1f, 0xCC000000.toInt()) }, ui.wrap(8))
            addView(View(this@BoothActivity), LinearLayout.LayoutParams(1, 0, 1f))
            addView(LinearLayout(this@BoothActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(button("Voltar", primary = false) { goHome() })
                addView(button("Começar") { startShooting() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(18) })
            })
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private lateinit var poseText: TextView
    private lateinit var countText: TextView
    private lateinit var thumbs: LinearLayout
    private lateinit var afterShot: LinearLayout

    private fun startShooting() {
        setScreen(Screen.SHOOT)
        group = settings.sessions + 1
        poseText = big("", if (portrait) 38f else 44f).apply { setShadowLayer(16f, 0f, 2f, 0xDD000000.toInt()) }
        countText = big("", 180f).apply { setShadowLayer(24f, 0f, 3f, 0xDD000000.toInt()) }
        thumbs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        afterShot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(28), dp(20), dp(20))
            addView(poseText)
            addView(countText, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(afterShot, ui.wrap())
            addView(thumbs, LinearLayout.LayoutParams(MATCH_PARENT, dp(96)).apply { topMargin = dp(14) })
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        index = 0
        refreshThumbs()
        main.postDelayed({ shootNext() }, 600)
    }

    private fun refreshThumbs() {
        thumbs.removeAllViews()
        for (i in 0 until 4) {
            thumbs.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ui.rounded(0x66000000, 6, if (i == index && photos[i] == null) Palette.GOLD else 0x88FFFFFF.toInt(), 2)
                setPadding(dp(3), dp(3), dp(3), dp(3))
                photos[i]?.let { setImageBitmap(it) }
            }, LinearLayout.LayoutParams(dp(120), MATCH_PARENT).apply { marginEnd = dp(10) })
        }
    }

    private fun pose(i: Int): String {
        if (!settings.posesOn) return "Foto ${i + 1} de 4"
        val list = settings.poses(theme)
        return list[i % list.size]
    }

    /** Contagem e foto do índice atual. */
    private fun shootNext() {
        if (screen != Screen.SHOOT || shooting) return
        shooting = true
        afterShot.visibility = View.GONE
        poseText.text = pose(index)
        refreshThumbs()
        var n = settings.countdown
        val step = object : Runnable {
            override fun run() {
                if (screen != Screen.SHOOT) return
                if (n > 0) {
                    countText.text = n.toString()
                    countText.alpha = 1f
                    countText.scaleX = 1.3f
                    countText.scaleY = 1.3f
                    countText.animate().scaleX(1f).scaleY(1f).alpha(0.75f).setDuration(800).start()
                    if (settings.sound) beep()
                    n--
                    main.postDelayed(this, 1000)
                } else {
                    countText.text = ""
                    fire()
                }
            }
        }
        main.post(step)
    }

    private fun beep() {
        if (beeper == null) beeper = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull()
        beeper?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
    }

    private val photoTimeout = Runnable {
        if (shooting) onError("A câmera não entregou a foto.")
    }

    private fun fire() {
        if (settings.screenFlash) {
            flash.alpha = 1f
            flash.visibility = View.VISIBLE
            window.attributes = window.attributes.apply { screenBrightness = 1f }
            main.postDelayed({ takePhoto() }, 220)
        } else takePhoto()
    }

    private fun takePhoto() {
        if (settings.sound) runCatching { sound.play(MediaActionSound.SHUTTER_CLICK) }
        if (camera?.capture() != true) {
            flash.visibility = View.GONE
            shooting = false
            onError("A câmera não está pronta.")
            return
        }
        main.postDelayed(photoTimeout, 6000)
    }

    override fun onPhoto(jpeg: ByteArray) {
        val bitmap = PhotoStore.decodePreview(jpeg, 1600)
        main.post {
            main.removeCallbacks(photoTimeout)
            flash.animate().alpha(0f).setDuration(250).withEndAction { flash.visibility = View.GONE }.start()
            window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
            if (screen != Screen.SHOOT) return@post
            shooting = false
            jpegs[index] = jpeg
            photos[index] = bitmap
            refreshThumbs()
            offerRedo()
        }
    }

    /** Depois de cada foto: dá para refazer só ela; senão segue sozinho. */
    private fun offerRedo() {
        val last = index == 3
        afterShot.removeAllViews()
        afterShot.addView(button("Refazer esta", primary = false) {
            main.removeCallbacks(advance)
            photos[index] = null
            jpegs[index] = null
            shootNext()
        })
        afterShot.addView(button(if (last) "Montar a tirinha" else "Próxima") {
            main.removeCallbacks(advance)
            advance.run()
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(16) })
        afterShot.visibility = View.VISIBLE
        poseText.text = if (last) "Ficou ótimo!" else "Foto ${index + 1} de 4 pronta"
        main.removeCallbacks(advance)
        main.postDelayed(advance, if (last) 6000 else 3500)
    }

    private val advance = Runnable {
        if (screen != Screen.SHOOT || shooting) return@Runnable
        if (index < 3) {
            index++
            shootNext()
        } else showCustomize()
    }

    // --- Personalização ---------------------------------------------------------------------

    private lateinit var stripView: ImageView
    private var renderAgain = false
    private var rendering = false

    private fun brand(): BoothStrip.Brand {
        val b = BrandSettings(this)
        val byline = listOf(b.studio, b.instagram.takeIf { it.isNotBlank() }?.let { "@" + it.removePrefix("@") }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
        val logo = if (b.useLogo) Watermark(this).logoPng()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } else null
        return BoothStrip.Brand(byline, logo)
    }

    private val year get() = SimpleDateFormat("yyyy", Locale.US).format(Date())

    private fun showCustomize() {
        setScreen(Screen.CUSTOMIZE)
        stripView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        fun label(t: String) = ui.text(t, 18f, Palette.TEXT2, bold = true)
        controls.addView(big("Monte a sua tirinha", 32f).apply { gravity = Gravity.START })
        controls.addView(label("Papel"), ui.wrap(20))
        controls.addView(chips(Paper.values().map { it.label }, style.paper.ordinal) { style = style.copy(paper = Paper.values()[it]); preview() }, ui.wrap(8))
        controls.addView(label("Efeito"), ui.wrap(18))
        controls.addView(chips(Effect.values().map { it.label }, style.effect.ordinal) { style = style.copy(effect = Effect.values()[it]); preview() }, ui.wrap(8))
        controls.addView(label("Texto da tirinha"), ui.wrap(18))
        controls.addView(EditText(this).apply {
            setText(style.text)
            textSize = 22f
            setTextColor(Color.WHITE)
            setSingleLine()
            background = ui.rounded(Palette.CARD, 12, Palette.STROKE)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    style = style.copy(text = s?.toString()?.take(40).orEmpty())
                    preview()
                }
            })
        }, ui.wrap(8))
        controls.addView(label("Carimbo"), ui.wrap(18))
        controls.addView(chips(Stamp.values().map { if (it == Stamp.YEAR) year else it.label }, style.stamp.ordinal) { style = style.copy(stamp = Stamp.values()[it]); preview() }, ui.wrap(8))
        controls.addView(label("Brilho"), ui.wrap(18))
        controls.addView(SeekBar(this).apply {
            max = 100
            progress = style.brightness + 50
            ui.styleSlider(this)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        style = style.copy(brightness = p - 50)
                        preview()
                    }
                }

                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }, ui.wrap(8))
        controls.addView(button("Pronto, quero a minha!") { finishStrip() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(26) })
        val scroll = ScrollView(this).apply { addView(controls) }
        val layout = LinearLayout(this).apply {
            orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            if (portrait) {
                addView(stripView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1.15f).apply { topMargin = dp(14) })
            } else {
                addView(stripView, LinearLayout.LayoutParams(0, MATCH_PARENT, 0.8f))
                addView(scroll, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.4f).apply { marginStart = dp(24) })
            }
        }
        content.addView(layout, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        preview()
    }

    /** Prévia ao vivo: a cada mudança desenha de novo (pequena, rápida); junta mudanças seguidas. */
    private fun preview() {
        if (rendering) {
            renderAgain = true
            return
        }
        rendering = true
        val s = style
        val t = theme
        val ph = photos.toList()
        val b = brand()
        worker.execute {
            val bmp = runCatching { BoothStrip.render(ph, s, t, s.text, year, b, 420) }.getOrNull()
            main.post {
                rendering = false
                if (screen == Screen.CUSTOMIZE && bmp != null) stripView.setImageBitmap(bmp)
                if (renderAgain) {
                    renderAgain = false
                    preview()
                }
            }
        }
    }

    // --- Entrega ----------------------------------------------------------------------------

    private fun finishStrip() {
        if (!Payment.canDeliver(settings.payMode, unlocked)) return showPay()
        val s = style
        val t = theme
        val ph = photos.toList()
        val js = jpegs.toList()
        val b = brand()
        showDeliver(null)
        worker.execute {
            val full = runCatching { BoothStrip.render(ph, s, t, s.text, year, b, STRIP_WIDTH) }.getOrNull()
            val uri = full?.let { saveSession(js, it) }
            main.post {
                if (screen != Screen.DELIVER) return@post
                strip = full
                stripUri = uri
                settings.sessions = settings.sessions + 1
                if (paid) settings.paidSessions = settings.paidSessions + 1
                showDeliver(full)
                if (full != null && settings.autoPrint) print()
            }
        }
    }

    private fun showDeliver(bitmap: Bitmap?) {
        if (screen != Screen.DELIVER) setScreen(Screen.DELIVER)
        content.removeAllViews()
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            bitmap?.let { setImageBitmap(it) }
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(big(if (bitmap == null) "Montando a sua tirinha…" else "Sua tirinha está pronta!", 34f))
            if (bitmap != null) {
                addView(button("Imprimir") { print() }, LinearLayout.LayoutParams(dp(320), WRAP_CONTENT).apply { topMargin = dp(28) })
                addView(button("Salvar no celular", primary = false) { showQr(stripUri, strip) }, LinearLayout.LayoutParams(dp(320), WRAP_CONTENT).apply { topMargin = dp(14) })
                addView(button("Versão story", primary = false) { story() }, LinearLayout.LayoutParams(dp(320), WRAP_CONTENT).apply { topMargin = dp(14) })
                addView(button("Terminar", primary = false) { goHome() }, LinearLayout.LayoutParams(dp(320), WRAP_CONTENT).apply { topMargin = dp(30) })
                returnLabel = big("", 15f, Palette.TEXT3, bold = false)
                addView(returnLabel, ui.wrap(14))
            }
        }
        content.addView(LinearLayout(this).apply {
            orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            if (portrait) {
                addView(image, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(ScrollView(this@BoothActivity).apply { addView(actions) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
            } else {
                addView(image, LinearLayout.LayoutParams(0, MATCH_PARENT, 0.8f))
                addView(ScrollView(this@BoothActivity).apply { isFillViewport = true; addView(actions) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.2f).apply { marginStart = dp(24); gravity = Gravity.CENTER_VERTICAL })
            }
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    /** A sessão da galeria do Revela para este evento (uma por evento; criada na primeira tirinha). */
    private fun gallerySession(store: SessionStore): ShootSession {
        gallery?.let { if (settings.sessionEvent == event) return it }
        settings.sessionId?.takeIf { settings.sessionEvent == event }?.let { id ->
            store.all().firstOrNull { it.id == id }?.let { return it.also { gallery = it } }
        }
        val now = System.currentTimeMillis()
        val name = "Cabine de Fotos · $event"
        val base = SessionNames.folder("Cabine de Fotos $event", now)
        val taken = store.all().map { it.folder }.toSet()
        var folder = base
        var n = 2
        while (folder in taken) folder = "$base (${n++})"
        val s = ShootSession("booth-$now", name, folder, now)
        store.save(s)
        settings.sessionId = s.id
        settings.sessionEvent = event
        gallery = s
        return s
    }

    /** Salva as 4 fotos e a tirinha na sessão do evento; devolve a tirinha salva. */
    private fun saveSession(originals: List<ByteArray?>, full: Bitmap): Uri? = runCatching {
        val store = SessionStore(this)
        val s = gallerySession(store)
        val added = ArrayList<SessionPhoto>()
        originals.forEachIndexed { i, bytes ->
            bytes ?: return@forEachIndexed
            val target = s.target("g${group}f$i.jpg")
            val uri = PhotoStore.saveOriginal(this, s.folder, target.name, bytes) ?: return@forEachIndexed
            added += SessionPhoto(target.number, target.name).apply {
                original = uri
                photos[i]?.let { width = it.width; height = it.height }
            }
        }
        val target = s.target("g${group}tirinha.jpg")
        val uri = PhotoStore.saveJpeg(this, s.folder, target.name, full, 95)
        if (uri != null) added += SessionPhoto(target.number, target.name).apply {
            original = uri
            favorite = true
            width = full.width
            height = full.height
        }
        synchronized(s) { s.photos.addAll(added) }
        store.save(s)
        DiagLog.add("cabine de fotos: sessão $group salva em ${s.folder} (${added.size} arquivos)")
        uri
    }.getOrElse {
        DiagLog.add("cabine de fotos: não salvou ${it.javaClass.simpleName}: ${it.message}")
        null
    }

    private fun print() {
        val full = strip ?: return
        if (!Payment.canDeliver(settings.payMode, unlocked)) return
        val mode = settings.stripPrint
        val copies = settings.copies
        val folder = gallery?.folder
        Toast.makeText(this, "Preparando a impressão…", Toast.LENGTH_SHORT).show()
        worker.execute {
            val page = BoothStrip.printPage(full, mode)
            val uri = folder?.let { PhotoStore.saveJpeg(this, "$it/Impressao", "cabine_${group}_impressao.jpg", page, 95) }
            main.post {
                if (uri == null) {
                    Toast.makeText(this, "Não deu para preparar a impressão. Use o QR Code.", Toast.LENGTH_LONG).show()
                    return@post
                }
                val media = if (mode == StripPrint.STRIP) STRIP_MEDIA else PhotoPrinting.SELPHY_POSTCARD
                runCatching { PhotoPrinting.print(this, "Cabine de Fotos", List(copies) { uri }, media) }
                    .onFailure {
                        DiagLog.add("cabine de fotos: impressão ${it.message}")
                        showMessage("A impressora não respondeu (desligada ou sem papel?). Leve pelo QR Code.", "Salvar no celular") { showQr(stripUri, strip) }
                    }
            }
        }
    }

    private fun story() {
        val full = strip ?: return
        storyUri?.let { return showQr(it, null, story = true) }
        val t = theme
        val b = brand()
        val folder = gallery?.folder
        worker.execute {
            val img = BoothStrip.story(full, t, event, b)
            val uri = folder?.let { PhotoStore.saveJpeg(this, "$it/Story", "cabine_${group}_story.jpg", img, 93) }
            main.post {
                storyUri = uri
                if (uri == null) Toast.makeText(this, "Não deu para salvar a versão story.", Toast.LENGTH_LONG).show()
                else showQr(uri, img, story = true)
            }
        }
    }

    /** QR na rede local (sem internet): o convidado aponta o celular e baixa. */
    private fun showQr(uri: Uri?, shown: Bitmap?, story: Boolean = false) {
        uri ?: return Toast.makeText(this, "A tirinha ainda não foi salva.", Toast.LENGTH_SHORT).show()
        if (!Payment.canDeliver(settings.payMode, unlocked)) return
        links.start()
        val id = published.getOrPut(uri) {
            links.publish(if (story) "cabine-story-$group.jpg" else "cabine-tirinha-$group.jpg") { PhotoStore.readBytes(this, uri) }
        }
        val url = links.linkUrl(id)
            ?: return Toast.makeText(this, "O aparelho não está em nenhuma rede. Ligue o Wi-Fi ou o roteador (ponto de acesso).", Toast.LENGTH_LONG).show()
        val photo = shown ?: strip ?: return
        val cab = getSharedPreferences("cabine", Context.MODE_PRIVATE)
        val wifi = cab.getString("wifiName", "") ?: ""
        val b = brand()
        val qr = PhotoQrScreen.build(
            this,
            PhotoQrScreen.Content(
                photo = photo, url = url,
                title = if (story) "Seu story está pronto" else "Sua tirinha está pronta",
                event = event, byline = b.byline, logo = b.logo,
                wifiName = wifi,
                wifiQr = wifi.takeIf { it.isNotEmpty() }?.let { GalleryServer.wifiQr(it, cab.getString("wifiPassword", "") ?: "") },
            ),
        ) {
            cover.visibility = View.GONE
            cover.removeAllViews()
        }
        cover.removeAllViews()
        cover.addView(qr, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        cover.visibility = View.VISIBLE
    }

    // --- Fotógrafo --------------------------------------------------------------------------

    private fun withPin(action: () -> Unit) {
        val pin = settings.pin
        if (pin.isEmpty()) return action()
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Senha do fotógrafo")
            .setView(FrameLayout(this).apply {
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(field)
            })
            .setPositiveButton("Entrar") { _, _ ->
                if (field.text.toString().trim() == pin) action()
                else Toast.makeText(this, "Senha errada.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun askForKey() {
        val field = EditText(this).apply {
            hint = "REVELA-…"
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Chave de ativação")
            .setMessage("A Cabine de Fotos precisa do Revela ativado. Código deste aparelho: ${license.deviceCode}")
            .setView(FrameLayout(this).apply {
                setPadding(dp(20), 0, dp(20), 0)
                addView(field)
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

    private fun showSettings() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(16), dp(22), dp(16))
        }
        fun heading(t: String) = col.addView(ui.text(t, 15f, Palette.GOLD, bold = true), ui.wrap(20))
        fun note(t: String) = col.addView(ui.text(t, 13f, Palette.TEXT2), ui.wrap(4))
        fun field(value: String, hint: String, lines: Int = 1, number: Boolean = false) = EditText(this).apply {
            setText(value)
            this.hint = hint
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.TEXT3)
            if (lines > 1) {
                minLines = lines
                gravity = Gravity.TOP
            } else setSingleLine()
            if (number) inputType = InputType.TYPE_CLASS_NUMBER
        }.also { col.addView(it, ui.wrap(4)) }
        fun toggle(t: String, on: Boolean) = Switch(this).apply {
            text = t
            isChecked = on
            setTextColor(Palette.TEXT)
            textSize = 15f
        }.also { col.addView(it, ui.wrap(8)) }

        heading("Evento")
        val eventField = field(settings.event, "Nome do evento (aparece na tela e na tirinha)")
        var themePick = BoothTheme.ALL.indexOf(settings.theme)
        heading("Tema padrão")
        col.addView(chips(BoothTheme.ALL.map { it.name }, themePick) { themePick = it }, ui.wrap(6))
        val guestTheme = toggle("O convidado pode trocar o tema", settings.guestPicksTheme)
        heading("Texto e poses do tema padrão")
        note("Use {evento} e {data}. As poses aparecem uma por foto (uma por linha).")
        val textField = field(settings.text(settings.theme), "Texto da tirinha")
        val posesOn = toggle("Mostrar poses sugeridas", settings.posesOn)
        val posesField = field(settings.poses(settings.theme).joinToString("\n"), "Uma pose por linha", lines = 4)
        heading("Fotos")
        var countPick = listOf(3, 5, 10).indexOf(settings.countdown).coerceAtLeast(0)
        col.addView(chips(listOf("Contagem 3 s", "5 s", "10 s"), countPick) { countPick = it }, ui.wrap(6))
        val flashT = toggle("Flash de tela (tela branca no clique)", settings.screenFlash)
        val soundT = toggle("Som da contagem e do clique", settings.sound)
        val frontT = toggle("Câmera da frente (desligado: a de trás)", settings.frontCamera)
        heading("Cobrança")
        var payPick = settings.payMode.ordinal
        col.addView(chips(PayMode.values().map { it.label }, payPick) { payPick = it }, ui.wrap(6))
        val priceField = field(SalesSettings.money(settings.priceCents).removePrefix("R$ "), "Valor da sessão (ex.: 20,00)")
        note("O QR do Pix usa a chave dos Ajustes do modo fotógrafo (Vendas).")
        val codesField = field(settings.codes, "Códigos, um por linha (cada um libera uma sessão)", lines = 3)
        note("Códigos restantes: ${settings.codesLeft}")
        val pinField = field(settings.pin, "Senha do fotógrafo (números; vazio = sem senha)", number = true)
        note("Sem senha, qualquer um abre estes ajustes segurando o nome do evento, e o pagamento é confirmado segurando o botão.")
        heading("Impressão")
        val autoPrintT = toggle("Imprimir sozinho ao terminar", settings.autoPrint)
        var printPick = settings.stripPrint.ordinal
        col.addView(chips(StripPrint.values().map { it.label }, printPick) { printPick = it }, ui.wrap(6))
        var copiesPick = settings.copies - 1
        col.addView(chips(listOf("1 cópia", "2 cópias", "3 cópias"), copiesPick.coerceIn(0, 2)) { copiesPick = it }, ui.wrap(6))
        heading("Tela")
        val returnField = field(settings.returnSeconds.toString(), "Segundos para voltar ao início depois de entregar", number = true)
        val kioskT = toggle("Modo quiosque (o convidado não sai do app)", settings.kiosk)
        note("O logo da tirinha e do story é o mesmo da marca d'água do modo fotógrafo; o nome do estúdio e o Instagram vêm de Ajustes › Sua marca.")
        heading("Hoje")
        note("${settings.sessions} sessões feitas, ${settings.paidSessions} pagas. As tirinhas ficam na galeria do Revela, na sessão \"Cabine de Fotos · ${event}\".")
        col.addView(ui.row(com.phill.sonytether.R.drawable.ic_auto_awesome, "Zerar contagem e códigos usados") {
            settings.sessions = 0
            settings.paidSessions = 0
            settings.resetCodes()
            Toast.makeText(this, "Zerado.", Toast.LENGTH_SHORT).show()
        }, ui.matchWidth(48, 10))
        col.addView(ui.row(com.phill.sonytether.R.drawable.ic_lock, "Sair do modo quiosque agora") {
            runCatching { stopLockTask() }
        }, ui.matchWidth(48, 6))
        col.addView(ui.row(com.phill.sonytether.R.drawable.ic_photo_camera, "Trocar de modo (Revela, Eventos Pro, Auto)") {
            runCatching { stopLockTask() }
            HomeActivity.switchMode(this)
        }, ui.matchWidth(48, 6))
        col.addView(ui.text("Cabine de Fotos ${BuildConfig.VERSION_NAME}", 12f, Palette.TEXT3), ui.wrap(12))

        AlertDialog.Builder(this)
            .setTitle("Ajustes da Cabine de Fotos")
            .setView(ScrollView(this).apply { addView(col) })
            .setPositiveButton("Salvar") { _, _ ->
                settings.event = eventField.text.toString()
                val t = BoothTheme.ALL[themePick]
                settings.themeId = t.id
                settings.guestPicksTheme = guestTheme.isChecked
                settings.setText(t, textField.text.toString())
                settings.posesOn = posesOn.isChecked
                settings.setPoses(t, posesField.text.toString())
                settings.countdown = listOf(3, 5, 10)[countPick]
                settings.screenFlash = flashT.isChecked
                settings.sound = soundT.isChecked
                settings.frontCamera = frontT.isChecked
                settings.payMode = PayMode.values()[payPick]
                SalesSettings.parseMoney(priceField.text.toString())?.let { settings.priceCents = it }
                settings.codes = codesField.text.toString()
                settings.pin = pinField.text.toString()
                settings.autoPrint = autoPrintT.isChecked
                settings.stripPrint = StripPrint.values()[printPick]
                settings.copies = copiesPick + 1
                returnField.text.toString().toIntOrNull()?.let { settings.returnSeconds = it }
                settings.kiosk = kioskT.isChecked
                if (!settings.kiosk) runCatching { stopLockTask() }
                if (settings.payMode == PayMode.PAID && !SalesSettings(this).hasPix) {
                    Toast.makeText(this, "Sem chave Pix nos Ajustes do Revela: o convidado paga direto a você.", Toast.LENGTH_LONG).show()
                }
                showHome()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CAMERA && grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "A Cabine de Fotos precisa da câmera.", Toast.LENGTH_LONG).show()
        }
    }

    /** Área da prévia: o maior retângulo com a proporção da câmera que cabe na tela. */
    class AspectFrame(context: Context) : FrameLayout(context) {
        var aspect = 3f / 4f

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

    /** Escurece o que fica fora da foto (a tirinha usa fotos deitadas 4:3) e marca a borda. */
    class GuideView(context: Context) : View(context) {
        var portrait = true
            set(v) {
                field = v
                invalidate()
            }
        private val scrim = Paint().apply { color = 0x99000000.toInt() }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Palette.GOLD
            style = Paint.Style.STROKE
            strokeWidth = 4f * context.resources.displayMetrics.density
        }

        fun frame(): RectF {
            val w = width.toFloat()
            val h = height.toFloat()
            val fh = minOf(h, w / BoothStrip.PHOTO_ASPECT)
            val fw = fh * BoothStrip.PHOTO_ASPECT
            return RectF((w - fw) / 2, (h - fh) / 2, (w + fw) / 2, (h + fh) / 2)
        }

        override fun onDraw(canvas: Canvas) {
            val r = frame()
            canvas.drawRect(0f, 0f, width.toFloat(), r.top, scrim)
            canvas.drawRect(0f, r.bottom, width.toFloat(), height.toFloat(), scrim)
            canvas.drawRect(0f, r.top, r.left, r.bottom, scrim)
            canvas.drawRect(r.right, r.top, width.toFloat(), r.bottom, scrim)
            canvas.drawRect(r, edge)
        }
    }

    companion object {
        private const val REQUEST_CAMERA = 51
        const val STRIP_WIDTH = 900

        /** Sem ninguém mexer, uma sessão abandonada volta para o início. */
        private const val ABANDON_MS = 3 * 60_000L

        /** Papel de tirinha 5 × 15 cm (2 × 6 polegadas). */
        val STRIP_MEDIA = android.print.PrintAttributes.MediaSize("revela_tirinha", "Tirinha 5 × 15 cm", 2000, 6000)
    }
}
