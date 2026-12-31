package com.phill.sonytether

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Tela de abertura: o fotógrafo escolhe como vai usar o Revela agora. Os modos ficam em dois grupos
 * (você fotografa / fotografa sozinho), com o último usado num atalho no topo e, em cada cartão, do que
 * o modo precisa (câmera no cabo, só o tablet, só o celular). Um só app, uma só chave de ativação.
 *
 * Câmera ligada no cabo com o app fechado: abre direto no último modo usado, sem perguntar.
 */
class HomeActivity : Activity() {

    enum class Mode(val key: String) { PHOTOGRAPHER("revela"), CABINE("cabine"), BOOTH("tirinha"), AUTO("auto") }

    private val ui by lazy { Ui(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            // O Auto usa a câmera do celular: câmera no cabo abre o último modo de câmera no cabo.
            open(lastMode(this)?.takeIf { it != Mode.AUTO && it != Mode.BOOTH } ?: Mode.PHOTOGRAPHER, intent)
            return
        }
        buildUi()
    }

    /** Um modo na tela de escolha: o que é, a promessa em uma linha, o que faz e do que precisa. */
    private class Option(
        val mode: Mode,
        val icon: Int,
        val title: String,
        val promise: String,
        val points: List<String>,
        val needs: String,
        val needsIcon: Int,
    )

    private val options = listOf(
        Option(
            Mode.PHOTOGRAPHER, R.drawable.ic_photo_camera, "Revela", "Seu estúdio no evento",
            listOf("Presets e edição", "Galeria e QR para o cliente", "Venda, Pix, impressão e Fotop"),
            "Câmera no cabo ou Wi-Fi", R.drawable.ic_usb,
        ),
        Option(
            Mode.CABINE, R.drawable.ic_auto_awesome, "Eventos Pro", "O convidado escolhe o filtro",
            listOf("A foto aparece grande na tela", "Filtro escolhido na hora", "Baixa pelo QR ou sai impressa"),
            "Câmera no cabo + tablet", R.drawable.ic_usb,
        ),
        Option(
            Mode.BOOTH, R.drawable.ic_photo_library, "Cabine de Fotos", "O convidado se fotografa",
            listOf("4 fotos com contagem e poses", "Tirinha montada pelo convidado", "Impressa, QR ou story"),
            "Só o tablet ou celular", R.drawable.ic_tv,
        ),
        Option(
            Mode.AUTO, R.drawable.ic_directions_run, "Revela Auto", "Fotografa sozinho na corrida",
            listOf("Dispara quando o atleta passa", "Separa as nítidas", "Envia para Banlek, Drive ou Fotop"),
            "Só o celular no tripé", R.drawable.ic_photo_camera,
        ),
    )

