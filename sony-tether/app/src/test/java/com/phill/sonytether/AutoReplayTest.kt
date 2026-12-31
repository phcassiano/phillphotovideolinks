package com.phill.sonytether

import com.phill.sonytether.auto.AutoEngine
import com.phill.sonytether.auto.AutoEvent
import com.phill.sonytether.auto.AutoProfile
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
    private val frames: List<Pair<Long, List<Box>>> by lazy { load("corrida-deteccoes.txt") }

    private fun load(name: String): List<Pair<Long, List<Box>>> =
        javaClass.classLoader!!.getResource(name)!!.readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line ->
                val (t, list) = line.split(";")
                t.toLong() to list.split("|").filter { it.isNotBlank() }.map {
                    val v = it.split(",").map(String::toFloat)
                    Box(v[0], v[1], v[2].coerceAtMost(1f), v[3].coerceAtMost(1f), v[4])
                }.filter(PersonDetector::looksLikeAPerson)
            }

    private fun run(
        onlyBiggest: Boolean,
        frames: List<Pair<Long, List<Box>>> = this.frames,
        settings: AutoSettings = AutoSettings(Line(0.5f, 0.05f, 0.5f, 0.95f), Zone.ALL, minHeight = 0.25f, cooldownMs = 600, burst = 3, maxPerMinute = 600),
    ): List<AutoEvent> {
        val events = ArrayList<AutoEvent>()
        val e = AutoEngine(settings) { events += it }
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

    /**
     * Gravação de tela do Revela Auto numa corrida de rua (Phill, 31/12/2026): a estrada faz curva e
     * os atletas vêm e vão ao longo dela. Com a linha em pé no meio, quem vem cruza ainda pequeno
     * (e é descartado) e sai pela esquerda grande sem cruzar nada. O modo teste guarda os caminhos e
     * sugere a linha; com ela, o Auto pega bem mais gente.
     */
    @Test
    fun suggestedLineCatchesMoreRunners() {
        val video = load("corrida-de-frente-deteccoes.txt")
        val standing = AutoSettings(Line(0.52f, 0.1f, 0.52f, 0.9f), Zone.ALL, minHeight = 0.25f, cooldownMs = 400, burst = 3, maxPerMinute = 600)
        fun fired(events: List<AutoEvent>) = events.filter { it.kind == AutoEvent.Kind.FIRE || it.kind == AutoEvent.Kind.LATE_FIRE }
        val before = fired(run(false, video, standing))
        // Modo teste com a linha do dia: só observa e guarda os caminhos.
        val e = AutoEngine(standing)
        e.arm(0, testMode = true)
        for ((t, boxes) in video) e.onFrame(t, boxes)
        val tip = e.advisor.suggest(standing)!!
        val after = fired(run(false, video, standing.copy(line = tip.line)))
        println(
            "Pessoas vistas: ${tip.people} · linha do dia: ${before.size} disparos (o conselheiro conta ${tip.currentCaught}) · " +
                "linha sugerida ${tip.line}: ${after.size} disparos (conta ${tip.caught})",
        )
        assertEquals(after.size, after.map { it.track }.distinct().size)
        assertTrue(after.size >= before.size + 3)
    }
}
