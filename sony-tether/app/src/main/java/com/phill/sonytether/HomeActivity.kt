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
 * Tela de abertura: o fotógrafo escolhe como vai usar o Revela agora. O Revela (captura, edição,
 * venda e entrega) ou a Revela Cabine (a foto grande para o convidado escolher o filtro e baixar
 * pelo QR). Um só app, uma só chave de ativação.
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

    private fun buildUi() {
        val dp = ui::dp
        // Lado a lado só se couberem (tablet deitado); em pé, um embaixo do outro. A coluna nunca passa da tela.
        val width = resources.configuration.screenWidthDp
        val landscape = width >= 1100
        val cards = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            addView(
                card(
                    R.drawable.ic_photo_camera, "Revela",
                    "Para você, fotógrafo",
                    "Câmera no cabo, presets e edição, galeria e QR para o cliente, impressão, Pix e Fotop. Separa sozinho as tremidas, de olhos fechados e repetidas.",
                    Mode.PHOTOGRAPHER,
                ),
                if (landscape) LinearLayout.LayoutParams(0, MATCH_PARENT, 1f) else ui.wrap(),
            )
            addView(
                card(
                    R.drawable.ic_auto_awesome, "Eventos Pro",
                    "Para o convidado",
                    "A foto aparece grande, o convidado escolhe o filtro e baixa no celular pelo QR Code. Também envia e imprime na hora.",
                    Mode.CABINE,
                ),
                if (landscape) LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginStart = dp(20) } else ui.wrap(16),
            )
            addView(
                card(
                    R.drawable.ic_photo_library, "Cabine de Fotos",
                    "O convidado se fotografa",
                    "Tablet ou celular no suporte: 4 fotos com contagem e poses, a tirinha montada pelo convidado, impressa, no celular pelo QR ou em versão story.",
                    Mode.BOOTH,
                ),
                if (landscape) LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginStart = dp(20) } else ui.wrap(16),
            )
            addView(
                card(
                    R.drawable.ic_directions_run, "Revela Auto",
                    "Só o celular, no tripé",
                    "A câmera do celular fotografa sozinha quando o atleta cruza a linha. Rajada curta, seleção automática e envio para Banlek, Drive ou Fotop.",
                    Mode.AUTO,
                ),
                if (landscape) LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginStart = dp(20) } else ui.wrap(16),
            )
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(48), dp(28), dp(32))
            addView(ui.text("Revela", 40f, Palette.GOLD, bold = true).apply { gravity = Gravity.CENTER; letterSpacing = 0.04f })
            addView(ui.text("Como você vai usar agora?", 18f, Palette.TEXT2).apply { gravity = Gravity.CENTER }, ui.wrap(6))
            addView(cards, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(36) })
            addView(
                ui.text("Dá para trocar depois nos Ajustes de cada modo. Versão ${BuildConfig.VERSION_NAME}", 12f, Palette.TEXT3).apply { gravity = Gravity.CENTER },
                ui.wrap(28),
            )
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Palette.BACKGROUND)
            addView(ScrollView(this@HomeActivity).apply {
                isFillViewport = true
                addView(FrameLayout(this@HomeActivity).apply {
                    addView(column, FrameLayout.LayoutParams(if (width >= 1260) dp(1200) else MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
                })
            }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
    }

    private fun card(icon: Int, title: String, subtitle: String, text: String, mode: Mode) = LinearLayout(this).apply {
        val dp = ui::dp
        orientation = LinearLayout.VERTICAL
        setPadding(dp(26), dp(26), dp(26), dp(26))
        val last = lastMode(this@HomeActivity) == mode
        background = ui.ripple(ui.rounded(Palette.CARD, 22, if (last) Palette.GOLD_DEEP else Palette.STROKE, if (last) 2 else 1), 22)
        isClickable = true
        contentDescription = title
        setOnClickListener { open(mode, null) }
        addView(FrameLayout(this@HomeActivity).apply {
            background = ui.rounded(0x26E9B45A, 18)
            addView(ui.icon(icon, Palette.GOLD, 34), FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(64), dp(64)))
        addView(ui.text(title, 26f, Palette.TEXT, bold = true), ui.wrap(18))
        addView(ui.text(subtitle, 15f, Palette.GOLD), ui.wrap(2))
        addView(ui.text(text, 15f, Palette.TEXT2).apply { setLineSpacing(0f, 1.15f) }, ui.wrap(12))
        if (last) addView(ui.text("Último usado", 12f, Palette.TEXT3), ui.wrap(14))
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
