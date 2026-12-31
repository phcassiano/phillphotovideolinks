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
        val v = signed(x, y)
        return if (v > 0) 1 else if (v < 0) -1 else 0
    }

    /** Distância com sinal até a linha (0..1 da imagem): o sinal é o lado. */
    fun signed(x: Float, y: Float): Float {
        val len = hypot(bx - ax, by - ay).coerceAtLeast(1e-6f)
        return ((bx - ax) * (y - ay) - (by - ay) * (x - ax)) / len
    }

    /** Velocidade [vx],[vy] na direção que atravessa a linha (com o mesmo sinal de [signed]). */
    fun across(vx: Float, vy: Float): Float {
        val len = hypot(bx - ax, by - ay).coerceAtLeast(1e-6f)
        return ((bx - ax) * vy - (by - ay) * vx) / len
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

/** Maior rajada permitida (fotos por disparo). */
const val MAX_BURST = 10

data class AutoSettings(
    val line: Line = Line(0.5f, 0.1f, 0.5f, 0.9f),
    val zone: Zone = Zone.ALL,
    val direction: Direction = Direction.ANY,
    /** Altura mínima da pessoa, em fração da altura da imagem: ignora quem está longe. */
    val minHeight: Float = 0.2f,
    /** Confiança média mínima do detector. As caixas já passam por 3 quadros seguidos, então dá para ser mais baixa. */
    val minConfidence: Float = 0.4f,
    val cooldownMs: Long = 1500,
    /** Fotos por disparo (rajada), de 1 a [MAX_BURST]. */
    val burst: Int = 3,
    /** Tempo entre as fotos da rajada (ms). 0 = o mais rápido que o celular faz. */
    val burstIntervalMs: Int = 0,
    /** Quantas fotos de cada rajada vão para a venda/envio: 0 = todas as nítidas e diferentes; N = as N mais nítidas. */
    val keepPerBurst: Int = 0,
    val maxPerMinute: Int = 40,
    val maxPerSession: Int = 3000,
    /** Quadros seguidos em que a pessoa precisa aparecer antes de contar: some com o "fantasma" de um quadro só. */
    val minHits: Int = 3,
    /** Faixa em volta da linha (0..1) que não muda o lado: quem fica parado em cima dela não dispara. */
    val band: Float = 0.02f,
    /** Velocidade mínima atravessando a linha, em imagens por segundo: público parado e braço mexendo não contam. */
    val minSpeed: Float = 0.05f,
    /**
     * O ponto do atleta que cruza a linha: os pés (true; corrida, chegada: é onde ele está no chão,
     * e anda mesmo quando ele vem de frente para o celular) ou o centro do corpo (false; salto).
     */
    val feet: Boolean = true,
) {
    fun clamped() = copy(
        burst = burst.coerceIn(1, MAX_BURST),
        burstIntervalMs = burstIntervalMs.coerceIn(0, 1000),
        keepPerBurst = keepPerBurst.coerceIn(0, MAX_BURST),
        minHeight = minHeight.coerceIn(0f, 1f),
        minConfidence = minConfidence.coerceIn(0f, 1f),
        cooldownMs = cooldownMs.coerceIn(0, 60_000),
        maxPerMinute = maxPerMinute.coerceIn(1, 600),
        maxPerSession = maxPerSession.coerceIn(1, 100_000),
        minHits = minHits.coerceIn(1, 10),
        band = band.coerceIn(0f, 0.2f),
        minSpeed = minSpeed.coerceIn(0f, 5f),
    )
}

/**
 * Liga cada caixa à mesma pessoa do quadro anterior. Prevê onde cada pessoa deve estar agora
 * (pela velocidade) e escolhe pela sobreposição das caixas e pela distância, o que segura o
 * rastro quando dois atletas passam lado a lado. Uma pessoa some se ficar [maxMissingMs] sem
 * aparecer.
 */
class Tracker(private val maxDistance: Float = 0.18f, private val maxMissingMs: Long = 700) {
    class Track(val id: Int, var x: Float, var y: Float, var box: Box, var lastSeen: Long, var side: Int, var fired: Boolean = false) {
        /** Velocidade (imagens por segundo), média suave. */
        var vx = 0f
        var vy = 0f
        /** Velocidade de baixo da caixa (os pés): quem vem de frente cresce para baixo. */
        var vb = 0f
        /** Quadros em que apareceu. */
        var hits = 1
        /** Confiança e altura médias: um quadro ruim não derruba a pessoa. */
        var confidence = box.confidence
        var height = box.height
        /** Cruzou antes de estar confirmada: o lado de onde veio, para decidir quando confirmar. */
        var crossedFrom = 0

        fun predicted(now: Long): Box {
            val dt = ((now - lastSeen).coerceAtMost(500)) / 1000f
            return Box(box.left + vx * dt, box.top + vy * dt, box.right + vx * dt, box.bottom + vy * dt, box.confidence)
        }
    }

    private var nextId = 1
    val tracks = ArrayList<Track>()

    /** Devolve, para cada caixa, a pessoa a que ela pertence e o lado da linha onde estava antes. */
    fun update(now: Long, boxes: List<Box>, line: Line, band: Float = 0f, leadMs: Long = 0, feet: Boolean = false): List<Pair<Track, Int>> {
        tracks.removeAll { now - it.lastSeen > maxMissingMs }
        // Todos os pares possíveis, do mais parecido para o menos.
        val pairs = ArrayList<Triple<Float, Track, Box>>()
        for (t in tracks) {
            val p = t.predicted(now)
            for (b in boxes) {
                val d = hypot(p.cx - b.cx, p.cy - b.cy)
                val iou = iou(p, b)
                if (iou >= 0.1f || d <= maxDistance) pairs += Triple(d - iou, t, b)
            }
        }
        pairs.sortBy { it.first }
        val usedT = HashSet<Track>()
        val usedB = HashSet<Box>()
        val out = ArrayList<Pair<Track, Int>>()
        for ((_, t, b) in pairs) {
            if (t in usedT || b in usedB) continue
            usedT += t
            usedB += b
            out += t to move(t, b, now, line, band, leadMs, feet)
        }
        for (b in boxes.sortedByDescending { it.height }) {
            if (b in usedB) continue
            val t = Track(nextId++, b.cx, b.cy, b, now, sideOf(line, b.cx, if (feet) b.bottom else b.cy, band, 0))
            tracks += t
            out += t to t.side
        }
        return out
    }

    private fun move(t: Track, b: Box, now: Long, line: Line, band: Float, leadMs: Long, feet: Boolean): Int {
        val dt = (now - t.lastSeen) / 1000f
        if (dt > 0.001f) {
            val a = if (t.hits == 1) 1f else 0.5f
            t.vx += a * ((b.cx - t.x) / dt - t.vx)
            t.vy += a * ((b.cy - t.y) / dt - t.vy)
            t.vb += a * ((b.bottom - t.box.bottom) / dt - t.vb)
        }
        t.x = b.cx
        t.y = b.cy
        t.box = b
        t.lastSeen = now
        t.hits++
        t.confidence += 0.4f * (b.confidence - t.confidence)
        t.height += 0.4f * (b.height - t.height)
        val before = t.side
        // Onde a pessoa vai estar quando a câmera expuser a foto: dispara antes para ela sair na linha.
        val lead = if (t.hits >= 3) leadMs.coerceIn(0, 500) / 1000f else 0f
        t.side = if (feet) sideOf(line, b.cx + t.vx * lead, b.bottom + t.vb * lead, band, before)
        else sideOf(line, b.cx + t.vx * lead, b.cy + t.vy * lead, band, before)
        return before
    }

    /** Lado com uma faixa morta em volta da linha: dentro dela, continua no lado de antes. */
    private fun sideOf(line: Line, x: Float, y: Float, band: Float, before: Int): Int {
        val d = line.signed(x, y)
        return when {
            d > band -> 1
            d < -band -> -1
            before != 0 -> before
            else -> 0
        }
    }

    fun clear() = tracks.clear()

    companion object {
        const val MIN_HITS_DEFAULT = 3

        fun iou(a: Box, b: Box): Float {
            val w = minOf(a.right, b.right) - maxOf(a.left, b.left)
            val h = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
            if (w <= 0 || h <= 0) return 0f
            val inter = w * h
            val union = (a.right - a.left) * (a.bottom - a.top) + (b.right - b.left) * (b.bottom - b.top) - inter
            return if (union <= 0) 0f else inter / union
        }
    }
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
        LIMIT_SESSION("limite da sessão"), BUSY("ainda fotografando"), STILL("devagar demais na linha"),
        LATE_FIRE("disparo logo depois da rajada anterior"),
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

    /** Caminhos de quem passou com o Auto armado (teste ou de verdade), para sugerir a linha. */
    val advisor = LineAdvisor()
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

    /**
     * Quanto antes disparar (ms): o tempo do quadro até a câmera expor a foto. O Revela Auto mede
     * isso a cada rajada; com ele, a foto sai com o atleta na linha, não um passo depois.
     */
    var leadMs = 0L

    /** Quem cruzou durante a rajada ou a pausa (grupo): dispara assim que der, se ainda estiver na imagem. */
    private val waiting = ArrayList<Pair<Tracker.Track, Long>>()

    fun onFrame(now: Long, boxes: List<Box>): Int {
        val s = settings
        if (state == AutoState.COOLDOWN && now - lastFire >= s.cooldownMs) state = if (test) AutoState.TEST else AutoState.ARMED
        val matched = tracker.update(now, boxes, s.line, s.band, leadMs, s.feet)
        if (armed) advisor.record(now, tracker.tracks)
        if (!armed) {
            waiting.clear()
            return 0
        }
        var fire = 0
        for ((track, before) in matched) {
            if (track.fired) continue
            val side = track.side
            // Cruzou antes de confirmar (entrou rápido perto da linha): guarda de onde veio.
            if (before != 0 && side != 0 && side != before && track.hits < s.minHits && track.crossedFrom == 0) track.crossedFrom = before
            val from = when {
                track.hits < s.minHits -> continue
                before != 0 && side != 0 && side != before -> before
                track.crossedFrom != 0 && track.crossedFrom != side -> track.crossedFrom
                else -> continue
            }
            track.crossedFrom = 0
            // Cruzou: de [from] para [side].
            track.fired = true
            val b = track.box
            val speed = abs(s.line.across(track.vx, if (s.feet) track.vb else track.vy))
            val reason = when {
                !s.zone.contains(b.cx, b.cy) -> AutoEvent.Kind.OUTSIDE
                track.height < s.minHeight -> AutoEvent.Kind.SMALL
                track.confidence < s.minConfidence -> AutoEvent.Kind.LOW_CONFIDENCE
                speed < s.minSpeed -> AutoEvent.Kind.STILL
                s.direction == Direction.FORWARD && side != FORWARD_SIDE -> AutoEvent.Kind.WRONG_WAY
                s.direction == Direction.BACKWARD && side == FORWARD_SIDE -> AutoEvent.Kind.WRONG_WAY
                else -> null
            }
            val detail = String.format(java.util.Locale.US, "altura %.2f, confiança %.2f, velocidade %.2f", track.height, track.confidence, speed)
            if (reason != null) {
                log(AutoEvent(now, reason, track.id, detail))
                continue
            }
            log(AutoEvent(now, AutoEvent.Kind.CROSS, track.id, detail))
            val blocked = blockedBy(now, fire)
            if (blocked != null) {
                log(AutoEvent(now, blocked, track.id))
                if (blocked == AutoEvent.Kind.BUSY || blocked == AutoEvent.Kind.COOLDOWN) waiting += track to now
                continue
            }
            fire = shoot(now, track, AutoEvent.Kind.FIRE)
        }
        // Grupo: atletas que cruzaram com a câmera ocupada. Assim que ela fica livre, uma rajada para o
        // que está mais perto da linha; a pausa entre disparos não vale aqui (cada um é outra pessoa).
        waiting.removeAll { (track, at) -> now - at > WAIT_MS || now - track.lastSeen > 300 || track !in tracker.tracks || !inFrame(track.predicted(now + leadMs)) }
        if (fire == 0 && waiting.isNotEmpty() && state != AutoState.CAPTURING && blockedBy(now, 0, ignoreCooldown = true) == null) {
            val next = waiting.minBy { (t, _) -> abs(s.line.signed(t.x, if (s.feet) t.box.bottom else t.y)) }
            waiting.remove(next)
            fire = shoot(now, next.first, AutoEvent.Kind.LATE_FIRE)
        }
        return fire
    }

    /** A pessoa inteira ainda cabe na foto (com uma folga de 2% de cada lado). */
    private fun inFrame(b: Box) = b.left >= -0.02f && b.right <= 1.02f && b.top >= -0.05f

    private fun blockedBy(now: Long, fire: Int, ignoreCooldown: Boolean = false): AutoEvent.Kind? {
        val s = settings
        while (shots.isNotEmpty() && now - shots.first() >= 60_000) shots.removeFirst()
        return when {
            fire > 0 || state == AutoState.CAPTURING -> AutoEvent.Kind.BUSY
            !ignoreCooldown && now - lastFire < s.cooldownMs -> AutoEvent.Kind.COOLDOWN
            sessionShots >= s.maxPerSession -> AutoEvent.Kind.LIMIT_SESSION
            shots.size >= s.maxPerMinute -> AutoEvent.Kind.LIMIT_MINUTE
            else -> null
        }
    }

    /** A pessoa que fez disparar a última rajada (a caixa dela vai para a escolha da melhor foto). */
    var lastTrigger: Box? = null
        private set

    private fun shoot(now: Long, track: Tracker.Track, kind: AutoEvent.Kind): Int {
        val s = settings
        val n = minOf(s.burst, s.maxPerSession - sessionShots)
        lastFire = now
        lastTrigger = track.predicted(now + leadMs)
        if (test) {
            state = AutoState.COOLDOWN
            log(AutoEvent(now, AutoEvent.Kind.TEST_FIRE, track.id, "$n foto(s) seriam tiradas"))
            return 0
        }
        repeat(n) { shots.addLast(now) }
        sessionShots += n
        state = AutoState.CAPTURING
        log(AutoEvent(now, kind, track.id, "$n foto(s)"))
        return n
    }

    /** Tempo que falta da pausa entre disparos, para mostrar na tela. */
    fun cooldownLeft(now: Long) = if (state == AutoState.COOLDOWN) maxOf(0, settings.cooldownMs - (now - lastFire)) else 0

    companion object {
        const val MAX_ERRORS = 3
        /** Até quanto tempo depois de cruzar ainda vale disparar para quem esperou a rajada anterior (se ainda couber na foto). */
        const val WAIT_MS = 1500L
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
