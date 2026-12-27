package com.phill.sonytether.auto

import kotlin.math.abs
import kotlin.math.hypot

/**
 * O que decide quando fotografar no Revela Auto. Não sabe nada de câmera nem de tela: recebe as
 * pessoas vistas em cada quadro (caixas em 0..1, já de pé como na tela) e responde se é hora de
 * disparar. Tudo testável sem aparelho.
 */

/** Uma pessoa vista num quadro: caixa normalizada (0..1) e confiança do detector (0..1). */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float, val confidence: Float) {
    val cx get() = (left + right) / 2
    val cy get() = (top + bottom) / 2
    val height get() = bottom - top
}

/** Linha de disparo, de A até B (0..1). O "lado" de um ponto é o sinal do produto vetorial. */
data class Line(val ax: Float, val ay: Float, val bx: Float, val by: Float) {
    fun side(x: Float, y: Float): Int {
        val v = (bx - ax) * (y - ay) - (by - ay) * (x - ax)
        return if (v > 0) 1 else if (v < 0) -1 else 0
    }
}

/** Zona onde as pessoas contam (fora dela, ignora): público, juiz, quem passa atrás. */
data class Zone(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom

    companion object {
        val ALL = Zone(0f, 0f, 1f, 1f)
    }
}

/**
 * Sentido do cruzamento. Com a linha em pé (A em cima, B embaixo), IDA é da esquerda para a
 * direita; deitada (A à esquerda, B à direita), IDA é de baixo para cima.
 */
enum class Direction(val label: String) { ANY("Os dois sentidos"), FORWARD("Só ida"), BACKWARD("Só volta") }

data class AutoSettings(
    val line: Line = Line(0.5f, 0.1f, 0.5f, 0.9f),
    val zone: Zone = Zone.ALL,
    val direction: Direction = Direction.ANY,
    /** Altura mínima da pessoa, em fração da altura da imagem: ignora quem está longe. */
    val minHeight: Float = 0.2f,
    val minConfidence: Float = 0.5f,
    val cooldownMs: Long = 1500,
    /** Fotos por disparo (rajada curta), de 1 a 5. */
    val burst: Int = 3,
    val maxPerMinute: Int = 40,
    val maxPerSession: Int = 3000,
) {
    fun clamped() = copy(
        burst = burst.coerceIn(1, 5),
        minHeight = minHeight.coerceIn(0f, 1f),
        minConfidence = minConfidence.coerceIn(0f, 1f),
        cooldownMs = cooldownMs.coerceIn(0, 60_000),
        maxPerMinute = maxPerMinute.coerceIn(1, 600),
        maxPerSession = maxPerSession.coerceIn(1, 100_000),
    )
}

/**
 * Liga cada caixa à pessoa do quadro anterior mais perto (rastreamento simples). Uma pessoa some
 * se ficar [maxMissingMs] sem aparecer.
 */
class Tracker(private val maxDistance: Float = 0.18f, private val maxMissingMs: Long = 700) {
    class Track(val id: Int, var x: Float, var y: Float, var box: Box, var lastSeen: Long, var side: Int, var fired: Boolean = false)

    private var nextId = 1
    val tracks = ArrayList<Track>()

    /** Devolve, para cada caixa, a pessoa a que ela pertence e o lado da linha onde estava antes. */
    fun update(now: Long, boxes: List<Box>, line: Line): List<Pair<Track, Int>> {
        tracks.removeAll { now - it.lastSeen > maxMissingMs }
        val free = tracks.toMutableList()
        val out = ArrayList<Pair<Track, Int>>()
        for (b in boxes.sortedByDescending { it.height }) {
            val match = free.minByOrNull { hypot(it.x - b.cx, it.y - b.cy) }?.takeIf { hypot(it.x - b.cx, it.y - b.cy) <= maxDistance }
            val track = match?.also { free.remove(it) } ?: Track(nextId++, b.cx, b.cy, b, now, line.side(b.cx, b.cy)).also { tracks += it }
            val before = track.side
            track.x = b.cx
            track.y = b.cy
            track.box = b
            track.lastSeen = now
            val side = line.side(b.cx, b.cy)
            if (side != 0) track.side = side
            out += track to before
        }
        return out
    }

    fun clear() = tracks.clear()
}

/** Estados do Revela Auto. Sempre começa DESARMADO; só o fotógrafo arma. */
enum class AutoState(val label: String) {
    DISARMED("Desarmado"), ARMED("Armado"), TEST("Teste (não fotografa)"), CAPTURING("Fotografando"),
    COOLDOWN("Pausa entre disparos"), STOPPED("Parado"),
}

/** Um registro do que o Revela Auto decidiu: vai para o log e para o relatório. */
data class AutoEvent(val time: Long, val kind: Kind, val track: Int = 0, val detail: String = "") {
    enum class Kind(val label: String) {
        ARM("armado"), ARM_TEST("armado em teste"), DISARM("desarmado"), STOP("parada de segurança"),
        CROSS("cruzou a linha"), FIRE("disparo"), TEST_FIRE("disparo de teste (sem foto)"),
        WRONG_WAY("cruzou no sentido contrário"), SMALL("pequena demais"), LOW_CONFIDENCE("confiança baixa"),
        OUTSIDE("fora da zona"), COOLDOWN("na pausa entre disparos"), LIMIT_MINUTE("limite por minuto"),
        LIMIT_SESSION("limite da sessão"), BUSY("ainda fotografando"),
        PHOTO("foto salva"), CAPTURE_ERROR("erro na captura"),
    }
}

/**
 * A máquina de estados: armar, desarmar, parar, e para cada quadro decidir se dispara.
 * [onFrame] devolve quantas fotos tirar agora (0 = nada).
 */
