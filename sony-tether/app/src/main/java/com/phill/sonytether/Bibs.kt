package com.phill.sonytether

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit

/**
 * Número de peito: o que é número de corrida entre os textos achados na foto. Escolhe os
 * números grandes (o do peito é o maior texto da foto) e ignora placas, relógios e patrocínio
 * pequenos. Sem Android: testável.
 */
object Bibs {
    /** Um texto achado na foto e a altura dele em fração da altura da imagem. */
    class Candidate(val text: String, val height: Float)

    const val MIN_HEIGHT = 0.02f
    const val MAX_BIBS = 3

    fun pick(candidates: List<Candidate>): List<String> {
        val numbers = candidates.mapNotNull { c ->
            val clean = clean(c.text) ?: return@mapNotNull null
            // Um dígito sozinho só se for bem grande (senão é ruído: placa, camiseta, relógio).
            if (c.height < MIN_HEIGHT || (clean.length == 1 && c.height < 0.06f)) null else clean to c.height
        }
        val max = numbers.maxOfOrNull { it.second } ?: return emptyList()
        return numbers.filter { it.second >= max * 0.5f }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinct()
            .take(MAX_BIBS)
    }

    /** "1234" fica; "O12" vira "012" → "12"; "12a", "R$ 10", "10km" ficam de fora. */
    fun clean(text: String): String? {
        val t = text.trim().replace(" ", "")
        if (t.isEmpty() || t.length > 6) return null
        val digits = t.count { it.isDigit() }
        if (digits == 0) return null
        val fixed = t.map { ch ->
            when {
                ch.isDigit() -> ch
                ch == 'O' || ch == 'o' -> '0'
                ch == 'I' || ch == 'l' || ch == '|' -> '1'
                else -> return null
            }
        }.joinToString("")
        if (digits < fixed.length - 1) return null // mais letra trocada do que número: não é peito
        return fixed.trimStart('0').ifEmpty { null }?.takeIf { it.length <= 5 }
    }

    /** O atleta digitou [query]: a foto é dele? (sem zeros à esquerda; "0123" acha "123"). */
    fun matches(bibs: List<String>, query: String): Boolean {
        val q = query.filter { it.isDigit() }.trimStart('0')
        return q.isNotEmpty() && bibs.any { it == q }
    }

    /** "Prova_0001.jpg" com o peito 1234 → "1234_Prova_0001.jpg" (dois atletas: "1234-567_…"). */
    fun fileName(bibs: List<String>, name: String) = if (bibs.isEmpty()) name else "${bibs.joinToString("-")}_$name"

    fun label(bibs: List<String>) = bibs.joinToString(" ") { "#$it" }
}

/** Lê o texto da foto com o reconhecedor do Google que roda no aparelho (sem internet). */
class BibReader {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /** Chamar fora da thread da tela. O lado maior é reduzido para 2000 px (o peito continua legível). */
    fun read(bitmap: Bitmap): List<String> {
        val small = PhotoStore.scaled(bitmap, 2000)
        val h = small.height.toFloat()
        val text = runCatching { Tasks.await(recognizer.process(InputImage.fromBitmap(small, 0)), 5, TimeUnit.SECONDS) }.getOrNull()
        if (small !== bitmap) small.recycle()
        text ?: return emptyList()
        val candidates = text.textBlocks.flatMap { it.lines }.flatMap { it.elements }.mapNotNull { e ->
            e.boundingBox?.let { Bibs.Candidate(e.text, it.height() / h) }
        }
        return Bibs.pick(candidates)
    }

    fun close() = recognizer.close()
}