    private fun buildUi() {
        val dp = ui::dp
        val width = resources.configuration.screenWidthDp
        // Três tamanhos: celular (lista compacta), tablet em pé (2 por linha) e tablet deitado (4 lado a lado).
        val compact = width < 600
        val wide = width >= 1100
        val last = lastMode(this)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(if (compact) 20 else 40), dp(if (compact) 28 else 40), dp(if (compact) 20 else 40), dp(28))
        }
        // Cabeçalho: marca à esquerda e a pergunta, curta e direta.
        column.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.text("Revela", if (compact) 26f else 30f, Palette.GOLD, bold = true).apply { letterSpacing = 0.04f })
            addView(android.view.View(this@HomeActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(ui.pill("v${BuildConfig.VERSION_NAME}", Palette.TEXT3, 0x00000000, Palette.STROKE))
        })
        column.addView(ui.text("O que vamos fazer hoje?", if (compact) 28f else 36f, Palette.TEXT, bold = true), ui.wrap(if (compact) 18 else 26))
        column.addView(ui.text("Escolha o modo. Dá para trocar depois nos Ajustes de cada um.", 15f, Palette.TEXT2), ui.wrap(6))

        // Atalho para o último modo: quem volta ao app quase sempre quer o mesmo de antes.
        options.firstOrNull { it.mode == last }?.let { o ->
            column.addView(continueBar(o, compact), ui.wrap(if (compact) 20 else 28))
        }

        // Dois grupos pelo jeito de trabalhar: quem aperta o botão.
        val groups = listOf(
            "Você fotografa" to options.filter { it.mode == Mode.PHOTOGRAPHER || it.mode == Mode.CABINE },
            "Fotografa sozinho" to options.filter { it.mode == Mode.BOOTH || it.mode == Mode.AUTO },
        )
        val sections = LinearLayout(this).apply { orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        groups.forEachIndexed { gi, (label, list) ->
            val section = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            section.addView(ui.text(label.uppercase(), 13f, Palette.TEXT3, bold = true).apply { letterSpacing = 0.12f })
            val row = LinearLayout(this).apply {
                orientation = if (compact) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                isBaselineAligned = false
            }
            list.forEachIndexed { i, o ->
                val view = if (compact) compactCard(o, o.mode == last) else card(o, o.mode == last)
                row.addView(
                    view,
                    if (compact) ui.wrap(if (i == 0) 0 else 12)
                    else LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(16) },
                )
            }
            section.addView(row, ui.wrap(12))
            sections.addView(
                section,
                if (wide) LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (gi > 0) marginStart = dp(28) }
                else ui.wrap(if (gi == 0) 0 else 28),
            )
        }
        column.addView(sections, ui.wrap(if (compact) 26 else 34))
        column.addView(ui.text("Um app, uma chave de ativação para todos os modos.", 12f, Palette.TEXT3).apply { gravity = Gravity.CENTER }, ui.wrap(28))

        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Palette.BACKGROUND)
            addView(ScrollView(this@HomeActivity).apply {
                isFillViewport = true
                addView(FrameLayout(this@HomeActivity).apply {
                    addView(column, FrameLayout.LayoutParams(if (width >= 1360) dp(1280) else MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
                })
            }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
    }

    private fun iconTile(o: Option, sizeDp: Int) = FrameLayout(this).apply {
        background = ui.rounded(0x26E9B45A, sizeDp / 4)
        addView(ui.icon(o.icon, Palette.GOLD, sizeDp / 2), FrameLayout.LayoutParams(ui.dp(sizeDp / 2), ui.dp(sizeDp / 2), Gravity.CENTER))
    }

    /** Barra dourada "Continuar em …": a ação mais provável, a maior e mais fácil de acertar. */
    private fun continueBar(o: Option, compact: Boolean) = LinearLayout(this).apply {
        val dp = ui::dp
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), dp(14), dp(18), dp(14))
        background = ui.ripple(ui.rounded(Palette.GOLD, 18), 18, 0x40FFFFFF)
        isClickable = true
        contentDescription = "Continuar em ${o.title}"
        setOnClickListener { open(o.mode, null) }
        val ink = 0xFF1A1307.toInt()
        addView(FrameLayout(this@HomeActivity).apply {
            background = ui.rounded(0x33000000, 12)
            addView(ui.icon(o.icon, ink, 24), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(46), dp(46)))
        addView(LinearLayout(this@HomeActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.text("Continuar de onde parou", 13f, 0xB31A1307.toInt()))
            addView(ui.text(o.title, if (compact) 20f else 22f, ink, bold = true))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
        addView(ui.icon(R.drawable.ic_chevron_right, ink, 28))
    }

    /** Cartão de tablet: ícone, nome, promessa, 3 pontos curtos e, no pé, do que precisa. */
    private fun card(o: Option, last: Boolean) = LinearLayout(this).apply {
        val dp = ui::dp
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(22), dp(22), dp(20))
        background = ui.ripple(ui.rounded(Palette.CARD, 20, if (last) Palette.GOLD_DEEP else Palette.STROKE, if (last) 2 else 1), 20)
        isClickable = true
        contentDescription = o.title
        setOnClickListener { open(o.mode, null) }
        addView(LinearLayout(this@HomeActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(iconTile(o, 56), LinearLayout.LayoutParams(dp(56), dp(56)))
            addView(android.view.View(this@HomeActivity), LinearLayout.LayoutParams(0, 1, 1f))
            if (last) addView(ui.pill("ÚLTIMO USADO", Palette.GOLD, 0x1FE9B45A, Palette.GOLD_DEEP))
        })
        addView(ui.text(o.title, 24f, Palette.TEXT, bold = true), ui.wrap(16))
        addView(ui.text(o.promise, 15f, Palette.GOLD), ui.wrap(2))
        for (p in o.points) addView(LinearLayout(this@HomeActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.dot(Palette.TEXT3), LinearLayout.LayoutParams(dp(5), dp(5)))
            addView(ui.text(p, 14f, Palette.TEXT2), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(10) })
        }, ui.wrap(8))
        addView(needs(o), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(20) })
    }

    /** Do que o modo precisa: evita abrir o modo errado sem a câmera ligada. */
    private fun needs(o: Option) = LinearLayout(this).apply {
        val dp = ui::dp
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(6), dp(12), dp(6))
        background = ui.rounded(Palette.ROW, 14)
        addView(ui.icon(o.needsIcon, Palette.TEXT2, 16))
        addView(ui.text(o.needs, 12f, Palette.TEXT2), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(6) })
    }

    /** No celular: linha com ícone, nome, promessa e o que precisa, e a seta. */
    private fun compactCard(o: Option, last: Boolean) = LinearLayout(this).apply {
        val dp = ui::dp
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(16), dp(12), dp(16))
        background = ui.ripple(ui.rounded(Palette.CARD, 18, if (last) Palette.GOLD_DEEP else Palette.STROKE, if (last) 2 else 1), 18)
        isClickable = true
        contentDescription = o.title
        setOnClickListener { open(o.mode, null) }
        addView(iconTile(o, 48), LinearLayout.LayoutParams(dp(48), dp(48)))
        addView(LinearLayout(this@HomeActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.text(o.title, 19f, Palette.TEXT, bold = true))
            addView(ui.text(o.promise, 14f, Palette.GOLD), ui.wrap(1))
            addView(needs(o), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
        addView(ui.icon(R.drawable.ic_chevron_right, Palette.TEXT3, 24))
    }

    /** Abre o modo e fecha esta tela; [usb] repassa o aviso de câmera ligada. */
    private fun open(mode: Mode, usb: Intent?) {
        remember(this, mode)
        val target = Intent(this, when (mode) {
            Mode.CABINE -> CabineActivity::class.java
            Mode.AUTO -> com.phill.sonytether.auto.AutoActivity::class.java
            Mode.BOOTH -> com.phill.sonytether.booth.BoothActivity::class.java
            Mode.PHOTOGRAPHER -> MainActivity::class.java
        })
        usb?.let {
            target.action = it.action
            it.extras?.let(target::putExtras)
        }
        startActivity(target)
        finish()
    }

    companion object {
        private const val PREFS = "home"
        private const val KEY_MODE = "mode"

        fun lastMode(context: Context): Mode? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, null)
                ?.let { key -> Mode.values().firstOrNull { it.key == key } }

        fun remember(context: Context, mode: Mode) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode.key).apply()

        private var cameraOwner: java.lang.ref.WeakReference<Activity>? = null

        /**
         * Só um modo fala com a câmera por vez: abrir o Revela fecha a Cabine (e vice-versa), senão
         * as duas telas ficam disputando o cabo e a câmera recusa os comandos.
         */
        fun takeCamera(activity: Activity) {
            val previous = cameraOwner?.get()
            cameraOwner = java.lang.ref.WeakReference(activity)
            if (previous != null && previous !== activity && !previous.isFinishing && !previous.isDestroyed) {
                DiagLog.add("modo ${activity.javaClass.simpleName} assumiu a câmera; fechando ${previous.javaClass.simpleName}")
                previous.finish()
            }
        }

        /** "Trocar de modo", nos Ajustes de cada modo: volta para a tela de escolha. */
        fun switchMode(from: Activity) {
            from.startActivity(Intent(from, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            from.finish()
        }
    }
}
