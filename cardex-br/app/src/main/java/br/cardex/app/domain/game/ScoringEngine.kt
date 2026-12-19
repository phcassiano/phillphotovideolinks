package br.cardex.app.domain.game

import br.cardex.app.domain.model.Rarity
import kotlin.math.roundToInt

/**
 * Regras de pontuação (todas puras e testáveis):
 * - Base pela raridade (Comum 10 … Lendário 400).
 * - Modelo inédito na sua coleção: +50% da base.
 * - Modelo repetido: vale 50% da base.
 * - Identificação corrigida manualmente: vale 50% (não verificada por IA).
 * - Sequência de dias: +5% por dia a partir do 2º dia seguido, até +50%.
 * - Acima de [DAILY_SCAN_LIMIT] scans no mesmo dia, o carro é salvo mas não pontua
 *   (evita "farm" e incentiva sair menos com o celular na mão).
 */
object ScoringEngine {
    const val DAILY_SCAN_LIMIT = 30
    private const val STREAK_BONUS_PER_DAY = 0.05
    private const val STREAK_BONUS_MAX = 0.50

    data class Input(
        val rarity: Rarity,
        val isNewModel: Boolean,
        val manuallyEdited: Boolean,
        val streakDays: Int,
        val scansTodayBefore: Int,
    )

    data class Line(val label: String, val points: Int)
    data class Result(val total: Int, val lines: List<Line>)

    fun score(input: Input): Result {
        if (input.scansTodayBefore >= DAILY_SCAN_LIMIT) {
            return Result(0, listOf(Line("Limite diário de pontos atingido", 0)))
        }
        val base = input.rarity.basePoints
        val lines = mutableListOf(Line("Base (${input.rarity.label})", base))
        var subtotal = base.toDouble()

        if (input.isNewModel) {
            val bonus = (base * 0.5).roundToInt()
            lines += Line("Modelo inédito", bonus)
            subtotal += bonus
        } else {
            val penalty = -(base * 0.5).roundToInt()
            lines += Line("Modelo repetido", penalty)
            subtotal += penalty
        }
        if (input.manuallyEdited) {
            val penalty = -(subtotal * 0.5).roundToInt()
            lines += Line("Correção manual (não verificada)", penalty)
            subtotal += penalty
        }
        val streakPct = ((input.streakDays - 1).coerceAtLeast(0) * STREAK_BONUS_PER_DAY).coerceAtMost(STREAK_BONUS_MAX)
        if (streakPct > 0) {
            val bonus = (subtotal * streakPct).roundToInt()
            if (bonus > 0) {
                lines += Line("Sequência de ${input.streakDays} dia(s)", bonus)
                subtotal += bonus
            }
        }
        return Result(subtotal.roundToInt().coerceAtLeast(1), lines)
    }
}
