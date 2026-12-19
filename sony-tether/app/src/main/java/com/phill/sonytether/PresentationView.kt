package com.phill.sonytether

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Exibição em tela cheia no próprio tablet: as fotos se revezam com uma transição suave e um
 * zoom lento; cada foto nova entra na hora ("ao vivo"). Tocar mostra os controles; para sair é
 * preciso segurar o botão, para quem está olhando não fechar sem querer.
 */
@SuppressLint("ViewConstructor")
class PresentationView(context: Context, private val ui: Ui, private val source: Source) : FrameLayout(context) {

    interface Source {
        /** Fotos que entram na exibição agora, da mais antiga para a mais nova. */
        fun presentationPhotos(): List<SessionPhoto>

        /** Imagem da foto com o visual atual; [done] na thread da tela (null se não abriu). */
        fun renderForPresentation(photo: SessionPhoto, done: (Bitmap?) -> Unit)

        fun exitPresentation()

        /** A foto que acabou de entrar (para a tela girar conforme ela). */
        fun onPresentationPhoto(bitmap: Bitmap) {}
    }

    var intervalMs = 6000L

    /** "Foto 023" no canto, para quem quiser pedir a foto pelo número. */
    var showNumbers = false

    private val animators = ArrayList<Animator>()

    private val images = listOf(image(), image())
    private var front = 0
    private val caption = ui.text("", 14f, 0xCCFFFFFF.toInt()).apply {
        setShadowLayer(8f, 0f, 1f, Color.BLACK)
        setPadding(ui.dp(24), 0, ui.dp(24), ui.dp(20))
    }
    private val waiting = ui.text("As fotos aparecem aqui assim que forem tiradas.", 18f, 0xCCFFFFFF.toInt()).apply {
        gravity = Gravity.CENTER
    }
    private val playButton = control("Pausar") { togglePause() }
    private val controls = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        background = ui.rounded(0xCC111114.toInt(), 28, 0x33FFFFFF)
        setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
        addView(control("‹ Anterior") { step(-1) })
        addView(playButton)
        addView(control("Próxima ›") { step(1) })
        addView(exitButton())
        visibility = View.GONE
    }

    /** Números já mostrados: os que faltam aqui são fotos novas e passam na frente. */
    private val seen = HashSet<Int>()
    private var current: SessionPhoto? = null
    private var shownAt = 0L
    private var paused = false
    private var loading = false
    private var running = false

    init {
        setBackgroundColor(Color.BLACK)
        images.forEach { addView(it, LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
        addView(waiting, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(caption, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
        addView(controls, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = ui.dp(28)
        })
        isClickable = true
        setOnClickListener { showControls() }
        keepScreenOn = true
    }

    private fun image() = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        alpha = 0f
    }

    private fun control(text: String, onClick: () -> Unit) = ui.text(text, 15f, Color.WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(12))
        background = ui.ripple(null, 20)
        setOnClickListener {
            onClick()
            showControls()
        }
    }

    /** Sair só segurando por 1,5 s. */
    @SuppressLint("ClickableViewAccessibility")
    private fun exitButton() = ui.text("Sair (segure)", 15f, Palette.GOLD, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(12))
        val exit = Runnable { source.exitPresentation() }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.alpha = 0.6f
                    postDelayed(exit, 1500)
                    showControls()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.alpha = 1f
                    removeCallbacks(exit)
                }
            }
            true
        }
    }

    private val hideControls = Runnable { controls.visibility = View.GONE }

    private fun showControls() {
        controls.visibility = View.VISIBLE
        removeCallbacks(hideControls)
        postDelayed(hideControls, 4000)
    }

    private fun togglePause() {
        paused = !paused
        playButton.text = if (paused) "Continuar" else "Pausar"
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val list = source.presentationPhotos()
            waiting.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            val fresh = list.firstOrNull { it.number !in seen }
            val elapsed = SystemClock.uptimeMillis() - shownAt
            when {
                loading || list.isEmpty() -> Unit
                current == null || current !in list -> show(fresh ?: list.last())
                // Foto nova: entra logo (depois de um respiro para a atual não piscar).
                fresh != null && elapsed > 2000 -> show(fresh)
                !paused && elapsed >= intervalMs -> step(1)
            }
            postDelayed(this, 1000)
        }
    }

    fun start() {
        running = true
        seen.clear()
        // O que já existe conta como visto; as próximas fotos entram "ao vivo".
        source.presentationPhotos().dropLast(1).forEach { seen += it.number }
        post(tick)
        showControls()
    }

    fun stop() {
        running = false
        removeCallbacks(tick)
        removeCallbacks(hideControls)
        animators.forEach { it.cancel() }
        animators.clear()
    }

    private companion object {
        const val FADE_MS = 700L
        const val ZOOM = 1.04f
    }

    private fun step(direction: Int) {
        val list = source.presentationPhotos()
        if (list.isEmpty()) return
        val index = list.indexOf(current)
        val next = if (index < 0) list.last() else list[((index + direction) % list.size + list.size) % list.size]
        show(next)
    }

    private fun show(photo: SessionPhoto) {
        loading = true
        seen += photo.number
        source.renderForPresentation(photo) { bitmap ->
            loading = false
            if (!running || bitmap == null) return@renderForPresentation
            current = photo
            shownAt = SystemClock.uptimeMillis()
            val back = images[1 - front]
            val old = images[front]
            back.setImageBitmap(bitmap)
            source.onPresentationPhoto(bitmap)
            animators.forEach { it.cancel() }
            animators.clear()
            animators += ObjectAnimator.ofFloat(back, View.ALPHA, back.alpha, 1f).setDuration(FADE_MS)
            // Zoom bem lento enquanto a foto fica na tela.
            animators += ObjectAnimator.ofFloat(back, View.SCALE_X, 1f, ZOOM).setDuration(intervalMs + 1500)
            animators += ObjectAnimator.ofFloat(back, View.SCALE_Y, 1f, ZOOM).setDuration(intervalMs + 1500)
            animators += ObjectAnimator.ofFloat(old, View.ALPHA, old.alpha, 0f).setDuration(FADE_MS).apply {
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (images[front] !== old) old.setImageDrawable(null)
                    }
                })
            }
            animators.forEach { it.start() }
            back.bringToFront()
            waiting.bringToFront()
            caption.bringToFront()
            controls.bringToFront()
            front = 1 - front
            caption.text = if (showNumbers) "Foto ${SalesSettings.label(photo.number)}" else ""
        }
    }
}
