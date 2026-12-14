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
import com.phill.sonytether.MainActivity.Companion.LINK_OFF
import com.phill.sonytether.MainActivity.Companion.MUTED
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Parte da tela do fotógrafo (MainActivity): Receber fotos pelo Wi-Fi da câmera (FTP).

internal fun MainActivity.ftpPrefs() = prefs()

internal fun MainActivity.newFtpPassword() = (100000 + java.security.SecureRandom().nextInt(900000)).toString()

internal fun MainActivity.startFtp() {
    if (ftp?.running == true) return
    if (!requireLicense()) {
        updateFtpButton()
        return
    }
    val server = FtpServer(ftpUser, ftpPassword, object : FtpServer.Listener {
        override fun onFile(name: String, data: ByteArray, from: String) = receiveFromWifi(name, data)

        override fun onLog(text: String) {
            DiagLog.add(text)
            main.post {
                if (isDestroyed) return@post
                setStatus(text.removePrefix("FTP: ").replaceFirstChar { it.uppercase() })
                if (text.contains("entrou")) updateFtpButton()
            }
        }

        override fun onTrace(text: String) = DiagLog.add(text)
    })
    try {
        server.start()
    } catch (e: Exception) {
        Toast.makeText(this, "Não foi possível ligar o FTP: ${e.message}", Toast.LENGTH_LONG).show()
        return
    }
    ftp = server
    DiagLog.add("FTP ligado na porta ${server.port}")
    updateFtpButton()
}

internal fun MainActivity.stopFtp() {
    ftp?.stop()
    ftp = null
    updateFtpButton()
}

/** Foto que chegou pelo Wi-Fi: mesmo caminho de uma foto do cabo. Roda na thread da conexão FTP. */
internal fun MainActivity.receiveFromWifi(name: String, data: ByteArray) {
    val to = shoot.target(name)
    DiagLog.add("foto por Wi-Fi $name → ${to.name}, ${data.size} bytes")
    val uri = PhotoStore.saveOriginal(applicationContext, to.session.folder, to.name, data)
    main.post {
        if (isDestroyed) return@post
        setStatus("Foto recebida pelo Wi-Fi: ${to.name}")
        onShot(to, data, uri)
    }
}

internal fun MainActivity.updateFtpButton() {
    val server = ftp
    ftpButton.text = if (server?.running == true) {
        "Wi-Fi ligado: ${server.cameraAddress ?: GalleryServer.localAddress() ?: "sem rede"}:${server.port}"
    } else {
        "Receber pelo Wi-Fi da câmera"
    }
    if (camera == null) setLink(LINK_OFF)
    if (server?.running == true && camera == null && shoot.photos.isEmpty()) hint.text = "Pronto. Fotografe: as fotos chegam pelo Wi-Fi."
}

internal fun MainActivity.ftpDialog() {
    val enabled = Switch(this).apply {
        text = "Receber fotos pelo Wi-Fi"
        isChecked = ftp?.running == true
        setTextColor(Palette.TEXT)
        textSize = 16f
    }
    val ip = ftp?.cameraAddress ?: GalleryServer.localAddress()
    fun field(label: String, value: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(6), 0, dp(6))
        addView(ui.text(label, 14f, Palette.TEXT2), LinearLayout.LayoutParams(dp(150), WRAP_CONTENT))
        addView(ui.text(value, 16f, Palette.GOLD, bold = true).apply { setTextIsSelectable(true) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }
    lateinit var dialog: AlertDialog
    val port = ftp?.port?.takeIf { it > 0 } ?: FtpServer.DEFAULT_PORT
    val details = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = ui.rounded(Palette.ROW, 12)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        addView(field("Servidor (host)", ip ?: "ligue o Wi-Fi do tablet"))
        addView(field("Porta", port.toString()))
        addView(field("Usuário", ftpUser))
        addView(field("Senha", ftpPassword))
        addView(field("Modo passivo", "Ligado"))
        addView(field("Protocolo seguro", "Desligado"))
        addView(field("Pasta", "deixe vazia"))
    }
    val steps = label(
        "A câmera e o tablet precisam estar no mesmo Wi-Fi, ou a câmera conectada ao ponto de acesso " +
            "do tablet (funciona sem internet). Deixe o app aberto.\n\n" +
            "SONY (A7R III, A7 III, A9, A7 IV, A1…): MENU → Rede → Função de transferência FTP → " +
            "Configurações do servidor: Destino/Host = servidor acima, Porta, Protocolo seguro desligado, " +
            "Usuário e senha. Depois ligue a Função FTP e a Transferência automática (nomes variam por modelo).\n\n" +
            "CANON (R3, R5, R6 Mark II, R7, R10, R8, 1D X Mark III…): Menu Rede → Configurações de transferência " +
            "FTP → assistente de conexão: Modo FTP, endereço do servidor, porta, Modo passivo ativado, sem proxy, " +
            "login com usuário e senha, pasta raiz. Depois ative a Transferência automática.\n\n" +
            "NIKON (Z6III, Z8, Z9, Zf, ou Z6/Z7 II e D850/D780 com WT-7): Menu Rede → Conectar ao servidor FTP → " +
            "Configurações de rede → Criar perfil: tipo FTP, endereço, porta, PASV ligado, usuário e senha. " +
            "Depois, em Opções, ligue o Upload automático.",
        13f, MUTED,
    )
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(8))
        addView(enabled)
        addView(label("Para câmeras com transferência FTP pelo Wi-Fi: cada foto chega aqui sozinha, sem cabo. Configure a câmera com estes dados:", 13f, MUTED).apply {
            setPadding(0, dp(10), 0, dp(10))
        })
        addView(details)
        addView(Button(this@ftpDialog).apply {
            isAllCaps = false
            text = "Gerar outra senha"
            setOnClickListener {
                ftpPassword = newFtpPassword()
                if (ftp?.running == true) {
                    stopFtp()
                    startFtp()
                }
                Toast.makeText(this@ftpDialog, "Senha nova: $ftpPassword (troque também na câmera)", Toast.LENGTH_LONG).show()
                dialog.dismiss()
                ftpDialog()
            }
        }, ui.wrap(8))
        addView(steps, ui.wrap(12))
    }
    enabled.setOnCheckedChangeListener { _, on ->
        ftpEnabled = on
        if (on) startFtp() else stopFtp()
    }
    dialog = AlertDialog.Builder(this)
        .setTitle("Receber pelo Wi-Fi (FTP)")
        .setView(ScrollView(this).apply { addView(column) })
        .setPositiveButton("Fechar", null)
        .show()
}
