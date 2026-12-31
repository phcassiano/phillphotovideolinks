package com.phill.sonytether.booth

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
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
    /** Formato desta sessão (tirinha ou 10×15), lido dos ajustes ao voltar ao início. */
    private var layout = BoothLayout.STRIP

    /** Segundos de contagem desta sessão (o convidado pode trocar na preparação). */
    private var timer = 3

    /** Câmera desta sessão: começa na dos ajustes, o convidado pode virar na preparação. */
    private var front = true

    /** Escolhas anteriores na montagem, para o Desfazer. */
    private val history = ArrayList<StripStyle>()
    private val shots get() = layout.shots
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
                returnLabel?.text = "Volta para o início em ${left.coerceAtLeast(0)} s · toque para continuar aqui"
                returnBar?.scaleX = (left.toFloat() / settings.returnSeconds).coerceIn(0f, 1f)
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
    private fun button(text: String, primary: Boolean = true, icon: Int? = null, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 24f
        typeface = ui.medium
        gravity = Gravity.CENTER
        val ink = if (primary) 0xFF1A1307.toInt() else Color.WHITE
        setTextColor(ink)
        setPadding(dp(30), dp(18), dp(30), dp(18))
        minWidth = dp(200)
        // Ícone colado ao texto (não na borda): fica junto mesmo no botão largo.
        icon?.let {
            val d = getDrawable(it)!!.mutate().apply { setBounds(0, 0, dp(28), dp(28)); setTint(ink) }
            val align = if (android.os.Build.VERSION.SDK_INT >= 29) android.text.style.DynamicDrawableSpan.ALIGN_CENTER else android.text.style.DynamicDrawableSpan.ALIGN_BOTTOM
            this.text = android.text.SpannableString("  \u2009 $text").apply { setSpan(android.text.style.ImageSpan(d, align), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        }
        background = ui.ripple(ui.rounded(if (primary) Palette.GOLD else 0xCC2E2E2E.toInt(), 40, if (primary) null else 0x66FFFFFF), 40)
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** Texto sobre a câmera: numa pílula escura, legível em qualquer fundo. */
    private fun glass(view: View, radius: Int = 28) = FrameLayout(this).apply {
        background = ui.rounded(0xA6000000.toInt(), radius)
        setPadding(dp(22), dp(12), dp(22), dp(12))
        addView(view)
    }

    /** As 3 etapas do convidado (fotos, monte, leve), com a atual em destaque: ele sabe quanto falta. */
    private fun stepper(current: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ui.rounded(0x99000000.toInt(), 24)
        setPadding(dp(8), dp(6), dp(8), dp(6))
        listOf("Fotos", "Monte", "Leve").forEachIndexed { i, label ->
            val on = i == current
            val done = i < current
            addView(LinearLayout(this@BoothActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(6), dp(14), dp(6))
                if (on) background = ui.rounded(Palette.GOLD, 20)
                addView(TextView(this@BoothActivity).apply {
                    text = if (done) "✓" else "${i + 1}"
                    textSize = 13f
                    typeface = ui.medium
                    gravity = Gravity.CENTER
                    setTextColor(if (on) Palette.GOLD else 0xFF1A1307.toInt())
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(if (on) 0xFF1A1307.toInt() else if (done) Palette.GOLD else 0xFF8A8A8A.toInt())
                    }
                }, LinearLayout.LayoutParams(dp(24), dp(24)))
                addView(ui.text(label, 16f, if (on) 0xFF1A1307.toInt() else if (done) Palette.TEXT else Palette.TEXT2, bold = on), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
            })
        }
    }

    /** Opções em pílulas; [leading] põe uma amostra (cor do papel, prévia do efeito) antes do nome. */
    private fun chips(options: List<String>, selected: Int, leading: ((Int) -> View?)? = null, onPick: (Int) -> Unit): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun paint() {
            for (i in 0 until row.childCount) {
                val chip = row.getChildAt(i) as LinearLayout
                val on = chip.tag == selectedHolder[row]
                chip.background = ui.ripple(ui.rounded(if (on) Palette.GOLD else Palette.ROW, 26, if (on) null else Palette.STROKE), 26)
                (chip.getChildAt(chip.childCount - 1) as TextView).setTextColor(if (on) 0xFF1A1307.toInt() else Palette.TEXT)
            }
        }
        selectedHolder[row] = selected
        options.forEachIndexed { i, label ->
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                tag = i
                val lead = leading?.invoke(i)
                setPadding(dp(if (lead != null) 8 else 20), dp(8), dp(20), dp(8))
                minimumHeight = dp(52)
                lead?.let { addView(it) }
                addView(TextView(this@BoothActivity).apply {
                    text = label
                    textSize = 18f
                    typeface = ui.medium
                }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (lead != null) marginStart = dp(10) })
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

    /** Pílula liga/desliga (dourada quando ligada). */
    private fun toggleChip(label: String, on: Boolean, onChange: (Boolean) -> Unit): View = TextView(this).apply {
        var state = on
        text = label
        textSize = 18f
        typeface = ui.medium
        gravity = Gravity.CENTER
        minimumHeight = dp(52)
        setPadding(dp(22), dp(8), dp(22), dp(8))
        fun paint() {
            setTextColor(if (state) 0xFF1A1307.toInt() else Palette.TEXT)
            background = ui.ripple(ui.rounded(if (state) Palette.GOLD else Palette.ROW, 26, if (state) null else Palette.STROKE), 26)
        }
        paint()
        setOnClickListener {
            state = !state
            paint()
            onChange(state)
        }
    }

    private fun swatch(color: Int) = View(this).apply {
        background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(1), 0x66FFFFFF)
        }
        layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
    }

    /** Fotos de mostra para a tirinha de exemplo da tela inicial, nas cores do tema. */
    private val samples = HashMap<String, List<Bitmap>>()

    private fun samplePhotos(t: BoothTheme): List<Bitmap> = samples.getOrPut(t.id) {
        (0 until 4).map { k ->
            val b = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.drawPaint(Paint().apply {
                shader = android.graphics.LinearGradient(0f, 0f, 320f, 240f, t.accent, t.paper, android.graphics.Shader.TileMode.CLAMP)
                alpha = 255
            })
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF }
            val offs = listOf(0f, 18f, -14f, 8f)[k]
            for (i in 0 until 3) {
                val x = 80f + i * 80f + offs
                c.drawCircle(x, 110f - (i % 2) * 8, 26f, p)
                c.drawRoundRect(RectF(x - 34, 145f - (i % 2) * 8, x + 34, 260f), 24f, 24f, p)
            }
            b
        }
    }

    /** Fundo da tela inicial: um toque da cor do tema sobre o escuro do Revela. */
    private fun themedBackground(t: BoothTheme) = android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
        intArrayOf(blend(t.paper, Palette.BACKGROUND, 0.45f), Palette.BACKGROUND, Palette.BACKGROUND),
    )

    private fun blend(a: Int, b: Int, k: Float): Int {
        fun ch(sh: Int) = (((a shr sh) and 0xFF) * k + ((b shr sh) and 0xFF) * (1 - k)).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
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
        layout = settings.layout
        front = settings.frontCamera
        timer = settings.countdown
        history.clear()
        onlineLink = null
        onlinePending = false
        onlineWaiter = null
        gifBytes = null
        burstFrames.clear()
        gifShown = emptyList()
        guide.aspect = layout.aspect
        style = StripStyle(text = BoothTheme.fill(settings.text(theme), event, today))
        val brand = BrandSettings(this)
        val byline = brand.studio.ifBlank { brand.instagram.takeIf { it.isNotBlank() }?.let { "@" + it.removePrefix("@") } ?: "" }
        content.background = themedBackground(theme)

        // Tirinha de exemplo, levemente inclinada: mostra o que o convidado vai levar antes de entrar.
        val sample = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            rotation = if (layout.isStrip) -4f else -3f
            elevation = dp(16).toFloat()
        }
        fun refreshSample() = sample.setImageBitmap(
            BoothStrip.render(samplePhotos(theme), StripStyle(paper = Paper.THEME), theme, BoothTheme.fill(settings.text(theme), event, today), year, brand(), if (layout.isStrip) 300 else 500, layout, today),
        )
        refreshSample()

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (portrait) Gravity.CENTER_HORIZONTAL else Gravity.START
        }
        val align = if (portrait) Gravity.CENTER else Gravity.START
        info.addView(ui.text(event, if (portrait) 42f else 50f, Color.WHITE, bold = true).apply {
            gravity = align
            setOnLongClickListener {
                withPin { showSettings() }
                true
            }
        })
        if (byline.isNotBlank()) info.addView(ui.text("Fotos por $byline", 19f, Palette.GOLD).apply { gravity = align }, ui.wrap(6))

        // Como funciona, em três passos curtos: tira a dúvida antes de tocar.
        val steps = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val photosStep = firstStep()
        listOf(photosStep to "com contagem e pose", "Monte ${layout.art} ${layout.noun}" to "papel, efeito e texto", "Leve com você" to leaveHint()).forEachIndexed { i, (t1, t2) ->
            steps.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = ui.rounded(0x33000000, 18, 0x22FFFFFF)
                addView(TextView(this@BoothActivity).apply {
                    text = "${i + 1}"
                    textSize = 16f
                    typeface = ui.medium
                    gravity = Gravity.CENTER
                    setTextColor(0xFF1A1307.toInt())
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(Palette.GOLD)
                    }
                }, LinearLayout.LayoutParams(dp(30), dp(30)))
                addView(ui.text(t1, 18f, Color.WHITE, bold = true), ui.wrap(10))
                addView(ui.text(t2, 14f, Palette.TEXT2), ui.wrap(2))
            }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(12) })
        }
        info.addView(steps, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(if (portrait) 24 else 32) })

        val cta = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or align
            addView(button("Entrar na cabine", icon = com.phill.sonytether.R.drawable.ic_photo_camera) { enter() }.apply {
                textSize = 28f
                setPadding(dp(40), dp(22), dp(40), dp(22))
            })
            val tag = when (settings.payMode) {
                PayMode.PAID -> SalesSettings.money(settings.priceCents)
                PayMode.CODE -> "Com código"
                PayMode.FREE -> "Grátis"
            }
            addView(ui.text(tag, 18f, Palette.GOLD, bold = true).apply {
                background = ui.rounded(0x33E9B45A, 20, Palette.GOLD_DEEP)
                setPadding(dp(16), dp(8), dp(16), dp(8))
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(18) })
        }

        if (settings.guestPicksLayout) {
            // Formato e quantidade, escolhidos pelo convidado; a tirinha de exemplo muda na hora.
            val choices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = align }
            fun label(t: String, top: Int) = choices.addView(ui.text(t, 13f, Palette.TEXT3, bold = true).apply { letterSpacing = 0.12f; gravity = align }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) })
            fun rebuild() {
                choices.removeAllViews()
                label("FORMATO", 0)
                choices.addView(chips(listOf("Tirinha", "Foto 10×15", "GIF"), if (layout.isStrip) 0 else if (layout.isPostcard) 1 else 2) { i ->
                    layout = when (i) {
                        0 -> BoothLayout.STRIP
                        1 -> BoothLayout.GRID
                        else -> BoothLayout.BOOMERANG
                    }
                    sessionChanged(refreshSampleFn = { refreshSample() }, steps = steps)
                    choices.post { rebuild() }
                }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(10); gravity = align })
                label(if (layout.isGif) "QUAL GIF?" else "QUANTAS FOTOS?", 20)
                val options = when {
                    layout.isStrip -> listOf(BoothLayout.STRIP3 to "3 fotos", BoothLayout.STRIP to "4 fotos")
                    layout.isGif -> listOf(BoothLayout.BOOMERANG to "Boomerang (vai e volta)", BoothLayout.GIF to "4 fotos animadas")
                    else -> listOf(BoothLayout.SINGLE to "1 foto grande", BoothLayout.GRID to "4 fotos")
                }
                choices.addView(chips(options.map { it.second }, options.indexOfFirst { it.first == layout }.coerceAtLeast(0)) { i ->
                    layout = options[i].first
                    sessionChanged(refreshSampleFn = { refreshSample() }, steps = steps)
                }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(10); gravity = align })
            }
            rebuild()
            info.addView(choices, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(24) })
        }
        if (settings.guestPicksTheme) {
            info.addView(ui.text("TEMA", 13f, Palette.TEXT3, bold = true).apply { letterSpacing = 0.12f; gravity = align }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(20) })
            info.addView(chips(BoothTheme.ALL.map { it.name }, BoothTheme.ALL.indexOf(theme), { i -> swatch(BoothTheme.ALL[i].paper).apply { layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)) } }) { i ->
                theme = BoothTheme.ALL[i]
                style = style.copy(text = BoothTheme.fill(settings.text(theme), event, today))
                content.background = themedBackground(theme)
                refreshSample()
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(10); gravity = align })
        }

        // Botão depois das escolhas: o convidado decide formato e tema e então entra.
        info.addView(cta, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(if (portrait) 26 else 32) })
        val layout = LinearLayout(this).apply {
            orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(if (portrait) 28 else 56), dp(36), dp(if (portrait) 28 else 56), dp(36))
            if (portrait) {
                addView(info, ui.wrap())
                addView(sample, LinearLayout.LayoutParams(MATCH_PARENT, dp(360)).apply { topMargin = dp(28) })
            } else {
                addView(sample, LinearLayout.LayoutParams(0, MATCH_PARENT, if (layout.isStrip) 0.7f else 1f))
                addView(info, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.5f).apply { marginStart = dp(48); gravity = Gravity.CENTER_VERTICAL })
            }
        }
        content.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(FrameLayout(this@BoothActivity).apply {
                addView(layout, FrameLayout.LayoutParams(MATCH_PARENT, if (portrait) WRAP_CONTENT else MATCH_PARENT, Gravity.CENTER))
            })
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // Ajustes do fotógrafo: engrenagem discreta no canto (segurar), longe do caminho do convidado.
        content.addView(ImageView(this).apply {
            setImageResource(com.phill.sonytether.R.drawable.ic_settings)
            imageTintList = android.content.res.ColorStateList.valueOf(0x55FFFFFF)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            contentDescription = "Ajustes do fotógrafo (segure)"
            setOnClickListener { Toast.makeText(this@BoothActivity, "Fotógrafo: segure para abrir os ajustes.", Toast.LENGTH_SHORT).show() }
            setOnLongClickListener {
                withPin { showSettings() }
                true
            }
        }, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(10), dp(10)) })
    }

    /** O convidado trocou o formato: guia da câmera, tirinha de exemplo e o texto do passo 1. */
    private fun sessionChanged(refreshSampleFn: () -> Unit, steps: LinearLayout) {
        guide.aspect = layout.aspect
        refreshSampleFn()
        (steps.getChildAt(0) as LinearLayout).let { box ->
            (box.getChildAt(1) as TextView).text = firstStep()
            (box.getChildAt(2) as TextView).text = if (layout == BoothLayout.BOOMERANG) "1,5 s de movimento" else "com contagem e pose"
        }
        (steps.getChildAt(1) as LinearLayout).let { (it.getChildAt(1) as TextView).text = "Monte ${layout.art} ${layout.noun}" }
        (steps.getChildAt(2) as LinearLayout).let { (it.getChildAt(2) as TextView).text = leaveHint() }
    }

    private fun firstStep() = when {
        layout == BoothLayout.BOOMERANG -> "Grave o boomerang"
        shots == 1 -> "Faça a sua foto"
        else -> "Faça $shots fotos"
    }

    private fun leaveHint() = when {
        layout.isGif -> "no celular, pelo QR Code"
        layout.isPostcard -> "impressa 10×15 ou no celular"
        else -> "impressa ou no celular"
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
        val size = cam.previewSize(front) ?: return onError("Nenhuma câmera encontrada.")
        surfaceView.holder.setFixedSize(size.width, size.height)
        cameraBox.aspect = if (portrait) size.height.toFloat() / size.width else size.width.toFloat() / size.height
        guide.portrait = portrait
        cameraBox.requestLayout()
        cameraOpen = true
        cam.open(surfaceView.holder.surface, front, displayDegrees())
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
        // Em pé (celular, tablet em pé) tudo empilha e ocupa a largura; deitado, tudo numa linha.
        val tall = portrait
        val hint = if (layout == BoothLayout.BOOMERANG) "Toque em Começar: conta e grava 1,5 segundo. Mexam-se!"
        else if (shots == 1) "Toque em Começar: conta e fotografa."
        else "Toque em Começar: conta, fotografa e já conta a próxima, sozinho, até a ${shots}ª."
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(if (tall) 14 else 24), dp(if (tall) 16 else 24), dp(if (tall) 14 else 24), dp(if (tall) 16 else 28))
            addView(stepper(0))
            addView(glass(LinearLayout(this@BoothActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(big("Todo mundo no quadro?", if (tall) 26f else 36f), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(big("Só sai na foto o que está dentro do retângulo dourado", if (tall) 14f else 17f, Palette.TEXT, bold = false), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
                // Timer: quanto tempo cada contagem dura. Depois é tudo sozinho, foto atrás de foto.
                addView(LinearLayout(this@BoothActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    addView(ui.text("Timer", if (tall) 15f else 17f, Palette.GOLD, bold = true), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(10) })
                    val opts = listOf(3, 5, 10)
                    addView(chips(opts.map { "$it s" }, opts.indexOf(timer).coerceAtLeast(0)) { timer = opts[it] })
                }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(if (tall) 10 else 14); gravity = Gravity.CENTER_HORIZONTAL })
                addView(big(hint, if (tall) 13f else 15f, Palette.TEXT2, bold = false), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
            }), LinearLayout.LayoutParams(if (tall) MATCH_PARENT else WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(if (tall) 10 else 16) })
            addView(View(this@BoothActivity), LinearLayout.LayoutParams(1, 0, 1f))
            val flip = {
                front = !front
                closeCamera()
                openCamera()
            }
            if (tall) {
                // Em pé: Começar grande em cima, Voltar e Virar lado a lado embaixo.
                addView(LinearLayout(this@BoothActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(button("Começar as fotos", icon = com.phill.sonytether.R.drawable.ic_photo_camera) { startShooting() }.apply { minWidth = 0 }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                    addView(LinearLayout(this@BoothActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        isBaselineAligned = false
                        addView(button("Voltar", primary = false) { goHome() }.apply { minWidth = 0; textSize = 19f }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                        addView(button("Virar", primary = false, icon = com.phill.sonytether.R.drawable.ic_screen_rotation) { flip() }.apply { minWidth = 0; textSize = 19f }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
                    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            } else addView(glass(LinearLayout(this@BoothActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                isBaselineAligned = false
                addView(button("Voltar", primary = false) { goHome() })
                addView(button("Virar", primary = false, icon = com.phill.sonytether.R.drawable.ic_screen_rotation) { flip() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(16) })
                addView(button("Começar as fotos", icon = com.phill.sonytether.R.drawable.ic_photo_camera) { startShooting() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(16) })
            }, radius = 44), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private lateinit var poseText: TextView
    private lateinit var countText: TextView
    private lateinit var thumbs: LinearLayout
    private lateinit var afterShot: LinearLayout

    private lateinit var poseLabel: TextView

    private fun startShooting() {
        setScreen(Screen.SHOOT)
        group = settings.sessions + 1
        poseLabel = big("", 15f, Palette.GOLD)
        poseText = big("", if (portrait) 34f else 40f)
        countText = big("", 150f).apply {
            setShadowLayer(24f, 0f, 3f, 0xDD000000.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(0x66000000)
                setStroke(dp(6), Palette.GOLD)
            }
            visibility = View.INVISIBLE
        }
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
            setPadding(dp(20), dp(24), dp(20), dp(20))
            addView(FrameLayout(this@BoothActivity).apply {
                addView(stepper(0), FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL))
                // Parar: o grupo desistiu ou entrou gente errada. Volta ao início sem montar nada.
                addView(TextView(this@BoothActivity).apply {
                    text = "Parar"
                    textSize = 17f
                    typeface = ui.medium
                    setTextColor(Color.WHITE)
                    setPadding(dp(22), dp(12), dp(22), dp(12))
                    background = ui.ripple(ui.rounded(0x99000000.toInt(), 24, 0x55FFFFFF), 24)
                    setOnClickListener { goHome() }
                }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(glass(LinearLayout(this@BoothActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(poseLabel)
                addView(poseText, ui.wrap(2))
            }), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(14) })
            addView(FrameLayout(this@BoothActivity).apply {
                addView(countText, FrameLayout.LayoutParams(dp(240), dp(240), Gravity.CENTER))
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(afterShot, ui.wrap())
            addView(glass(thumbs, radius = 20), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(14) })
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        index = 0
        refreshThumbs()
        main.postDelayed({ shootNext() }, 600)
    }

    /** As 4 casas da tirinha: a foto pronta, a próxima (contorno dourado) e o número das que faltam. */
    private fun refreshThumbs() {
        thumbs.removeAllViews()
        val tall = layout.aspect < 1f
        for (i in 0 until shots) {
            thumbs.addView(FrameLayout(this).apply {
                val current = i == index && photos[i] == null
                background = ui.rounded(0x33FFFFFF, 10, if (current) Palette.GOLD else 0x55FFFFFF, if (current) 3 else 1)
                setPadding(dp(3), dp(3), dp(3), dp(3))
                photos[i]?.let { p ->
                    addView(ImageView(this@BoothActivity).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setImageBitmap(p)
                        clipToOutline = true
                    }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                } ?: addView(big("${i + 1}", 26f, if (current) Palette.GOLD else 0x99FFFFFF.toInt()), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            }, LinearLayout.LayoutParams(dp(if (tall) 72 else 112), dp(if (tall) 96 else 84)).apply { if (i > 0) marginStart = dp(10) })
        }
    }

    private fun pose(i: Int): String {
        if (layout == BoothLayout.BOOMERANG) return "Mexam-se: brinde, pulo, tchau!"
        if (!settings.posesOn) return if (shots == 1) "Sorria!" else "Foto ${i + 1} de $shots"
        val list = settings.poses(theme)
        return list[i % list.size]
    }

    /** Contagem e foto do índice atual. */
    private fun shootNext() {
        if (screen != Screen.SHOOT || shooting) return
        shooting = true
        afterShot.visibility = View.GONE
        poseLabel.text = if (shots == 1) "SUA FOTO" else "FOTO ${index + 1} DE $shots"
        poseText.text = pose(index)
        refreshThumbs()
        var n = timer
        val step = object : Runnable {
            override fun run() {
                if (screen != Screen.SHOOT) return
                if (n > 0) {
                    countText.visibility = View.VISIBLE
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
                    countText.visibility = View.INVISIBLE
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

    /** Quadros da rajada do boomerang desta sessão. */
    private val burstFrames = ArrayList<Bitmap>()

    private fun fire() {
        if (layout == BoothLayout.BOOMERANG) return startBurst()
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

    /** Boomerang: grava ~1,6 s de quadros (sem flash, que piscaria no meio). */
    private fun startBurst() {
        burstFrames.clear()
        if (camera?.startBurst() != true) {
            shooting = false
            onError("A câmera não está pronta.")
            return
        }
        if (settings.sound) beep()
        poseLabel.text = "GRAVANDO"
        poseText.text = "Mexam-se!"
        countText.text = "●"
        countText.setTextColor(Palette.RED)
        countText.visibility = View.VISIBLE
        main.postDelayed(endBurst, BURST_MS)
    }

    private val endBurst = Runnable {
        camera?.stopBurst()
        countText.setTextColor(Color.WHITE)
        countText.visibility = View.INVISIBLE
        if (screen != Screen.SHOOT) return@Runnable
        shooting = false
        if (burstFrames.size < 4) {
            onError("A câmera não mandou os quadros do boomerang. Tente de novo.")
            return@Runnable
        }
        val mid = burstFrames[burstFrames.size / 2]
        photos[0] = mid
        jpegs[0] = java.io.ByteArrayOutputStream().also { mid.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
        if (settings.sound) runCatching { sound.play(MediaActionSound.SHUTTER_CLICK) }
        refreshThumbs()
        offerRedo()
    }

    override fun onFrame(frame: Bitmap) {
        main.post { if (burstFrames.size < MAX_FRAMES) burstFrames += frame }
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

    /**
     * Depois de cada foto: mostra rapidinho e já conta a próxima, sem precisar tocar. Enquanto
     * mostra, dá para refazer só essa; na última segue sozinho para a montagem.
     */
    private fun offerRedo() {
        val last = index == shots - 1
        afterShot.removeAllViews()
        afterShot.addView(button("Refazer esta", primary = false, icon = com.phill.sonytether.R.drawable.ic_screen_rotation) {
            main.removeCallbacks(advance)
            photos[index] = null
            jpegs[index] = null
            shootNext()
        }.apply { textSize = 19f; setPadding(dp(24), dp(12), dp(24), dp(12)) })
        afterShot.visibility = View.VISIBLE
        poseLabel.text = when {
            last && shots == 1 -> "FOTO PRONTA"
            last -> "AS $shots FOTOS ESTÃO PRONTAS"
            else -> "FOTO ${index + 1} DE $shots PRONTA"
        }
        poseText.text = if (last) "Ficou ótimo!" else "Agora: ${pose(index + 1)}"
        main.removeCallbacks(advance)
        main.postDelayed(advance, if (last) NEXT_LAST_MS else NEXT_MS)
    }

    private val advance = Runnable {
        if (screen != Screen.SHOOT || shooting) return@Runnable
        if (index < shots - 1) {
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
        val a = artCache ?: run {
            val store = BoothArt(this)
            Triple(store.logo(), BoothLayout.values().mapNotNull { l -> store.frame(l)?.let { l to it } }.toMap(), Unit)
        }.also { artCache = it }
        return BoothStrip.Brand(byline, logo, a.first, settings.logoPlace, a.second)
    }

    /** Logo e molduras do evento já abertos (abrir a cada prévia pesaria); zera quando trocam. */
    private var artCache: Triple<android.graphics.Bitmap?, Map<BoothLayout, android.graphics.Bitmap>, Unit>? = null

    /** Formato da moldura que o fotógrafo está escolhendo no seletor de arquivos. */
    private var pendingFrame = BoothLayout.STRIP

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || (requestCode != REQUEST_LOGO && requestCode != REQUEST_FRAME)) return
        val bytes = data?.data?.let { PhotoStore.readBytes(this, it) }
        val art = BoothArt(this)
        val ok = bytes != null && if (requestCode == REQUEST_LOGO) art.setLogo(bytes) else art.setFrame(pendingFrame, bytes)
        artCache = null
        Toast.makeText(
            this,
            when {
                !ok -> "Não consegui abrir essa imagem."
                requestCode == REQUEST_LOGO -> "Logo do evento salvo. Ele aparece na tirinha, no 10×15 e no GIF."
                else -> "Moldura de \"${pendingFrame.label}\" salva."
            },
            Toast.LENGTH_LONG,
        ).show()
        if (screen == Screen.HOME) showHome()
    }

    private fun pickImage(request: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(intent, request) }
            .onFailure { Toast.makeText(this, "Sem app de arquivos para escolher a imagem.", Toast.LENGTH_LONG).show() }
    }

    /** Salva um modelo PNG de cada formato em Imagens/Revela/Modelos de moldura. */
    private fun saveTemplates() {
        worker.execute {
            val saved = BoothLayout.values().count { l ->
                val png = java.io.ByteArrayOutputStream().also { BoothStrip.template(l).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                PhotoStore.saveBytes(this, "Modelos de moldura", "modelo-cabine-${l.name.lowercase()}.png", png, "image/png") != null
            }
            main.post {
                Toast.makeText(this, if (saved > 0) "$saved modelos salvos em Imagens › Revela › Modelos de moldura." else "Não consegui salvar os modelos.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val year get() = SimpleDateFormat("yyyy", Locale.US).format(Date())

    /** Uma escolha na montagem: guarda a anterior (Desfazer) e redesenha a prévia. */
    private fun change(next: StripStyle) {
        if (next == style) return
        history += style
        if (history.size > 30) history.removeAt(0)
        style = next
        refreshUndo()
        preview()
    }

    private var undoView: TextView? = null

    private fun refreshUndo() {
        undoView?.apply {
            alpha = if (history.isEmpty()) 0.4f else 1f
            isEnabled = history.isNotEmpty()
        }
    }

    private fun undo() {
        val prev = history.removeLastOrNull() ?: return
        style = prev
        showCustomize()
    }

    private fun showCustomize() {
        setScreen(Screen.CUSTOMIZE)
        stripView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            elevation = dp(12).toFloat()
        }
        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        /** Um bloco por escolha: rótulo e opções juntos, fácil de achar. */
        fun section(label: String, body: View, top: Int = 14) = controls.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(16))
            background = ui.rounded(Palette.CARD, 18, Palette.STROKE)
            addView(ui.text(label.uppercase(), 13f, Palette.TEXT3, bold = true).apply { letterSpacing = 0.12f })
            addView(body, ui.wrap(10))
        }, ui.wrap(top))
        val (paperWhite, paperBlack) = 0xFFFFFFFF.toInt() to 0xFF111111.toInt()
        section("Papel", chips(Paper.values().map { it.label }, style.paper.ordinal, { i -> swatch(listOf(paperWhite, paperBlack, theme.paper)[i]) }) { change(style.copy(paper = Paper.values()[it])) }, top = 0)
        // O efeito é escolhido vendo a própria foto: mais fácil que ler o nome.
        val first = photos.firstOrNull { it != null }?.let { PhotoStore.scaled(it, 120) }
        section("Efeito", chips(Effect.values().map { it.label }, style.effect.ordinal, { i ->
            first?.let { bmp ->
                ImageView(this).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    colorFilter = android.graphics.ColorMatrixColorFilter(BoothStrip.matrix(Effect.values()[i], 0))
                    background = ui.rounded(Color.BLACK, 10)
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(36))
                }
            }
        }) { change(style.copy(effect = Effect.values()[it])) })
        // Grão e luz somam com qualquer efeito: ligam e desligam independentes.
        section("Toque de filme", LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(toggleChip("Grão", style.grain) { change(style.copy(grain = it)) })
            addView(toggleChip("Luz", style.light) { change(style.copy(light = it)) }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(10) })
        })
        val textField = EditText(this)
        section("Texto ${layout.of} ${layout.noun}", LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(textField)
            // Sugestões prontas: um toque e o texto entra (dá para editar depois).
            val ideas = listOf(BoothTheme.fill(settings.text(theme), event, today), event, "Amigos para sempre", "Melhor noite", today.replace('/', '.'))
                .filter { it.isNotBlank() }.distinct()
            addView(HorizontalScrollView(this@BoothActivity).apply {
                isHorizontalScrollBarEnabled = false
                addView(LinearLayout(this@BoothActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    ideas.forEach { idea ->
                        addView(TextView(this@BoothActivity).apply {
                            text = idea
                            textSize = 15f
                            setTextColor(Palette.TEXT)
                            setPadding(dp(14), dp(8), dp(14), dp(8))
                            background = ui.ripple(ui.rounded(Palette.ROW, 18, Palette.STROKE), 18)
                            setOnClickListener {
                                history += style; refreshUndo()
                                textField.setText(idea)
                                textField.setSelection(textField.text.length)
                            }
                        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) })
                    }
                })
            }, ui.wrap(10))
        })
        textField.apply {
            setText(style.text)
            textSize = 22f
            setTextColor(Color.WHITE)
            setSingleLine()
            background = ui.rounded(Palette.ROW, 12, Palette.STROKE)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    style = style.copy(text = s?.toString()?.take(40).orEmpty())
                    preview()
                }
            })
        }
        section("Letra", chips(Font.values().map { it.label }, style.font.ordinal, { i ->
            TextView(this).apply {
                text = "Aa"
                textSize = 20f
                typeface = BoothStrip.typeface(Font.values()[i])
                setTextColor(Palette.GOLD)
            }
        }) { change(style.copy(font = Font.values()[it])) })
        section("Carimbo", chips(Stamp.values().map {
            when (it) {
                Stamp.YEAR -> year
                Stamp.DATE -> today.replace('/', '.')
                else -> it.label
            }
        }, style.stamp.ordinal) { change(style.copy(stamp = Stamp.values()[it])) })
        section("Brilho", LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.text("−", 26f, Palette.TEXT2, bold = true))
            addView(SeekBar(this@BoothActivity).apply {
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

                    override fun onStartTrackingTouch(bar: SeekBar) {
                        history += style; refreshUndo()
                    }

                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(ui.text("+", 26f, Palette.TEXT2, bold = true))
        })

        // Cabeçalho e botão final fora da rolagem: o convidado sempre vê onde está e como terminar.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(FrameLayout(this@BoothActivity).apply {
                addView(stepper(1), FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL))
                addView(LinearLayout(this@BoothActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    fun action(label: String, onClick: () -> Unit) = TextView(this@BoothActivity).apply {
                        text = label
                        textSize = 16f
                        typeface = ui.medium
                        setTextColor(Palette.TEXT)
                        setPadding(dp(16), dp(10), dp(16), dp(10))
                        background = ui.ripple(ui.rounded(Palette.ROW, 20, Palette.STROKE), 20)
                        setOnClickListener { onClick() }
                    }.also { addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) }) }
                    undoView = action("Desfazer") { undo() }
                    refreshUndo()
                    action("Recomeçar") {
                        if (style != StripStyle(text = style.text)) history += style
                        style = StripStyle(text = BoothTheme.fill(settings.text(theme), event, today))
                        showCustomize()
                    }
                }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(ui.text("Monte ${layout.mine} ${layout.noun}", 34f, Color.WHITE, bold = true), ui.wrap(14))
            addView(ui.text("Toque nas opções: ${layout.art} ${layout.noun} ao lado muda na hora.", 16f, Palette.TEXT2), ui.wrap(2))
        }
        val done = button("Pronto, quero a minha!", icon = com.phill.sonytether.R.drawable.ic_favorite) { finishStrip() }
        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header)
            addView(ScrollView(this@BoothActivity).apply {
                isVerticalScrollBarEnabled = false
                addView(controls)
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(16) })
            addView(done, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
        }
        val stage = FrameLayout(this).apply {
            background = ui.rounded(Palette.PANEL, 24)
            setPadding(dp(24), dp(24), dp(24), dp(24))
            addView(stripView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        }
        val layout = LinearLayout(this).apply {
            orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
            if (portrait) {
                addView(stage, LinearLayout.LayoutParams(MATCH_PARENT, 0, 0.85f))
                addView(side, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1.15f).apply { topMargin = dp(18) })
            } else {
                addView(stage, LinearLayout.LayoutParams(0, MATCH_PARENT, 0.75f))
                addView(side, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.4f).apply { marginStart = dp(28) })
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
        val l = layout
        worker.execute {
            val bmp = runCatching { BoothStrip.render(ph, s, t, s.text, year, b, if (l.isStrip) 420 else 600, l, today) }.getOrNull()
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
        val l = layout
        val raw = if (l == BoothLayout.BOOMERANG) burstFrames.toList() else ph.filterNotNull()
        showDeliver(null)
        worker.execute {
            val full = runCatching { BoothStrip.render(ph, s, t, s.text, year, b, if (l.isPostcard) POSTCARD_WIDTH else if (l.isGif) GIF_WIDTH else STRIP_WIDTH, l, today) }.getOrNull()
            var uri = full?.let { saveSession(js, it) }
            var frames: List<Bitmap> = emptyList()
            if (l.isGif && full != null) {
                // GIF: os quadros com moldura e efeitos, salvos na pasta Gif do evento; o QR entrega ele.
                frames = runCatching { BoothStrip.gifFrames(raw, s, t, s.text, year, today, b, GIF_WIDTH, l) }.getOrDefault(emptyList())
                val bytes = frames.takeIf { it.isNotEmpty() }?.let { f -> runCatching { GifEncoder.encode(f, List(f.size) { BoothStrip.gifDelay(l) }) }.getOrNull() }
                val folder = gallery?.folder
                uri = if (bytes != null && folder != null) PhotoStore.saveBytes(this, "$folder/Gif", "cabine_${group}_${l.noun.lowercase()}.gif", bytes, "image/gif") else null
                if (uri == null) DiagLog.add("cabine de fotos: GIF não saiu (${frames.size} quadros)")
                gifBytes = bytes
            }
            if (full != null && settings.onlineOn && settings.onlineKey.isNotBlank()) sendOnline(full, if (l.isGif) gifBytes else null)
            main.post {
                if (screen != Screen.DELIVER) return@post
                strip = full
                stripUri = uri
                gifShown = frames
                settings.sessions = settings.sessions + 1
                if (paid) settings.paidSessions = settings.paidSessions + 1
                showDeliver(full)
                if (full != null && settings.autoPrint && !l.isGif) print()
            }
        }
    }

    private var returnBar: View? = null

    // --- Cabine online ----------------------------------------------------------------------

    private var gifBytes: ByteArray? = null

    /** Link da página da foto no site, quando a peça desta sessão já subiu. */
    private var onlineLink: String? = null
    private var onlinePending = false

    /** QR pedido enquanto a peça ainda sobe: abre assim que terminar. */
    private var onlineWaiter: (() -> Unit)? = null

    /** Sobe a peça para o site em segundo plano (chamado no worker, depois de salvar). */
    private fun sendOnline(full: Bitmap, gif: ByteArray?) {
        val sessionGroup = group
        main.post {
            onlineLink = null
            onlinePending = true
        }
        val b = BrandSettings(this)
        Thread {
            val final = gif ?: java.io.ByteArrayOutputStream().also { full.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
            val link = BoothOnline.upload(settings.onlineUrl, settings.onlineKey, BoothOnline.preview(full), final, gif != null, event, b.instagram, b.studio)
            if (link == null) DiagLog.add("cabine online: envio falhou (sem internet ou chave errada)")
            main.post {
                if (group != sessionGroup) return@post
                onlinePending = false
                onlineLink = link
                val waiting = onlineWaiter
                onlineWaiter = null
                waiting?.invoke()
            }
        }.start()
    }

    /** Quadros do GIF já montados, para animar na tela de entrega. */
    private var gifShown: List<Bitmap> = emptyList()

    private fun showDeliver(bitmap: Bitmap?) {
        if (screen != Screen.DELIVER) setScreen(Screen.DELIVER)
        content.removeAllViews()
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            elevation = dp(12).toFloat()
            bitmap?.let { setImageBitmap(it) }
            // GIF: a prévia anima aqui mesmo, do jeito que vai chegar no celular.
            if (bitmap != null && layout.isGif && gifShown.size > 1) {
                val anim = android.graphics.drawable.AnimationDrawable().apply {
                    gifShown.forEach { addFrame(android.graphics.drawable.BitmapDrawable(resources, it), BoothStrip.gifDelay(layout)) }
                    isOneShot = false
                }
                setImageDrawable(anim)
                anim.start()
            }
        }
        val stage = FrameLayout(this).apply {
            background = ui.rounded(Palette.PANEL, 24)
            setPadding(dp(24), dp(24), dp(24), dp(24))
            addView(image, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            if (bitmap == null) addView(android.widget.ProgressBar(this@BoothActivity).apply {
                indeterminateTintList = android.content.res.ColorStateList.valueOf(Palette.GOLD)
            }, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))
        }
        val align = if (portrait) Gravity.CENTER_HORIZONTAL else Gravity.START
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = align
            addView(stepper(2), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(ui.text(if (bitmap == null) "Montando ${layout.mine} ${layout.noun}…" else "${layout.mine.substringAfter(' ').replaceFirstChar { it.uppercase() }} ${layout.noun} está ${layout.ready}!", 36f, Color.WHITE, bold = true).apply { gravity = align }, ui.wrap(16))
            if (bitmap != null) {
                if (layout.isGif) {
                    addView(ui.text("Aponte a câmera do celular para o QR Code e salve ${layout.art} ${layout.noun}.", 17f, Palette.TEXT2).apply { gravity = align }, ui.wrap(4))
                    addView(button("Levar no celular", icon = com.phill.sonytether.R.drawable.ic_qr_code_2) { showQr(stripUri, strip) }.apply { textSize = 26f }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(28) })
                    if (stripUri == null) addView(ui.text("Não deu para salvar ${layout.art} ${layout.noun} neste aparelho.", 15f, Palette.RED), ui.wrap(8))
                } else {
                addView(ui.text("Escolha como levar. Pode usar mais de um.", 17f, Palette.TEXT2).apply { gravity = align }, ui.wrap(4))
                addView(button("Imprimir", icon = com.phill.sonytether.R.drawable.ic_print) { print() }.apply { textSize = 26f }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(28) })
                addView(LinearLayout(this@BoothActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(button("No celular", primary = false, icon = com.phill.sonytether.R.drawable.ic_qr_code_2) { showQr(stripUri, strip) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(button("Story", primary = false, icon = com.phill.sonytether.R.drawable.ic_share) { story() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
                }
                addView(TextView(this@BoothActivity).apply {
                    text = "Terminar"
                    textSize = 20f
                    typeface = ui.medium
                    gravity = Gravity.CENTER
                    setTextColor(Palette.TEXT2)
                    setPadding(dp(20), dp(16), dp(20), dp(16))
                    background = ui.ripple(null, 30)
                    setOnClickListener { goHome() }
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(18) })
                // Quanto falta para voltar ao início: barra que encolhe, e o texto embaixo.
                addView(FrameLayout(this@BoothActivity).apply {
                    background = ui.rounded(Palette.ROW, 3)
                    returnBar = View(this@BoothActivity).apply {
                        background = ui.rounded(Palette.GOLD_DEEP, 3)
                        pivotX = 0f
                    }
                    addView(returnBar, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                }, LinearLayout.LayoutParams(MATCH_PARENT, dp(6)).apply { topMargin = dp(10) })
                returnLabel = ui.text("", 14f, Palette.TEXT3).apply { gravity = Gravity.CENTER }
                addView(returnLabel, ui.wrap(8))
            }
        }
        content.addView(LinearLayout(this).apply {
            orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
            if (portrait) {
                addView(stage, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(ScrollView(this@BoothActivity).apply { addView(actions) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(20) })
            } else {
                addView(stage, LinearLayout.LayoutParams(0, MATCH_PARENT, 0.75f))
                addView(ScrollView(this@BoothActivity).apply { addView(actions) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.25f).apply { marginStart = dp(40); gravity = Gravity.CENTER_VERTICAL })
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
        val l = layout
        val copies = settings.copies
        val folder = gallery?.folder
        Toast.makeText(this, "Preparando a impressão…", Toast.LENGTH_SHORT).show()
        worker.execute {
            val page = BoothStrip.printPage(full, mode, l)
            val uri = folder?.let { PhotoStore.saveJpeg(this, "$it/Impressao", "cabine_${group}_impressao.jpg", page, 95) }
            main.post {
                if (uri == null) {
                    Toast.makeText(this, "Não deu para preparar a impressão. Use o QR Code.", Toast.LENGTH_LONG).show()
                    return@post
                }
                val media = if (!l.isPostcard && mode == StripPrint.STRIP) STRIP_MEDIA else PhotoPrinting.SELPHY_POSTCARD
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
        val online = !story && settings.onlineOn && settings.onlineKey.isNotBlank()
        if (online && onlinePending) {
            Toast.makeText(this, "Enviando para o site… o QR aparece em seguida.", Toast.LENGTH_SHORT).show()
            onlineWaiter = { if (screen == Screen.DELIVER) showQr(uri, shown, story) }
            return
        }
        onlineLink?.takeIf { online }?.let { return showQrScreen(it, shown, story, online = true) }
        if (online) Toast.makeText(this, "Sem internet agora: o QR vai pela rede local.", Toast.LENGTH_LONG).show()
        links.start()
        val id = published.getOrPut(uri) {
            val name = when {
                story -> "cabine-story-$group.jpg"
                layout.isGif -> "cabine-${layout.noun.lowercase()}-$group.gif"
                else -> "cabine-${layout.noun}-$group.jpg"
            }
            links.publish(name) { PhotoStore.readBytes(this, uri) }
        }
        val url = links.linkUrl(id)
            ?: return Toast.makeText(this, "O aparelho não está em nenhuma rede. Ligue o Wi-Fi ou o roteador (ponto de acesso).", Toast.LENGTH_LONG).show()
        showQrScreen(url, shown, story, online = false)
    }

    private fun showQrScreen(url: String, shown: Bitmap?, story: Boolean, online: Boolean) {
        val photo = shown ?: strip ?: return
        val cab = getSharedPreferences("cabine", Context.MODE_PRIVATE)
        // Pelo site o convidado usa a internet do celular: nada de Wi-Fi da cabine.
        val wifi = if (online) "" else cab.getString("wifiName", "") ?: ""
        val b = brand()
        val qr = PhotoQrScreen.build(
            this,
            PhotoQrScreen.Content(
                photo = photo, url = url,
                title = if (story) "Seu story está pronto" else "${layout.mine.substringAfter(' ').replaceFirstChar { it.uppercase() }} ${layout.noun} está ${layout.ready}",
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
        val guestLayout = toggle("O convidado escolhe tirinha ou 10×15", settings.guestPicksLayout)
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
        heading("Moldura e logo do evento")
        val art = BoothArt(this)
        col.addView(ui.row(com.phill.sonytether.R.drawable.ic_photo_library, if (art.hasLogo) "Logo do evento: trocar…" else "Escolher o logo do evento (PNG)…") { pickImage(REQUEST_LOGO) }, ui.matchWidth(48, 6))
        if (art.hasLogo) col.addView(ui.row(com.phill.sonytether.R.drawable.ic_delete_outline, "Tirar o logo do evento", chevron = false) {
            art.clearLogo()
            artCache = null
            Toast.makeText(this, "Logo do evento removido.", Toast.LENGTH_SHORT).show()
        }, ui.matchWidth(48, 4))
        note("Onde o logo entra")
        var placePick = settings.logoPlace.ordinal
        col.addView(chips(LogoPlace.values().map { it.label }, placePick) { placePick = it }, ui.wrap(6))
        note("Moldura PNG por cima (uma por formato). Comece pelo modelo: ele tem o tamanho certo e as áreas das fotos marcadas.")
        var framePick = settings.layout
        val frameStatus = ui.text("", 13f, Palette.TEXT2)
        fun status() {
            frameStatus.text = if (art.hasFrame(framePick)) "${framePick.label}: com moldura" else "${framePick.label}: sem moldura"
        }
        col.addView(chips(BoothLayout.values().map { it.label }, framePick.ordinal) { framePick = BoothLayout.values()[it]; status() }, ui.wrap(6))
        status()
        col.addView(frameStatus, ui.wrap(6))
        col.addView(ui.row(com.phill.sonytether.R.drawable.ic_crop, "Escolher a moldura deste formato (PNG)…") {
            pendingFrame = framePick
            pickImage(REQUEST_FRAME)
        }, ui.matchWidth(48, 6))
        col.addView(ui.row(com.phill.sonytether.R.drawable.ic_delete_outline, "Tirar a moldura deste formato", chevron = false) {
            art.clearFrame(framePick)
            artCache = null
            status()
        }, ui.matchWidth(48, 4))
        col.addView(ui.row(com.phill.sonytether.R.drawable.ic_photo_library, "Salvar os modelos de moldura na galeria", chevron = false) { saveTemplates() }, ui.matchWidth(48, 4))
        heading("Impressão")
        val autoPrintT = toggle("Imprimir sozinho ao terminar", settings.autoPrint)
        note("Formato que aparece primeiro (com a opção do convidado ligada, ele pode trocar)")
        var layoutPick = settings.layout.ordinal
        col.addView(chips(BoothLayout.values().map { it.label }, layoutPick) { layoutPick = it }, ui.wrap(6))
        note("Tirinha: como sai na impressora (vale só para a tirinha; o 10×15 sai sempre numa folha 10×15)")
        var printPick = settings.stripPrint.ordinal
        col.addView(chips(StripPrint.values().map { it.label }, printPick) { printPick = it }, ui.wrap(6))
        var copiesPick = settings.copies - 1
        col.addView(chips(listOf("1 cópia", "2 cópias", "3 cópias"), copiesPick.coerceIn(0, 2)) { copiesPick = it }, ui.wrap(6))
        heading("Tela")
        val returnField = field(settings.returnSeconds.toString(), "Segundos para voltar ao início depois de entregar", number = true)
        val kioskT = toggle("Modo quiosque (o convidado não sai do app)", settings.kiosk)
        heading("Cabine online (cadastro para baixar)")
        val onlineT = toggle("Entregar pelo site, com cadastro", settings.onlineOn)
        note("A peça sobe para ${settings.onlineUrl.removePrefix("https://")} e o QR leva o convidado à página da foto: para baixar em alta ele segue o seu Instagram (Ajustes › Sua marca) e deixa nome e WhatsApp. Os cadastros ficam em ${settings.onlineUrl.removePrefix("https://")}/admin. Precisa de internet no tablet; sem ela, o QR volta a ser pela rede local.")
        val onlineKeyField = field(settings.onlineKey, "Chave da cabine (CAB-XXXX-XXXX-XXXX)")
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
                settings.guestPicksLayout = guestLayout.isChecked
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
                settings.layout = BoothLayout.values()[layoutPick]
                settings.logoPlace = LogoPlace.values()[placePick]
                settings.copies = copiesPick + 1
                returnField.text.toString().toIntOrNull()?.let { settings.returnSeconds = it }
                settings.kiosk = kioskT.isChecked
                settings.onlineOn = onlineT.isChecked
                settings.onlineKey = onlineKeyField.text.toString()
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
        /** Largura/altura da foto: 4:3 deitada na tirinha, 3:4 em pé no 10×15. */
        var aspect = BoothStrip.PHOTO_ASPECT
            set(v) {
                field = v
                invalidate()
            }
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
            val fh = minOf(h, w / aspect)
            val fw = fh * aspect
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
        private const val REQUEST_LOGO = 52
        private const val REQUEST_FRAME = 53
        const val STRIP_WIDTH = 900

        /** Pausa entre uma foto e a contagem da próxima (dá para ver a foto e se arrumar). */
        const val NEXT_MS = 1800L
        const val NEXT_LAST_MS = 2200L

        /** 10×15 a 300 dpi: 1200 × 1800. */
        const val POSTCARD_WIDTH = 1200

        /** GIF: 480 de largura (leve para mandar pelo Wi-Fi e abrir no celular). */
        const val GIF_WIDTH = 480
        const val BURST_MS = 1600L
        const val MAX_FRAMES = 30

        /** Sem ninguém mexer, uma sessão abandonada volta para o início. */
        private const val ABANDON_MS = 3 * 60_000L

        /** Papel de tirinha 5 × 15 cm (2 × 6 polegadas). */
        val STRIP_MEDIA = android.print.PrintAttributes.MediaSize("revela_tirinha", "Tirinha 5 × 15 cm", 2000, 6000)
    }
}
