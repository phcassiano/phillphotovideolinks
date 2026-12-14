package com.phill.sonytether

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Fotos prontas para vender na Fotop. Regras da Fotop ("Como Preparar Fotos para Upload"):
 * JPEG; lado maior de 2400 a 16000 px (recomendado 3000 px e até ~4 MB); no máximo 30 MB;
 * nome único no evento (nome repetido substitui a foto) e sem acento, espaço ou símbolo.
 */
object FotopExport {
    const val TARGET_PX = 3000
    const val MIN_PX = 2400
    const val QUALITY = 90
    const val FOLDER = "Fotop"

    /** "Benza no P10", 07/12/2026, foto 23 → "Benza_no_P10_20261207_0023.jpg". */
    fun fileName(sessionName: String, created: Long, number: Int): String {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(created))
        val prefix = SessionNames.prefix(sessionName).filter { it.isLetterOrDigit() && it.code < 128 || it == '_' }.ifEmpty { "Foto" }
        return "${prefix}_${day}_${number.toString().padStart(4, '0')}.jpg"
    }

    /**
     * Tamanho final: lado maior em 3000 px (reduz o que for maior); uma foto muito recortada,
     * menor que o mínimo da Fotop, é ampliada até 2400 px para não ser recusada.
     */
    fun targetSize(width: Int, height: Int): Pair<Int, Int> {
        val longest = max(width, height)
        val goal = when {
            longest > TARGET_PX -> TARGET_PX
            longest < MIN_PX -> MIN_PX
            else -> return width to height
        }
        val s = goal.toFloat() / longest
        return max(1, (width * s).roundToInt()) to max(1, (height * s).roundToInt())
    }
}

/** O que vai para a Fotop e se entra sozinho. Fica no aparelho. */
class FotopSettings(context: Context) {
    private val prefs = context.getSharedPreferences("sony-tether", Context.MODE_PRIVATE)

    /** Cada foto nova (ou marcada) entra sozinha na pasta da Fotop. */
    var auto: Boolean
        get() = prefs.getBoolean("fotop.auto", false)
        set(value) = prefs.edit().putBoolean("fotop.auto", value).apply()

    /** 0 = todas (menos escondidas), 1 = favoritas ♥, 2 = 3 estrelas ou mais. */
    var mode: Int
        get() = prefs.getInt("fotop.mode", 0)
        set(value) = prefs.edit().putInt("fotop.mode", value.coerceIn(0, 2)).apply()

    /** Não manda as que a seleção automática separou (tremidas, olhos fechados, repetidas). */
    var skipRejected: Boolean
        get() = prefs.getBoolean("fotop.skipRejected", true)
        set(value) = prefs.edit().putBoolean("fotop.skipRejected", value).apply()

    fun wants(photo: SessionPhoto) = !photo.hidden && !(skipRejected && photo.rejected) && when (mode) {
        1 -> photo.favorite
        2 -> photo.rating >= 3
        else -> true
    }

    companion object {
        val MODES = arrayOf("Todas as fotos (menos as escondidas)", "Só as favoritas ♥", "Só as de 3 estrelas ou mais")
    }
}
