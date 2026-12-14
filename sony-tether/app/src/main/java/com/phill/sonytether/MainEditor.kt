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
import com.phill.sonytether.MainActivity.Companion.CROP_PREVIEW_PX
import com.phill.sonytether.MainActivity.Companion.EDIT_PREVIEW_PX
import com.phill.sonytether.MainActivity.Companion.FILTERS
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Parte da tela do fotógrafo (MainActivity): Editor da foto: luz e cor, recorte, aplicar em todas.

/** O visual de uma foto: o geral (preset e marca d'água) mais os ajustes feitos nela no editor. */
internal fun MainActivity.lookFor(photo: SessionPhoto, base: Look = look): Look {
    val edit = photo.edit
    if (edit.isEmpty) return base
    if (manualLooks.size > 48) manualLooks.clear()
    val tones = edit.tonesOnly()
    val manual = if (tones.isEmpty) null else manualLooks.getOrPut(tones.signature) { PresetLook(tones.toPreset(), 1f) }
    return Look(base.preset, base.stamp, "${base.signature}|${edit.signature}", manual, edit.takeIf { it.hasGeometry })
}

/**
 * Largura da foto inteira para o zoom. Girada ou recortada, o zoom fica só na imagem da tela
 * (0 desliga os trechos em resolução cheia, que vêm da foto original).
 */
internal fun MainActivity.viewWidth(photo: SessionPhoto) = if (photo.edit.hasGeometry) 0 else photo.width

internal fun MainActivity.toggleEditor() = if (editor != null) closeEditor() else openEditor()

