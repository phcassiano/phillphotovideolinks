package com.phill.sonytether.auto

/**
 * Parada segura: com o celular sozinho no tripé por horas, melhor parar e avisar do que travar,
 * esquentar demais ou encher a memória sem ninguém ver.
 */
object AutoSafety {
    class Reading(
        val batteryPercent: Int,
        val charging: Boolean,
        /** Temperatura da bateria em °C (Android informa sempre); null se não veio. */
        val batteryTempC: Float?,
        /** PowerManager.THERMAL_STATUS_* (0 = nenhum … 6 = desligando). */
        val thermalStatus: Int,
        val freeBytes: Long,
        /** Fotos esperando para subir (todos os destinos). */
        val queueWaiting: Int,
    )

    class Result(val stop: String?, val warnings: List<String>)

    const val MIN_BATTERY = 10
    const val WARN_BATTERY = 20
    const val MAX_TEMP_C = 45f
    const val WARN_TEMP_C = 41f
    const val THERMAL_SEVERE = 3
    const val THERMAL_MODERATE = 2
    const val MIN_FREE = 500L * 1024 * 1024
    const val WARN_FREE = 2L * 1024 * 1024 * 1024
    const val MAX_QUEUE = 300
    const val WARN_QUEUE = 100

    fun check(r: Reading): Result {
        val stop = when {
            r.thermalStatus >= THERMAL_SEVERE -> "o celular esquentou demais (aviso de temperatura do Android)"
            r.batteryTempC != null && r.batteryTempC >= MAX_TEMP_C -> "a bateria passou de ${MAX_TEMP_C.toInt()} °C"
            !r.charging && r.batteryPercent in 0..MIN_BATTERY -> "bateria em ${r.batteryPercent}%"
            r.freeBytes in 0 until MIN_FREE -> "memória do celular quase cheia"
            r.queueWaiting >= MAX_QUEUE -> "${r.queueWaiting} fotos esperando envio: a fila está muito atrasada"
            else -> null
        }
        val warnings = listOfNotNull(
            "celular quente".takeIf { r.thermalStatus == THERMAL_MODERATE || (r.batteryTempC != null && r.batteryTempC >= WARN_TEMP_C) },
            "bateria em ${r.batteryPercent}%".takeIf { !r.charging && r.batteryPercent in 0..WARN_BATTERY },
            "pouca memória livre".takeIf { r.freeBytes in 0 until WARN_FREE },
            "fila de envio crescendo (${r.queueWaiting})".takeIf { r.queueWaiting >= WARN_QUEUE },
        )
        return Result(stop, warnings)
    }
}

/**
 * Prioridade de velocidade feita à mão (o Camera2 não tem): com o obturador fixo na velocidade
 * mínima, o ISO sobe ou desce até o brilho médio do quadro chegar no alvo, sem passar do ISO máximo.
 */
object ExposureLoop {
    /** Brilho médio desejado (0..255), ajustado pela compensação em EV. */
    fun target(ev: Float) = (118f * Math.pow(2.0, ev.toDouble()).toFloat()).coerceIn(30f, 220f)

    /** Próximo ISO: anda no máximo meio EV por passo, para não piscar. */
    fun next(iso: Int, meanLuma: Float, target: Float, minIso: Int, maxIso: Int): Int {
        if (meanLuma <= 0f) return maxIso
        val ratio = (target / meanLuma).coerceIn(0.7f, 1.41f)
        if (ratio in 0.94f..1.06f) return iso.coerceIn(minIso, maxIso)
        return (iso * ratio).toInt().coerceIn(minIso, maxIso)
    }

    /** No ISO máximo e ainda escuro: falta luz para essa velocidade. */
    fun tooDark(iso: Int, meanLuma: Float, target: Float, maxIso: Int) = iso >= maxIso && meanLuma < target * 0.6f
}