class AutoEngine(settings: AutoSettings = AutoSettings(), private val log: (AutoEvent) -> Unit = {}) {
    var settings = settings.clamped()
        set(value) {
            field = value.clamped()
            tracker.clear()
        }

    var state = AutoState.DISARMED
        private set
    var stopReason: String? = null
        private set
    var test = false
        private set

    val tracker = Tracker()
    private val shots = ArrayDeque<Long>()
    var sessionShots = 0
        private set
    var lastFire = Long.MIN_VALUE / 2
        private set
    private var consecutiveErrors = 0

    val armed get() = state == AutoState.ARMED || state == AutoState.TEST || state == AutoState.CAPTURING || state == AutoState.COOLDOWN

    fun arm(now: Long, testMode: Boolean) {
        test = testMode
        stopReason = null
        consecutiveErrors = 0
        tracker.clear()
        state = if (testMode) AutoState.TEST else AutoState.ARMED
        log(AutoEvent(now, if (testMode) AutoEvent.Kind.ARM_TEST else AutoEvent.Kind.ARM))
    }

    fun disarm(now: Long) {
        if (state == AutoState.DISARMED) return
        state = AutoState.DISARMED
        log(AutoEvent(now, AutoEvent.Kind.DISARM))
    }

    /** Parada de segurança: desarma e guarda o motivo, que fica na tela até armar de novo. */
    fun stop(now: Long, reason: String) {
        if (state == AutoState.STOPPED && stopReason == reason) return
        state = AutoState.STOPPED
        stopReason = reason
        log(AutoEvent(now, AutoEvent.Kind.STOP, detail = reason))
    }

    /** Fim da rajada: [ok] = as fotos chegaram. Três erros seguidos param o Auto. */
    fun captureDone(now: Long, ok: Boolean, photos: Int) {
        if (ok) {
            consecutiveErrors = 0
            log(AutoEvent(now, AutoEvent.Kind.PHOTO, detail = "$photos foto(s)"))
        } else {
            consecutiveErrors++
            log(AutoEvent(now, AutoEvent.Kind.CAPTURE_ERROR, detail = "erro $consecutiveErrors seguido(s)"))
        }
        if (state == AutoState.CAPTURING) state = AutoState.COOLDOWN
        if (consecutiveErrors >= MAX_ERRORS) stop(now, "a câmera falhou $MAX_ERRORS vezes seguidas")
    }

    fun onFrame(now: Long, boxes: List<Box>): Int {
        val s = settings
        if (state == AutoState.COOLDOWN && now - lastFire >= s.cooldownMs) state = if (test) AutoState.TEST else AutoState.ARMED
        val matched = tracker.update(now, boxes, s.line)
        if (!armed) return 0
        var fire = 0
        for ((track, before) in matched) {
            val b = track.box
            val side = track.side
            if (before == 0 || side == 0 || side == before || track.fired) continue
            // Cruzou: de [before] para [side].
            track.fired = true
            val reason = when {
                !s.zone.contains(b.cx, b.cy) -> AutoEvent.Kind.OUTSIDE
                b.height < s.minHeight -> AutoEvent.Kind.SMALL
                b.confidence < s.minConfidence -> AutoEvent.Kind.LOW_CONFIDENCE
                s.direction == Direction.FORWARD && side != FORWARD_SIDE -> AutoEvent.Kind.WRONG_WAY
                s.direction == Direction.BACKWARD && side == FORWARD_SIDE -> AutoEvent.Kind.WRONG_WAY
                else -> null
            }
            val detail = String.format(java.util.Locale.US, "altura %.2f, confiança %.2f", b.height, b.confidence)
            if (reason != null) {
                log(AutoEvent(now, reason, track.id, detail))
                continue
            }
            log(AutoEvent(now, AutoEvent.Kind.CROSS, track.id, detail))
            while (shots.isNotEmpty() && now - shots.first() >= 60_000) shots.removeFirst()
            val blocked = when {
                fire > 0 || state == AutoState.CAPTURING -> AutoEvent.Kind.BUSY
                now - lastFire < s.cooldownMs -> AutoEvent.Kind.COOLDOWN
                sessionShots >= s.maxPerSession -> AutoEvent.Kind.LIMIT_SESSION
                shots.size >= s.maxPerMinute -> AutoEvent.Kind.LIMIT_MINUTE
                else -> null
            }
            if (blocked != null) {
                log(AutoEvent(now, blocked, track.id))
                continue
            }
            val n = minOf(s.burst, s.maxPerSession - sessionShots)
            lastFire = now
            if (test) {
                state = AutoState.COOLDOWN
                log(AutoEvent(now, AutoEvent.Kind.TEST_FIRE, track.id, "$n foto(s) seriam tiradas"))
                continue
            }
            repeat(n) { shots.addLast(now) }
            sessionShots += n
            state = AutoState.CAPTURING
            fire = n
            log(AutoEvent(now, AutoEvent.Kind.FIRE, track.id, "$n foto(s)"))
        }
        return fire
    }

    /** Tempo que falta da pausa entre disparos, para mostrar na tela. */
    fun cooldownLeft(now: Long) = if (state == AutoState.COOLDOWN) maxOf(0, settings.cooldownMs - (now - lastFire)) else 0

    companion object {
        const val MAX_ERRORS = 3
        /** O lado para onde vai quem cruza na "ida". */
        const val FORWARD_SIDE = -1

        /** Distância (0..1) de um ponto até a linha, para arrastar a linha na tela. */
        fun distance(line: Line, x: Float, y: Float): Float {
            val dx = line.bx - line.ax
            val dy = line.by - line.ay
            val len = hypot(dx, dy).coerceAtLeast(1e-6f)
            return abs(dy * x - dx * y + line.bx * line.ay - line.by * line.ax) / len
        }
    }
}
