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
import com.phill.sonytether.MainActivity.Companion.MUTED
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Parte da tela do fotógrafo (MainActivity): Assinatura, Ajustes e Diagnóstico.

/**
 * Libera as funções pagas (receber fotos, entregar). Sem assinatura ativa, mostra o aviso
 * (uma vez por abertura do app quando [quiet], para a reconexão automática não insistir).
 */
internal fun MainActivity.requireLicense(quiet: Boolean = false): Boolean {
    val state = license.state()
    if (state.active) return true
    if (!quiet || !paywallShown) showPaywall(state)
    return false
}

internal fun MainActivity.updateLicense() {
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
internal fun MainActivity.showSettings() {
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
        addView(Switch(this@showSettings).apply {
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
        addView(Switch(this@showSettings).apply {
            text = "Ler o número de peito (corridas)"
            isChecked = readBibs
            setTextColor(Palette.TEXT)
            setPadding(0, dp(12), 0, 0)
            setOnCheckedChangeListener { _, on -> readBibs = on }
        })
        addView(ui.text(
            "O número vai na miniatura (#1234), no começo do nome do arquivo enviado (1234_…) e na busca: Mostrar › Número de peito. " +
                "Na galeria do QR, o atleta digita o número e vê só as fotos dele. Lido no tablet, sem internet.",
            12f, Palette.TEXT3,
        ), ui.wrap(4))
        addView(Switch(this@showSettings).apply {
            text = "No modo cliente e na exibição, girar a tela conforme a foto"
            isChecked = autoRotate
            setTextColor(Palette.TEXT)
            setPadding(0, dp(18), 0, dp(4))
            setOnCheckedChangeListener { _, on ->
                autoRotate = on
                followCurrentPhoto()
            }
        })
        addView(ui.row(R.drawable.ic_auto_awesome, "Trocar de modo (Eventos Pro, Cabine de Fotos, Auto)", onClick = close { HomeActivity.switchMode(this@showSettings) }), ui.matchWidth(48, 22))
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

internal fun MainActivity.showPaywall(state: LicenseManager.State = license.state()) {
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

internal fun MainActivity.openSubscribe() {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${LicenseManager.SUBSCRIBE_URL}?aparelho=${license.deviceCode}"))) }
}

internal fun MainActivity.enterKey() {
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

internal fun MainActivity.keyActivated(error: String?) {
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
