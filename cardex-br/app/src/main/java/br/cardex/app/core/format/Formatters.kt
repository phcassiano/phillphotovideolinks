package br.cardex.app.core.format

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Formatters {
    val ptBR: Locale = Locale.forLanguageTag("pt-BR")

    /** R$ 145.000 (sem centavos: é uma estimativa). */
    fun brl(value: Long): String {
        val nf = NumberFormat.getCurrencyInstance(ptBR)
        nf.maximumFractionDigits = 0
        nf.minimumFractionDigits = 0
        // Alguns JDKs usam espaço não separável; normalizamos para espaço comum.
        return nf.format(value).replace('\u00A0', ' ').replace('\u202F', ' ')
    }

    fun brlRange(min: Long, max: Long): String = if (min == max) brl(min) else "${brl(min)} – ${brl(max)}"

    fun percent(confidence: Float): String = "${(confidence * 100).toInt()}%"

    private val dateTime = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm", ptBR)
    private val date = DateTimeFormatter.ofPattern("dd/MM/yyyy", ptBR)

    fun dateTime(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String = dateTime.format(instant.atZone(zone))
    fun date(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String = date.format(instant.atZone(zone))

    fun points(p: Int): String = NumberFormat.getIntegerInstance(ptBR).format(p).replace('\u00A0', ' ')
}
