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
import com.phill.sonytether.MainActivity.Companion.REQUEST_IMPORT
import com.phill.sonytether.MainActivity.Companion.REQUEST_LOGO
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Parte da tela do fotógrafo (MainActivity): Presets do Lightroom e marca d'água.

internal fun MainActivity.presetSignature(): String = library.activeFile?.let { "$it@${library.amount}" } ?: "none"

internal fun MainActivity.lookChanged(rerender: Boolean = true) {
    val entry = library.active()
    val stamp = watermark.snapshot()
    look = Look(entry?.let { PresetLook(it.preset, library.amount / 100f) }, stamp, "${presetSignature()}|${stamp?.signature ?: "-"}")
    presetButton.text = "Presets (${library.all().size})"
    amountBar.isEnabled = entry != null
    amountLabel.text = "${library.amount}%"
    val ignored = entry?.preset?.ignored.orEmpty()
    presetNote.text = if (ignored.isEmpty()) "" else "Não reproduzido neste app: ${ignored.joinToString(", ")}"
    presetNote.visibility = if (ignored.isEmpty()) View.GONE else View.VISIBLE
    watermarkLabel = when {
        stamp == null && watermark.enabled -> "marca d'água sem logo nem texto"
        stamp == null -> "marca d'água desligada"
        watermark.hasLogo -> "marca d'água com logo"
        else -> "marca d'água \"${watermark.text.trim()}\""
    }
    watermarkButton.text = tileText("Sua marca", when {
        stamp == null && watermark.enabled -> "Sem logo nem texto"
        stamp == null -> "Sem marca d'água"
        watermark.hasLogo -> "Com logo"
        else -> "\"${watermark.text.trim()}\""
    })
    presetStrip.highlight()
    if (lastAmount != library.amount) {
        if (lastAmount >= 0) presetStrip.refresh()
        lastAmount = library.amount
    }
    if (rerender) rerenderCurrent()
}

internal fun MainActivity.choosePreset() {
    val entries = library.all()
    val names = arrayOf("Sem preset") + entries.map { it.preset.name }
    val selected = entries.indexOfFirst { it.file == library.activeFile } + 1
    AlertDialog.Builder(this)
        .setTitle("Preset")
        .setSingleChoiceItems(names, selected) { dialog, which ->
            library.activeFile = if (which == 0) null else entries[which - 1].file
            lookChanged()
            dialog.dismiss()
        }
        .setNeutralButton("Importar…") { _, _ -> importPreset() }
        .setNegativeButton("Remover o atual") { _, _ ->
            library.activeFile?.let {
                library.remove(it)
                presetStrip.rebuild()
                lookChanged()
            }
        }
        .show()
}

internal fun MainActivity.importPreset() {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*")
        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
    @Suppress("DEPRECATION")
    startActivityForResult(intent, REQUEST_IMPORT)
}

internal fun MainActivity.chooseLogo() {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
    @Suppress("DEPRECATION")
    startActivityForResult(intent, REQUEST_LOGO)
}

