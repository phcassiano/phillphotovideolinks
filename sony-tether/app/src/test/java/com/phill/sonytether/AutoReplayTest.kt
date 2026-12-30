package com.phill.sonytether

import com.phill.sonytether.auto.AutoEngine
import com.phill.sonytether.auto.AutoEvent
import com.phill.sonytether.auto.AutoSettings
import com.phill.sonytether.auto.Box
import com.phill.sonytether.auto.Line
import com.phill.sonytether.auto.PersonDetector
import com.phill.sonytether.auto.Zone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Revela Auto num vídeo de corrida de verdade: as pessoas que o detector achou em cada quadro
 * (10 por segundo, gravadas em corrida-deteccoes.txt) passam pela decisão de disparo, com a
 * linha em pé no meio da imagem, como no perfil Corrida.
 */
class AutoReplayTest {
    private val frames: List<Pair<Long, List<Box>>> by lazy {
        javaClass.classLoader!!.getResource("corrida-deteccoes.txt")!!.readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line ->
                val (t, list) = line.split(";")
                t.toLong() to list.split("|").filter { it.isNotBlank() }.map {
                    val v = it.split(",").map(String::toFloat)
                    Box(v[0], v[1], v[2].coerceAtMost(1f), v[3].coerceAtMost(1f), v[4])
                }.filter(PersonDetector::looksLikeAPerson)
            }
    }

    private fun run(onlyBiggest: Boolean): List<AutoEvent> {
        val events = ArrayList<AutoEvent>()
        val e = AutoEngine(AutoSettings(Line(0.5f, 0.05f, 0.5f, 0.95f), Zone.ALL, minHeight = 0.25f, cooldownMs = 600, burst = 3, maxPerMinute = 600)) { events += it }
        e.arm(0, testMode = false)
        var doneAt = -1L
        for ((t, boxes) in frames) {
            if (doneAt in 0..t) {
                e.captureDone(t, ok = true, photos = 3)
                doneAt = -1
            }
            // Como o detector antigo (pose): só a pessoa maior do quadro.
            val seen = if (onlyBiggest) listOfNotNull(boxes.maxByOrNull { it.height }) else boxes
            if (e.onFrame(t, seen) > 0) doneAt = t + 300
        }
        return events
    }

    @Test
    fun realRaceVideo() {
        val now = run(onlyBiggest = false)
        val before = run(onlyBiggest = true)
        val fired = now.filter { it.kind == AutoEvent.Kind.FIRE || it.kind == AutoEvent.Kind.LATE_FIRE }
        println("Disparos (detector novo): ${fired.size} · antes (uma pessoa por quadro): ${before.count { it.kind == AutoEvent.Kind.FIRE }}")
        fired.forEach { println("  ${it.time} ms · pessoa ${it.track} · ${it.kind.label}") }
        now.filter { it.kind !in setOf(AutoEvent.Kind.FIRE, AutoEvent.Kind.LATE_FIRE, AutoEvent.Kind.PHOTO, AutoEvent.Kind.ARM) }
            .forEach { println("  ${it.time} ms · pessoa ${it.track} · ${it.kind.label} ${it.detail}") }
        // Nunca duas rajadas para a mesma pessoa.
        assertEquals(fired.size, fired.map { it.track }.distinct().size)
        assertTrue(fired.size >= before.count { it.kind == AutoEvent.Kind.FIRE })
    }
}
