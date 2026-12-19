package br.cardex.app.domain.model

/**
 * Raridade de um veículo no contexto brasileiro. A ordem importa: usada para
 * comparar ("raro ou superior").
 */
enum class Rarity(val label: String, val basePoints: Int) {
    COMUM("Comum", 10),
    INCOMUM("Incomum", 25),
    RARO("Raro", 60),
    EPICO("Épico", 150),
    LENDARIO("Lendário", 400);

    companion object {
        /** Aceita variações vindas do backend: "EPICO", "Épico", "lendário"... */
        fun parse(raw: String?): Rarity? {
            if (raw.isNullOrBlank()) return null
            val normalized = java.text.Normalizer.normalize(raw.trim(), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}"), "")
                .uppercase()
            return entries.firstOrNull { it.name == normalized }
        }
    }
}