internal fun MainActivity.editWatermark() {
    val enabled = Switch(this).apply {
        text = "Usar marca d'água"
        isChecked = watermark.enabled
        setTextColor(Color.WHITE)
        textSize = 16f
    }
    val text = EditText(this).apply {
        hint = "Texto, usado quando não há logo (ex.: @seuestudio)"
        setText(watermark.text)
        setSingleLine()
    }
    var position = watermark.position
    val positionButton = Button(this).apply { isAllCaps = false }
    fun showPosition() {
        positionButton.text = "Posição: ${Watermark.POSITIONS[position]}  ▾"
    }
    showPosition()
    positionButton.setOnClickListener {
        AlertDialog.Builder(this)
            .setTitle("Posição")
            .setSingleChoiceItems(Watermark.POSITIONS, position) { d, which ->
                position = which
                showPosition()
                d.dismiss()
            }
            .show()
    }
    val sizeLabel = label("", 14f, MUTED)
    val size = slider(5, 50, watermark.size) { sizeLabel.text = "Tamanho: $it% do lado menor da foto" }
    val opacityLabel = label("", 14f, MUTED)
    val opacity = slider(10, 100, watermark.opacity) { opacityLabel.text = "Opacidade: $it%" }

    lateinit var dialog: AlertDialog
    fun save() {
        watermark.enabled = enabled.isChecked
        watermark.text = text.text.toString()
        watermark.position = position
        watermark.size = size.progress + 5
        watermark.opacity = opacity.progress + 10
    }
    val logoRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(Button(this@editWatermark).apply {
            isAllCaps = false
            this.text = if (watermark.hasLogo) "Trocar logo…" else "Escolher logo (PNG)…"
            setOnClickListener {
                save()
                dialog.dismiss()
                chooseLogo()
            }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (watermark.hasLogo) addView(Button(this@editWatermark).apply {
            isAllCaps = false
            this.text = "Remover logo"
            setOnClickListener {
                watermark.setLogo(null)
                save()
                dialog.dismiss()
                lookChanged()
                editWatermark()
            }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(8))
        addView(enabled)
        addView(label(if (watermark.hasLogo) "Logo escolhido. O texto só é usado sem logo." else "Sem logo: use um PNG com fundo transparente, ou escreva um texto.", 13f, MUTED).apply {
            setPadding(0, dp(12), 0, dp(4))
        })
        addView(logoRow)
        addView(text)
        addView(positionButton)
        addView(sizeLabel.apply { setPadding(0, dp(12), 0, 0) })
        addView(size)
        addView(opacityLabel.apply { setPadding(0, dp(8), 0, 0) })
        addView(opacity)
        addView(label("Vai nas fotos compartilhadas e na galeria do cliente. Os originais ficam sem marca.", 12f, MUTED).apply {
            setPadding(0, dp(12), 0, 0)
        })
    }
    dialog = AlertDialog.Builder(this)
        .setTitle("Marca d'água")
        .setView(ScrollView(this).apply { addView(column) })
        .setPositiveButton("Aplicar") { _, _ ->
            save()
            lookChanged()
        }
        .setNegativeButton("Cancelar", null)
        .show()
}

internal fun MainActivity.slider(min: Int, max: Int, value: Int, onChange: (Int) -> Unit) = SeekBar(this).apply {
    ui.styleSlider(this)
    setPadding(dp(11), dp(12), dp(11), dp(12))
    this.max = max - min
    progress = (value - min).coerceIn(0, max - min)
    onChange(progress + min)
    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) = onChange(p + min)
        override fun onStartTrackingTouch(bar: SeekBar) {}
        override fun onStopTrackingTouch(bar: SeekBar) {}
    })
}

internal fun MainActivity.importedPresets(data: Intent) {
    val uris = data.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } }
        ?: listOfNotNull(data.data)
    val imported = ArrayList<PresetLibrary.Entry>()
    var failed = 0
    for (uri in uris) {
        val bytes = PhotoStore.readBytes(this, uri)
        val found = bytes?.let { library.import(displayName(uri), it) }.orEmpty()
        if (found.isEmpty()) failed++ else imported += found
    }
    imported.lastOrNull()?.let {
        library.activeFile = it.file
        presetStrip.rebuild()
        lookChanged()
    }
    val message = when {
        imported.isEmpty() -> "Não reconheci esse arquivo como preset do Lightroom (.xmp, .lrtemplate, .dng ou .zip)."
        imported.size == 1 -> "Preset \"${imported[0].preset.name}\" importado."
        else -> "${imported.size} presets importados. Ativo: \"${imported.last().preset.name}\"."
    } + if (imported.isNotEmpty() && failed > 0) " $failed arquivo(s) não reconhecido(s)." else ""
    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

internal fun MainActivity.displayName(uri: Uri): String =
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: uri.lastPathSegment ?: "preset"
