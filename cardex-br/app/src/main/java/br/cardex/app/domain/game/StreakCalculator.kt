package br.cardex.app.domain.game

import java.time.LocalDate

/** Sequência = dias seguidos com pelo menos um carro salvo. */
object StreakCalculator {
    data class Streak(val current: Int, val best: Int, val activeToday: Boolean)

    fun compute(days: Collection<LocalDate>, today: LocalDate): Streak {
        if (days.isEmpty()) return Streak(0, 0, false)
        val set = days.toSortedSet()
        val activeToday = today in set
        // A sequência continua viva se o último dia foi hoje ou ontem.
        var cursor = if (activeToday) today else today.minusDays(1)
        var current = 0
        while (cursor in set) {
            current++
            cursor = cursor.minusDays(1)
        }
        var best = 0
        var run = 0
        var prev: LocalDate? = null
        for (d in set) {
            run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
            best = maxOf(best, run)
            prev = d
        }
        return Streak(current, maxOf(best, current), activeToday)
    }

    /** Sequência que o usuário terá após salvar um carro hoje. */
    fun streakAfterScan(days: Collection<LocalDate>, today: LocalDate): Int =
        compute(days + today, today).current
}
