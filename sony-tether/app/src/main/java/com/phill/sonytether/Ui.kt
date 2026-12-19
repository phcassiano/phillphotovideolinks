package com.phill.sonytether

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/** Cores do app (as mesmas de res/values/colors.xml, usadas aqui no código). */
/**
 * Cores no estilo do Lightroom: cinzas neutros (grafite, sem tom azulado), painéis lisos e o
 * dourado do Revela só como destaque, no lugar do azul do Lightroom.
 */
object Palette {
    const val BACKGROUND = 0xFF141414.toInt()
    const val PANEL = 0xFF1C1C1C.toInt()
    const val CARD = 0xFF242424.toInt()
    const val STROKE = 0xFF333333.toInt()
    const val ROW = 0xFF2E2E2E.toInt()
    const val TEXT = 0xFFE8E8E8.toInt()
    const val TEXT2 = 0xFFA3A3A3.toInt()
    const val TEXT3 = 0xFF6E6E6E.toInt()
    const val GOLD = 0xFFE9B45A.toInt()
    const val GOLD_DEEP = 0xFFC98A2E.toInt()
    const val GREEN = 0xFF4CD38A.toInt()
    const val RED = 0xFFFF6B6B.toInt()
    const val PINK = 0xFFFF5A7A.toInt()
    const val SCRIM = 0x99000000.toInt()
}

/** Botão que fica translúcido quando desligado (os nossos não têm estado visual próprio). */
class RowButton(context: Context) : Button(context) {
    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.38f
    }
}

/** Peças da tela feitas em código: cartões, linhas com ícone, botões. */
/** Texto de bloco: o nome em cima e, menor e mais apagado, o estado atual embaixo. */
fun tileText(title: String, detail: String): CharSequence =
    android.text.SpannableString("$title\n$detail").apply {
        val start = title.length + 1
        setSpan(android.text.style.RelativeSizeSpan(0.86f), start, length, 0)
        setSpan(android.text.style.ForegroundColorSpan(Palette.TEXT2), start, length, 0)
    }

class Ui(private val context: Context) {
    private val density = context.resources.displayMetrics.density

    fun dp(value: Int) = (value * density).toInt()

    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun text(text: String, sp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        this.text = text
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (bold) typeface = medium
        includeFontPadding = false
        setLineSpacing(0f, 1.15f)
    }