/** Sliders de luz e cor ao lado da foto; a foto da tela acompanha cada mudança. */
internal fun MainActivity.openEditor() {
    val photo = current ?: return
    if (clientMode || !requireLicense()) return
    closeEditor()
    editStart = photo.edit.signature
    val values = HashMap(photo.edit.values)
    fun changed() {
        photo.edit = PhotoEdit(values)
        updateMarks(photo)
        rerenderCurrent(EDIT_PREVIEW_PX)
        main.removeCallbacks(fullRender)
        main.postDelayed(fullRender, 400)
    }

    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }
    column.addView(ui.text("Editar foto", 16f, Color.WHITE, bold = true))
    column.addView(ui.text("Vai por cima do preset. Toque no número para zerar e segure a foto para ver o original.", 12f, Palette.TEXT2), ui.wrap(4))
    column.addView(ui.row(R.drawable.ic_crop, "Recortar e girar") { openCrop() }, ui.matchWidth(48, 10))
    for (s in PhotoEdit.SLIDERS) {
        val value = ui.text(s.format(values[s.key] ?: 0), 13f, Color.WHITE).apply {
            gravity = Gravity.END
            setPadding(dp(12), dp(4), 0, dp(4))
        }
        column.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.text(s.label, 13f, Palette.TEXT2), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(value)
        }, ui.wrap(8))
        var ready = false
        val bar = slider(s.min, s.max, values[s.key] ?: 0) { v ->
            value.text = s.format(v)
            if (ready && (values[s.key] ?: 0) != v) {
                values[s.key] = v
                changed()
            }
        }
        ready = true
        value.setOnClickListener { bar.progress = -s.min }
        column.addView(bar)
    }

    fun action(text: String, onClick: () -> Unit) = ui.text(text, 13f, Palette.GOLD, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(12), dp(4), dp(12))
        background = ui.ripple(null, 8)
        setOnClickListener { onClick() }
    }
    column.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(action("Zerar") { setEdit(photo, photo.edit.geometryOnly()) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(action("Copiar") {
            copiedEdit = PhotoEdit(values).tonesOnly()
            Toast.makeText(this@openEditor, "Luz e cor copiadas (o recorte não vai junto). Abra outra foto e toque em Colar.", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(action("Colar") {
            copiedEdit?.let { setEdit(photo, withTones(photo, it)) }
                ?: Toast.makeText(this@openEditor, "Copie os ajustes de uma foto primeiro.", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(action("Em todas") { editAll(PhotoEdit(values).tonesOnly()) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }, ui.wrap(8))
    column.addView(ui.primary(null, "Pronto") { closeEditor() }, ui.matchWidth(48, 6))

    val panel = ScrollView(this).apply {
        background = ui.rounded(0xF01B1B21.toInt(), 16, 0x26FFFFFF)
        isVerticalScrollBarEnabled = false
        addView(column)
    }
    val width = if (stage.width > 0) minOf(dp(320), stage.width * 9 / 10) else dp(320)
    stage.addView(panel, FrameLayout.LayoutParams(width, MATCH_PARENT, Gravity.END).apply {
        setMargins(0, dp(76), dp(12), dp(112))
    })
    editor = panel
}

/** Fecha o editor; se algo mudou, salva e refaz a foto em tamanho cheio e a miniatura. */
internal fun MainActivity.closeEditor() {
    val panel = editor ?: return
    editor = null
    stage.removeView(panel)
    main.removeCallbacks(fullRender)
    val photo = current ?: return
    if (photo.edit.signature == editStart) return
    rerenderCurrent()
    refreshThumb(photo)
    saveSession()
    autoUpload(photo)
}

/** Troca os ajustes de uma vez (zerar, colar) e reabre o editor com os sliders no lugar. */
internal fun MainActivity.setEdit(photo: SessionPhoto, edit: PhotoEdit) {
    val start = editStart
    photo.edit = edit
    updateMarks(photo)
    closeEditor()
    openEditor()
    editStart = start
    rerenderCurrent()
}

/** A luz e a cor de [tones] com o recorte que a foto já tinha. */
internal fun MainActivity.withTones(photo: SessionPhoto, tones: PhotoEdit) = PhotoEdit(photo.edit.geometryOnly().values + tones.values)

internal fun MainActivity.editAll(edit: PhotoEdit) {
    val list = visiblePhotos()
    AlertDialog.Builder(this)
        .setTitle("Usar em todas?")
        .setMessage("A luz e a cor desta foto vão para as ${list.size} fotos do filtro \"${FILTERS[filter]}\". Os ajustes de luz e cor que elas já tinham são trocados; o recorte de cada uma continua.")
        .setPositiveButton("Usar em todas") { _, _ ->
            for (p in list) {
                p.edit = withTones(p, edit)
                updateMarks(p)
                if (p !== current) refreshThumb(p)
            }
            saveSession()
            setStatus("Ajustes aplicados em ${list.size} fotos.")
        }
        .setNegativeButton("Cancelar", null)
        .show()
}

/**
 * Tela de recorte por cima da foto: girar 90°, endireitar, proporção e a moldura para arrastar.
 * A prévia sai da imagem da tela com cor e luz, sem o recorte, para dar para aumentar de novo.
 */
internal fun MainActivity.openCrop() {
    val photo = current ?: return
    val original = currentOriginal ?: return
    if (clientMode || !requireLicense()) return
    closeEditor()
    closeCrop()
    var quarters = photo.edit.quarters
    var straighten = photo.edit.straighten
    val view = CropView(this).apply { crop = photo.edit.crop }
    val base = look
    val renders = AtomicInteger()
    var toned: Bitmap? = null
    fun render() {
        val ticket = renders.incrementAndGet()
        val q = quarters
        val st = straighten
        processor.execute {
            if (ticket != renders.get()) return@execute
            val source = toned ?: lookFor(photo, base).tones(PhotoStore.scaled(original, CROP_PREVIEW_PX)).also { toned = it }
            val shaped = PhotoEdit.NONE.withGeometry(q, st, RectF(0f, 0f, 1f, 1f)).shape(source, cropped = false)
            main.post { if (ticket == renders.get() && cropper != null) view.setImage(shaped) }
        }
    }

    val angleLabel = ui.text("", 13f, Color.WHITE)
    fun showAngle() {
        angleLabel.text = String.format(java.util.Locale("pt", "BR"), "%+.1f°", straighten / 10f)
    }
    showAngle()
    var ready = false
    val angleBar = slider(-PhotoEdit.MAX_STRAIGHTEN, PhotoEdit.MAX_STRAIGHTEN, straighten) { v ->
        if (ready && v != straighten) {
            straighten = v
            showAngle()
            render()
        }
    }
    ready = true
    angleLabel.setPadding(dp(12), dp(4), 0, dp(4))
    angleLabel.setOnClickListener { angleBar.progress = PhotoEdit.MAX_STRAIGHTEN }

    val aspects = linkedMapOf<String, () -> Float?>(
        "Livre" to { null },
        "Original" to { view.imageAspect },
        "1:1" to { 1f },
        "4:5" to { 4f / 5f },
        "3:2" to { if (view.imageAspect >= 1f) 3f / 2f else 2f / 3f },
        "16:9" to { if (view.imageAspect >= 1f) 16f / 9f else 9f / 16f },
    )
    var aspectName = "Livre"
    val chips = ArrayList<TextView>()
    fun chip(text: String, onClick: () -> Unit) = ui.text(text, 13f, Color.WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(9), dp(14), dp(9))
        background = ui.rounded(0x26FFFFFF, 18)
        setOnClickListener { onClick() }
    }
    fun paintChips() = chips.forEach {
        val on = it.text == aspectName
        it.setTextColor(if (on) 0xFF1A1307.toInt() else Color.WHITE)
        it.background = ui.rounded(if (on) Palette.GOLD else 0x26FFFFFF, 18)
    }
    val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    chipRow.addView(chip("⟳ Girar 90°") {
        quarters = (quarters + 1) % 4
        aspectName = "Livre"
        paintChips()
        view.aspect = null
        view.crop = RectF(0f, 0f, 1f, 1f)
        render()
    }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(16) })
    for ((name, ratio) in aspects) {
        chips += chip(name) {
            aspectName = name
            paintChips()
            view.aspect = ratio()
        }.also { chipRow.addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) }) }
    }
    paintChips()

    fun button(text: String, primary: Boolean, onClick: () -> Unit): View =
        if (primary) ui.primary(null, text, onClick) else ui.text(text, 14f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(Palette.ROW, 12, Palette.STROKE)
            setOnClickListener { onClick() }
        }
    val controls = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Palette.PANEL)
        setPadding(dp(16), dp(10), dp(16), dp(14))
        addView(LinearLayout(this@openCrop).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.text("Endireitar", 13f, Palette.TEXT2), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(angleLabel)
        })
        addView(angleBar)
        addView(HorizontalScrollView(this@openCrop).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }, ui.wrap(6))
        addView(LinearLayout(this@openCrop).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button("Desfazer recorte", false) {
                quarters = 0
                straighten = 0
                angleBar.progress = PhotoEdit.MAX_STRAIGHTEN
                aspectName = "Livre"
                paintChips()
                view.aspect = null
                view.crop = RectF(0f, 0f, 1f, 1f)
                render()
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(button("Cancelar", false) { closeCrop() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
            addView(button("Aplicar", true) {
                val edit = photo.edit.withGeometry(quarters, straighten, view.crop)
                closeCrop()
                if (edit.signature == photo.edit.signature) return@button
                photo.edit = edit
                updateMarks(photo)
                rerenderCurrent()
                refreshThumb(photo)
                saveSession()
                autoUpload(photo)
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
        }, ui.wrap(10))
    }
    val overlay = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.BLACK)
        isClickable = true
        addView(view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        addView(controls)
    }
    stage.addView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    cropper = overlay
    render()
}

internal fun MainActivity.closeCrop() {
    val overlay = cropper ?: return
    cropper = null
    stage.removeView(overlay)
}

/** Miniatura da faixa refeita com o visual atual da foto (depois de editar). */
internal fun MainActivity.refreshThumb(photo: SessionPhoto) {
    val uri = photo.original ?: return
    val base = look
    processor.execute {
        if (photo.deleted) return@execute
        val thumb = PhotoStore.thumbnail(this, uri, Darkroom.THUMB_PX) ?: return@execute
        val shown = runCatching { lookFor(photo, base).apply(thumb) }.getOrNull() ?: return@execute
        main.post { setThumb(photo, shown) }
    }
}
