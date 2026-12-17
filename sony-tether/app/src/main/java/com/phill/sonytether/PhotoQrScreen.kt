package com.phill.sonytether

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import java.time.LocalDate

/**
 * Tela cheia "foto com QR": a foto inteira e, num painel ao lado (deitado) ou embaixo (em pé), o
 * nome do evento, quem fotografou e o QR Code para a pessoa baixar a foto no celular. Nas cores do Revela (escuro e dourado).
 */
object PhotoQrScreen {
    class Content(
        val photo: Bitmap,
        val url: String,
        val title: String = "Sua foto está pronta",
        val event: String = "",
        val byline: String = "",
        val logo: Bitmap? = null,
        val date: LocalDate = LocalDate.now(),
        /** Wi-Fi para o convidado entrar antes (nome e o texto do QR de Wi-Fi); vazio, só o QR da foto. */
        val wifiName: String = "",
        val wifiQr: String? = null,
    )

    fun build(context: Context, content: Content, onClose: () -> Unit): View {
        val ui = Ui(context)
        fun dp(v: Int) = ui.dp(v)
        val portrait = context.resources.configuration.screenHeightDp > context.resources.configuration.screenWidthDp
        val qrSize = if (portrait) 196 else 240

        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // Traço dourado acima do título.
            addView(View(context).apply { background = ui.rounded(Palette.GOLD, 2) }, LinearLayout.LayoutParams(dp(56), dp(4)))
            addView(ui.text(content.title, if (portrait) 36f else 32f, Color.WHITE, bold = true).apply {
                setShadowLayer(12f, 0f, 2f, 0x80000000.toInt())
            }, ui.wrap(14))
            if (content.event.isNotBlank()) addView(ui.text(content.event, 20f, Palette.GOLD, bold = true).apply {
                letterSpacing = 0.02f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, ui.wrap(6))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.icon(R.drawable.ic_qr_code_2, Palette.TEXT2, 20))
                addView(ui.text("Aponte a câmera do celular para o QR Code", 16f, Palette.TEXT2), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(10) })
            }, ui.wrap(14))
            if (content.byline.isNotBlank()) addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val badge = FrameLayout(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Palette.CARD)
                        setStroke(dp(2), Palette.GOLD)
                    }
                    clipToOutline = true
                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                    if (content.logo != null) {
                        addView(ImageView(context).apply {
                            setImageBitmap(content.logo)
                            scaleType = ImageView.ScaleType.CENTER_INSIDE
                            setPadding(dp(5), dp(5), dp(5), dp(5))
                        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                    } else {
                        addView(ui.icon(R.drawable.ic_photo_camera, Palette.GOLD, 18), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
                    }
                }
                addView(badge, LinearLayout.LayoutParams(dp(40), dp(40)))
                addView(ui.text("por ${content.byline}", 16f, Palette.TEXT), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
            }, ui.wrap(12))
            addView(ui.text(
                if (content.wifiQr != null) "Primeiro entre no Wi-Fi \"${content.wifiName}\", depois baixe a foto"
                else "No mesmo Wi-Fi do tablet · não precisa de internet", 12f, Palette.TEXT3), ui.wrap(14))
        }

        // QR num cartão branco arredondado, com margem clara para o celular ler fácil.
        fun qrCard(text: String, description: String) = FrameLayout(context).apply {
            background = ui.rounded(Color.WHITE, 18)
            elevation = dp(6).toFloat()
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = description
            addView(ImageView(context).apply {
                setImageBitmap(QrCode.encode(text).toBitmap(10))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        val wifiQr = content.wifiQr
        // Com Wi-Fi: dois passos lado a lado, 1 entra na rede e 2 baixa a foto.
        val qr: View = if (wifiQr == null) qrCard(content.url, "QR Code para baixar a foto") else LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            val size = if (portrait) 184 else 150
            fun step(label: String, card: View) = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(ui.text(label, 15f, Palette.GOLD, bold = true))
                addView(card, LinearLayout.LayoutParams(dp(size), dp(size)).apply { topMargin = dp(10) })
            }
            addView(step("1  Entre no Wi-Fi", qrCard(wifiQr, "QR Code do Wi-Fi")))
            addView(step("2  Baixe a foto", qrCard(content.url, "QR Code para baixar a foto")), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(24) })
        }

        // A foto aparece inteira (com moldura, se houver); o fundo é a própria foto bem desfocada e
        // escurecida, e o texto fica num painel escuro sólido para ler bem sobre qualquer imagem.
        val panel = LinearLayout(context).apply {
            background = ui.rounded(0xF20D0D10.toInt(), 22, Palette.STROKE)
            if (portrait && wifiQr == null) {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(28), dp(24), dp(24), dp(24))
                addView(info, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(qr, LinearLayout.LayoutParams(dp(qrSize), dp(qrSize)).apply { marginStart = dp(20) })
            } else {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(28), dp(28), dp(28), dp(28))
                addView(info, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                val side = if (wifiQr == null) dp(qrSize) else WRAP_CONTENT
                addView(qr, LinearLayout.LayoutParams(side, side).apply { topMargin = dp(22) })
            }
        }
        val picture = ImageView(context).apply {
            setImageBitmap(content.photo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            elevation = dp(8).toFloat()
        }
        val body = LinearLayout(context).apply {
            orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setPadding(dp(24), dp(76), dp(24), dp(24))
            if (portrait) {
                addView(picture, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(panel, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(20) })
            } else {
                gravity = Gravity.CENTER_VERTICAL
                addView(picture, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
                addView(panel, LinearLayout.LayoutParams(dp(400), WRAP_CONTENT).apply { marginStart = dp(24) })
            }
        }
        val blurred = Bitmap.createScaledBitmap(content.photo, 24, maxOf(1, 24 * content.photo.height / content.photo.width), true)

        val d = content.date
        val date = ui.text("%02d · %02d · %d".format(d.dayOfMonth, d.monthValue, d.year), 18f, 0xD9FFFFFF.toInt()).apply {
            letterSpacing = 0.12f
            setShadowLayer(10f, 0f, 1f, 0x99000000.toInt())
        }
        val close = ImageView(context).apply {
            setImageResource(R.drawable.ic_chevron_right)
            rotation = 180f
            imageTintList = android.content.res.ColorStateList.valueOf(0xE6FFFFFF.toInt())
            contentDescription = "Fechar"
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = ui.ripple(ui.rounded(0xB3141418.toInt(), 22, 0x33FFFFFF), 22)
            setOnClickListener { onClose() }
        }

        return FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            addView(ImageView(context).apply {
                setImageBitmap(blurred)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(View(context).apply { setBackgroundColor(0xC70D0D10.toInt()) }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(body, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(close, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.START).apply {
                topMargin = dp(18)
                marginStart = dp(18)
            })
            addView(date, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                topMargin = dp(26)
                marginEnd = dp(28)
            })
        }
    }
}