    fun icon(res: Int, color: Int, sizeDp: Int = 24) = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    fun rounded(color: Int, radiusDp: Int, stroke: Int? = null, strokeDp: Int = 1) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(strokeDp), stroke)
    }

    fun gradient(orientation: GradientDrawable.Orientation, vararg colors: Int, radiusDp: Int = 0) =
        GradientDrawable(orientation, colors).apply { cornerRadius = dp(radiusDp).toFloat() }

    /** Fundo com o efeito de toque do Android, nos mesmos cantos arredondados. */
    fun ripple(content: Drawable?, radiusDp: Int, color: Int = 0x33FFFFFF) =
        RippleDrawable(ColorStateList.valueOf(color), content, rounded(Color.WHITE, radiusDp))

    fun card() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Palette.CARD, 10)
        setPadding(dp(14), dp(12), dp(14), dp(14))
    }

    /** Título do cartão: ícone dourado + nome em versalete. */
    fun cardTitle(iconRes: Int, title: String) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(icon(iconRes, Palette.GOLD, 16))
        addView(text(title.uppercase(), 11f, Palette.TEXT2, bold = true).apply {
            letterSpacing = 0.12f
            setPadding(dp(8), 0, 0, 0)
        })
        setPadding(0, 0, 0, dp(12))
    }

    private fun base(text: String, iconRes: Int?, onClick: () -> Unit) = RowButton(context).apply {
        this.text = text
        isAllCaps = false
        textSize = 15f
        typeface = medium
        stateListAnimator = null
        minHeight = 0
        minimumHeight = 0
        minWidth = 0
        minimumWidth = 0
        compoundDrawablePadding = dp(12)
        setPadding(dp(14), 0, dp(12), 0)
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        if (iconRes != null) setIcon(this, iconRes)
        setOnClickListener { onClick() }
    }

    /** Linha de cartão: ícone, texto e (para escolhas) a seta à direita. */
    fun row(iconRes: Int, text: String, chevron: Boolean = true, color: Int = Palette.TEXT, onClick: () -> Unit) =
        base(text, iconRes, onClick).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(color)
            background = ripple(rounded(Palette.ROW, 8), 8)
            compoundDrawableTintList = ColorStateList.valueOf(if (color == Palette.TEXT) Palette.TEXT2 else color)
            if (chevron) setEnd(this, R.drawable.ic_chevron_right)
        }

    /** Ação principal: dourado, texto escuro. */
    fun primary(iconRes: Int?, text: String, onClick: () -> Unit) = base(text, iconRes, onClick).apply {
        gravity = Gravity.CENTER
        setTextColor(0xFF1A1307.toInt())
        background = ripple(rounded(Palette.GOLD, 8), 8, 0x40FFFFFF)
        compoundDrawableTintList = ColorStateList.valueOf(0xFF1A1307.toInt())
    }

    /** Bloco grande da grade: ícone em cima e o nome embaixo, fácil de acertar com o dedo no evento. */
    fun tile(iconRes: Int, text: String, primary: Boolean = false, onClick: () -> Unit) = RowButton(context).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        typeface = medium
        stateListAnimator = null
        minHeight = 0
        minimumHeight = 0
        minWidth = 0
        minimumWidth = 0
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = android.text.TextUtils.TruncateAt.END
        compoundDrawablePadding = dp(8)
        setPadding(dp(10), dp(14), dp(10), dp(12))
        setCompoundDrawablesRelative(null, sized(iconRes, 26), null, null)
        val ink = if (primary) 0xFF1A1307.toInt() else Palette.TEXT
        setTextColor(ink)
        // Como no Lightroom: ícones claros e neutros; o dourado fica para a ação principal.
        compoundDrawableTintList = ColorStateList.valueOf(if (primary) ink else Palette.TEXT)
        background = if (primary) ripple(rounded(Palette.GOLD, 8), 8, 0x40FFFFFF) else ripple(rounded(Palette.ROW, 8), 8)
        setOnClickListener { onClick() }
    }

    /** Grade de duas colunas com os blocos acima. */
    fun grid(vararg tiles: View, heightDp: Int = 96): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        tiles.toList().chunked(2).forEachIndexed { i, pair ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                pair.forEachIndexed { j, tile ->
                    addView(tile, LinearLayout.LayoutParams(0, dp(heightDp), 1f).apply { if (j == 1) marginStart = dp(10) })
                }
                if (pair.size == 1) addView(View(context), LinearLayout.LayoutParams(0, dp(heightDp), 1f).apply { marginStart = dp(10) })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { if (i > 0) topMargin = dp(10) })
        }
    }

    fun setIcon(button: Button, iconRes: Int) {
        val end = button.compoundDrawablesRelative[2]
        button.setCompoundDrawablesRelative(sized(iconRes, 20), null, end, null)
    }

    private fun setEnd(button: Button, iconRes: Int) {
        button.setCompoundDrawablesRelative(button.compoundDrawablesRelative[0], null, sized(iconRes, 20), null)
    }

    private fun sized(res: Int, sizeDp: Int) = context.getDrawable(res)!!.mutate().apply { setBounds(0, 0, dp(sizeDp), dp(sizeDp)) }

    /** Controle deslizante como o do Lightroom: trilho fino cinza e bolinha branca pequena. */
    fun styleSlider(bar: SeekBar) {
        val track = rounded(0x40FFFFFF, 1)
        val fill = ClipDrawable(rounded(0x00000000, 1), Gravity.START, ClipDrawable.HORIZONTAL)
        bar.progressDrawable = LayerDrawable(arrayOf(track, fill)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
        bar.minHeight = dp(2)
        bar.maxHeight = dp(2)
        bar.thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setSize(dp(16), dp(16))
        }
        bar.splitTrack = false
        bar.background = null
    }

    /** Pequena etiqueta arredondada (versão, ORIGINAL…). */
    fun pill(text: String, textColor: Int, background: Int, stroke: Int? = null) = text(text, 10f, textColor, bold = true).apply {
        letterSpacing = 0.1f
        this.background = rounded(background, 20, stroke)
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }

    /** Bolinha de cor (estado da conexão). */
    fun dot(color: Int) = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        layoutParams = LinearLayout.LayoutParams(dp(10), dp(10))
    }

    fun setDotColor(view: View, color: Int) {
        (view.background as GradientDrawable).setColor(color)
    }

    fun matchWidth(heightDp: Int, topDp: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, dp(heightDp)).apply { topMargin = dp(topDp) }

    fun wrap(topDp: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(topDp) }
}
