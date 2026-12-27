package com.phill.sonytether.auto

import java.util.Locale

/**
 * Relatório de aproveitamento de uma sessão do Revela Auto, montado a partir do log de decisões
 * e do resultado das fotos (seleção automática). Serve para o teste de campo: compara com a
 * contagem manual de cruzamentos reais.
 */
class AutoReport {
    class Shot(val burstId: Int, val blurry: Boolean, val duplicate: Boolean)

    val events = ArrayList<AutoEvent>()
    val shots = ArrayList<Shot>()
    val latencies = ArrayList<Long>()
    val uploads = LinkedHashMap<String, Int>()
    var manualCount = 0

    fun add(e: AutoEvent) = events.add(e)
    fun count(kind: AutoEvent.Kind) = events.count { it.kind == kind }

    /** Tempo armado (de verdade e em teste), somando cada trecho entre armar e desarmar/parar. */
    fun armedMs(now: Long): Pair<Long, Long> {
        var real = 0L
        var test = 0L
        var since = -1L
        var inTest = false
        for (e in events) when (e.kind) {
            AutoEvent.Kind.ARM, AutoEvent.Kind.ARM_TEST -> { since = e.time; inTest = e.kind == AutoEvent.Kind.ARM_TEST }
            AutoEvent.Kind.DISARM, AutoEvent.Kind.STOP -> if (since >= 0) {
                if (inTest) test += e.time - since else real += e.time - since
                since = -1
            }
            else -> {}
        }
        if (since >= 0) if (inTest) test += now - since else real += now - since
        return real to test
    }

    fun text(now: Long, header: List<String>): String = buildString {
        header.forEach { appendLine(it) }
        val (real, test) = armedMs(now)
        appendLine("Armado: ${duration(real)}" + if (test > 0) " · em teste: ${duration(test)}" else "")
        val crosses = count(AutoEvent.Kind.CROSS)
        val fires = count(AutoEvent.Kind.FIRE)
        appendLine("Cruzamentos válidos: $crosses")
        appendLine("Disparos: $fires (${shots.size} fotos) · de teste: ${count(AutoEvent.Kind.TEST_FIRE)}")
        val blocked = listOf(AutoEvent.Kind.COOLDOWN, AutoEvent.Kind.BUSY, AutoEvent.Kind.LIMIT_MINUTE, AutoEvent.Kind.LIMIT_SESSION)
            .map { it to count(it) }.filter { it.second > 0 }
        if (blocked.isNotEmpty()) appendLine("Cruzou mas não disparou: " + blocked.joinToString(", ") { "${it.first.label} ${it.second}" })
        val ignored = listOf(AutoEvent.Kind.WRONG_WAY, AutoEvent.Kind.SMALL, AutoEvent.Kind.LOW_CONFIDENCE, AutoEvent.Kind.OUTSIDE)
            .map { it to count(it) }.filter { it.second > 0 }
        if (ignored.isNotEmpty()) appendLine("Ignorados: " + ignored.joinToString(", ") { "${it.first.label} ${it.second}" })
        val good = shots.count { !it.blurry && !it.duplicate }
        val bursts = shots.groupBy { it.burstId }
        val goodBursts = bursts.values.count { b -> b.any { !it.blurry } }
        appendLine("Fotos aproveitáveis: $good de ${shots.size} (tremidas ${shots.count { it.blurry }}, repetidas da rajada ${shots.count { it.duplicate && !it.blurry }})")
        if (bursts.isNotEmpty()) appendLine("Disparos com pelo menos uma foto nítida: $goodBursts de ${bursts.size} (${pct(goodBursts, bursts.size)})")
        if (manualCount > 0) {
            appendLine("Contagem manual: $manualCount cruzamentos reais")
            appendLine("Cruzamentos reais com foto nítida: ${pct(minOf(goodBursts, manualCount), manualCount)} (meta: 90%)")
            val useless = (fires - goodBursts).coerceAtLeast(0) + (fires - manualCount).coerceAtLeast(0)
            appendLine("Disparos inúteis (sem foto nítida ou além dos reais): ${pct(minOf(useless, fires), fires)} (meta: menos de 10%)")
        }
        if (latencies.isNotEmpty()) appendLine("Latência do disparo: média ${latencies.average().toLong()} ms, máxima ${latencies.maxOrNull()} ms")
        appendLine("Erros de captura: ${count(AutoEvent.Kind.CAPTURE_ERROR)}")
        val stops = events.filter { it.kind == AutoEvent.Kind.STOP }
        appendLine("Paradas de segurança: ${stops.size}" + if (stops.isNotEmpty()) " (" + stops.joinToString("; ") { it.detail } + ")" else "")
        if (uploads.isNotEmpty()) appendLine("Na fila de envio: " + uploads.entries.joinToString(", ") { "${it.key} ${it.value}" })
    }

    companion object {
        fun pct(a: Int, b: Int) = if (b <= 0) "—" else "${a * 100 / b}%"

        fun duration(ms: Long): String {
            val min = ms / 60_000
            return if (min >= 60) String.format(Locale.US, "%dh %02dmin", min / 60, min % 60) else "${min} min ${ms / 1000 % 60} s"
        }
    }
}
