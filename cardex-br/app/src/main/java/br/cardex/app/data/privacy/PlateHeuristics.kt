package br.cardex.app.data.privacy

/**
 * Decide se um bloco de texto detectado PARECE uma placa, apenas para borrá-lo.
 *
 * O texto é usado só nesta checagem, em memória, e descartado em seguida: o app
 * nunca guarda, envia, registra em log ou pesquisa placas.
 *
 * Padrões: antigo "ABC-1234" e Mercosul "ABC1D23". Também aceita leituras
 * parciais do OCR (5 a 8 caracteres misturando letras e números) para errar a
 * favor da privacidade.
 */
object PlateHeuristics {
    private val OLD = Regex("^[A-Z]{3}[0-9]{4}$")
    private val MERCOSUL = Regex("^[A-Z]{3}[0-9][A-Z][0-9]{2}$")

    fun looksLikePlate(rawText: String, boxWidth: Int, boxHeight: Int): Boolean {
        if (boxWidth <= 0 || boxHeight <= 0) return false
        val aspect = boxWidth.toFloat() / boxHeight
        val cleaned = rawText.uppercase().filter { it.isLetterOrDigit() }
        if (OLD.matches(cleaned) || MERCOSUL.matches(cleaned)) return true
        val partial = cleaned.length in 5..8 && cleaned.any { it.isDigit() } && cleaned.any { it.isLetter() }
        return partial && aspect in 1.6f..7f
    }
}
