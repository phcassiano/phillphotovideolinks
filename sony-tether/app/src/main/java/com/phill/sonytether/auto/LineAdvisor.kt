package com.phill.sonytether.auto

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Caminhos de quem passou (guardados durante o teste ou com o Auto armado) e a linha que teria
 * fotografado mais gente. Cada ponto de prova tem um jeito: atleta passando de lado, vindo de
 * frente, estrada em curva. Em vez de adivinhar, o Revela Auto testa milhares de linhas nos
 * caminhos de verdade e fica com a que pega mais atletas já grandes e inteiros na imagem.
 */
class LineAdvisor {
    class Point(val time: Long, val box: Box)

    private val paths = LinkedHashMap<Int, ArrayList<Point>>()

    val people get() = paths.values.count { it.size >= MIN_POINTS }

    /** Junta o ponto de cada pessoa rastreada neste quadro. */
    fun record(now: Long, tracks: List<Tracker.Track>) {
        for (t in tracks) {
            if (t.lastSeen != now) continue
            val path = paths.getOrPut(t.id) { ArrayList() }
            if (path.size < MAX_POINTS) path += Point(now, t.box)
        }
        while (paths.size > MAX_PATHS) paths.remove(paths.keys.first())
    }

    fun clear() = paths.clear()

    class Suggestion(val line: Line, val caught: Int, val currentCaught: Int, val people: Int)

    /** A melhor linha para [settings] (tamanho mínimo, pés ou centro), e quantos ela pegaria. */
    fun suggest(settings: AutoSettings): Suggestion? {
        val list = paths.values.filter { it.size >= MIN_POINTS }
        if (list.isEmpty()) return null
        var best: Line? = null
        var bestScore = -1.0
        var bestCaught = 0
        for (a in 0 until ANGLES) {
            val angle = PI * a / ANGLES
            val dx = cos(angle).toFloat()
            val dy = sin(angle).toFloat()
            for (gy in 1..9) for (gx in 1..9) {
                val line = across(gx / 10f, gy / 10f, dx, dy) ?: continue
                val (caught, size) = score(list, line, settings)
                // Mais atletas; empate, os maiores na foto.
                val s = caught + size * 0.5
                if (s > bestScore) {
                    bestScore = s
                    best = line
                    bestCaught = caught
                }
            }
        }
        val line = best ?: return null
        return Suggestion(line, bestCaught, score(list, settings.line, settings).first, list.size)
    }

    /**
     * Quantos caminhos cruzam [line] com a pessoa grande o bastante, inteira na imagem e andando,
     * e a altura média deles nesse momento (0..1).
     */
    fun score(list: List<List<Point>>, line: Line, s: AutoSettings): Pair<Int, Double> {
        var caught = 0
        var heights = 0.0
        for (path in list) {
            var prev = 0f
            for ((i, p) in path.withIndex()) {
                val b = p.box
                val d = line.signed(b.cx, if (s.feet) b.bottom else b.cy)
                if (i > 0 && prev * d < 0) {
                    val whole = b.left >= 0.01f && b.right <= 0.99f && b.top >= 0.005f
                    if (b.height >= s.minHeight && whole) {
                        caught++
                        heights += b.height
                    }
                    break
                }
                if (d != 0f) prev = d
            }
        }
        return caught to if (caught == 0) 0.0 else heights / caught
    }

    companion object {
        const val MIN_POINTS = 4
        const val MAX_POINTS = 400
        const val MAX_PATHS = 400
        const val ANGLES = 12

        /** A linha que passa por ([x],[y]) na direção ([dx],[dy]), de borda a borda (com 2% de folga). */
        fun across(x: Float, y: Float, dx: Float, dy: Float): Line? {
            val lo = 0.02f
            val hi = 0.98f
            val ts = ArrayList<Float>()
            if (abs(dx) > 1e-4f) { ts += (lo - x) / dx; ts += (hi - x) / dx }
            if (abs(dy) > 1e-4f) { ts += (lo - y) / dy; ts += (hi - y) / dy }
            val inside = ts.filter { t -> (x + t * dx) in lo - 1e-3f..hi + 1e-3f && (y + t * dy) in lo - 1e-3f..hi + 1e-3f }
            if (inside.size < 2) return null
            val t0 = inside.min()
            val t1 = inside.max()
            if (t1 - t0 < 0.3f) return null
            // A sempre em cima (ou à esquerda), como nos perfis.
            val a = x + t0 * dx to y + t0 * dy
            val b = x + t1 * dx to y + t1 * dy
            val (p, q) = if (a.second < b.second - 1e-3f || (abs(a.second - b.second) <= 1e-3f && a.first < b.first)) a to b else b to a
            return Line(p.first, p.second, q.first, q.second)
        }
    }
}
