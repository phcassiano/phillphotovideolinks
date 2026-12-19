package com.phill.sonytether

import android.content.Context
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale

/**
 * Vendas no evento: o WhatsApp que vai no QR da foto impressa, a chave Pix e os preços da tela
 * de cobrança, e o que já foi vendido em cada sessão. Fica tudo no aparelho.
 */
class SalesSettings(context: Context) {
    private val prefs = context.getSharedPreferences("sony-tether", Context.MODE_PRIVATE)

    var whatsapp: String
        get() = prefs.getString("sales.whatsapp", "") ?: ""
        set(value) = prefs.edit().putString("sales.whatsapp", value.trim()).apply()

    var pixKey: String
        get() = prefs.getString("sales.pixKey", "") ?: ""
        set(value) = prefs.edit().putString("sales.pixKey", value.trim()).apply()

    var pixName: String
        get() = prefs.getString("sales.pixName", "") ?: ""
        set(value) = prefs.edit().putString("sales.pixName", value.trim()).apply()

    var pixCity: String
        get() = prefs.getString("sales.pixCity", "") ?: ""
        set(value) = prefs.edit().putString("sales.pixCity", value.trim()).apply()

    /** Preços da tela de cobrança: "nome = valor", um por linha (ex.: "1 impressa = 25"). */
    var prices: String
        get() = prefs.getString("sales.prices", null) ?: "1 foto impressa = 25\n2 fotos impressas = 40\nImpressa + digital = 35"
        set(value) = prefs.edit().putString("sales.prices", value.trim()).apply()

    /** Número e QR do WhatsApp no canto de cada foto impressa. */
    var printTag: Boolean
        get() = prefs.getBoolean("sales.printTag", true)
        set(value) = prefs.edit().putBoolean("sales.printTag", value).apply()

    /** Marcar ♥ já manda a foto para a impressora. */
    var autoPrint: Boolean
        get() = prefs.getBoolean("sales.autoPrint", false)
        set(value) = prefs.edit().putBoolean("sales.autoPrint", value).apply()

    val hasPix get() = pixKey.isNotBlank() && pixName.isNotBlank()

    fun soldCents(session: String) = prefs.getLong("sales.sold.$session", 0)
    fun soldCount(session: String) = prefs.getInt("sales.count.$session", 0)

    fun recordSale(session: String, cents: Long) {
        prefs.edit()
            .putLong("sales.sold.$session", soldCents(session) + cents)
            .putInt("sales.count.$session", soldCount(session) + 1)
            .apply()
    }

    class Price(val label: String, val cents: Long)

    fun priceList(): List<Price> = parsePrices(prices)

    companion object {
        fun parsePrices(text: String): List<Price> = text.lines().mapNotNull { line ->
            val label = line.substringBefore('=').trim()
            val cents = parseMoney(line.substringAfter('=', ""))
            if (label.isEmpty() || cents == null || cents <= 0) null else Price(label, cents)
        }

        /** "25", "25,00", "R$ 25,90", "1.250,00" → centavos. */
        fun parseMoney(text: String): Long? {
            val clean = text.replace("R$", "").replace(" ", "").trim()
            if (clean.isEmpty()) return null
            val normalized = if (clean.contains(',')) clean.replace(".", "").replace(',', '.') else clean
            val value = normalized.toBigDecimalOrNull() ?: return null
            return value.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
        }

        fun money(cents: Long) = "R$ %d,%02d".format(cents / 100, cents % 100)

        /** Link do WhatsApp com a mensagem pronta ("Quero a foto 023 ..."). */
        fun whatsappLink(phone: String, number: Int, event: String): String? {
            var digits = phone.filter { it.isDigit() }
            if (digits.length < 10) return null
            if (digits.length <= 11) digits = "55$digits"
            // Curto de propósito: QR menos denso, fácil de ler no papel 10×15.
            val text = "Quero a foto ${label(number)}" + if (event.isNotBlank()) " - ${event.take(30)}" else ""
            return "https://wa.me/$digits?text=" + URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        }

        fun label(number: Int) = number.toString().padStart(3, '0')
    }
}

/**
 * Código Pix "copia e cola" (BR Code estático do Banco Central) com o valor já preenchido:
 * o cliente lê o QR no app do banco e só confirma.
 */
object Pix {
    fun payload(key: String, name: String, city: String, cents: Long, txid: String = "***"): String {
        val merchant = field("00", "br.gov.bcb.pix") + field("01", key.trim())
        val body = StringBuilder()
            .append(field("00", "01"))
            .append(field("26", merchant))
            .append(field("52", "0000"))
            .append(field("53", "986"))
            .apply { if (cents > 0) append(field("54", "%d.%02d".format(Locale.US, cents / 100, cents % 100))) }
            .append(field("58", "BR"))
            .append(field("59", ascii(name).take(25).ifEmpty { "RECEBEDOR" }))
            .append(field("60", ascii(city).take(15).ifEmpty { "BRASIL" }))
            .append(field("62", field("05", txid.filter { it.isLetterOrDigit() || it == '*' }.take(25).ifEmpty { "***" })))
            .append("6304")
            .toString()
        return body + "%04X".format(crc16(body))
    }

    private fun field(id: String, value: String) = id + value.length.toString().padStart(2, '0') + value

    /** Sem acentos e em maiúsculas, como os bancos esperam no nome e na cidade. */
    fun ascii(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .replace(Regex("[^A-Za-z0-9 ]"), "")
        .trim()
        .uppercase(Locale.ROOT)

    /** CRC16-CCITT (polinômio 0x1021, início 0xFFFF), o que o padrão do Pix usa. */
    fun crc16(text: String): Int {
        var crc = 0xFFFF
        for (b in text.toByteArray(Charsets.UTF_8)) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1 }
            crc = crc and 0xFFFF
        }
        return crc
    }
}
