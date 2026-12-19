package br.cardex.app.domain.game

/**
 * Nível n exige 50·n·(n−1) XP acumulado: 1→0, 2→100, 3→300, 4→600, 5→1000...
 */
object LevelCalculator {
    data class Level(
        val number: Int,
        val title: String,
        val xp: Int,
        val levelStartXp: Int,
        val nextLevelXp: Int,
    ) {
        val progress: Float
            get() = ((xp - levelStartXp).toFloat() / (nextLevelXp - levelStartXp)).coerceIn(0f, 1f)
        val xpToNext: Int get() = nextLevelXp - xp
    }

    fun xpForLevel(level: Int): Int = 50 * level * (level - 1)

    fun levelFor(xp: Int): Level {
        val safeXp = xp.coerceAtLeast(0)
        var n = 1
        while (xpForLevel(n + 1) <= safeXp) n++
        return Level(n, titleFor(n), safeXp, xpForLevel(n), xpForLevel(n + 1))
    }

    fun titleFor(level: Int): String = when {
        level >= 25 -> "Lenda das Ruas"
        level >= 15 -> "Especialista"
        level >= 10 -> "Colecionador"
        level >= 5 -> "Caçador de Carros"
        level >= 3 -> "Observador"
        else -> "Novato"
    }
}
