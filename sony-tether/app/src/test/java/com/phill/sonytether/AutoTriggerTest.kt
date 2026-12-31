package com.phill.sonytether

import com.phill.sonytether.auto.AutoEngine
import com.phill.sonytether.auto.AutoEvent
import com.phill.sonytether.auto.AutoReport
import com.phill.sonytether.auto.AutoSafety
import com.phill.sonytether.auto.AutoSettings
import com.phill.sonytether.auto.AutoState
import com.phill.sonytether.auto.Box
import com.phill.sonytether.auto.Direction
import com.phill.sonytether.auto.ExposureLoop
import com.phill.sonytether.auto.Line
import com.phill.sonytether.auto.MotionDetector
import com.phill.sonytether.auto.Zone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Revela Auto: quando dispara e quando não, sem câmera nem tela. */
class AutoTriggerTest {
    private val events = ArrayList<AutoEvent>()
    private fun engine(s: AutoSettings = AutoSettings(cooldownMs = 1000, burst = 3)) = AutoEngine(s) { events += it }

    /** Uma pessoa (altura 0.5) andando na horizontal, com o centro em [x]. */
    private fun at(x: Float, h: Float = 0.5f, conf: Float = 0.9f, y: Float = 0.5f) = Box(x - 0.05f, y - h / 2, x + 0.05f, y + h / 2, conf)

    /** Passa a pessoa de [from] até [to] em passos de 0.05, um quadro a cada 50 ms; devolve as fotos pedidas. */
    private fun walk(e: AutoEngine, from: Float, to: Float, start: Long, h: Float = 0.5f, conf: Float = 0.9f, y: Float = 0.5f): Int {
        var shots = 0
        val steps = (Math.abs(to - from) / 0.05f).toInt()
        for (i in 0..steps) {
            val x = from + (to - from) * i / steps
            shots += e.onFrame(start + i * 50L, listOf(at(x, h, conf, y)))
        }
        return shots
    }

    @Test
    fun aRunnerComingStraightAtThePhoneCrossesByTheFeet() {
        // Linha deitada atravessando a pista. O atleta vem de frente: cresce, o centro quase não desce.
        fun run(feet: Boolean): Int {
            val e = engine(AutoSettings(line = Line(0f, 0.72f, 1f, 0.72f), cooldownMs = 0, minHeight = 0.1f, feet = feet))
            e.arm(0, testMode = false)
            var shots = 0
            for (i in 0..30) {
                val h = 0.15f + i * 0.025f
                val cy = 0.5f + i * 0.004f
                shots += e.onFrame(i * 66L, listOf(Box(0.45f - h / 6, cy - h / 2, 0.45f + h / 6, cy + h / 2, 0.8f)))
            }
            return shots
        }
        assertTrue("pelos pés dispara", run(feet = true) > 0)
        assertEquals("pelo centro, nunca chega na linha", 0, run(feet = false))
    }

    @Test
    fun longBurstsUpToTen() {
        val e = engine(AutoSettings(burst = 10, burstIntervalMs = 150, keepPerBurst = 2))
        e.arm(0, testMode = false)
        assertEquals(10, walk(e, 0.2f, 0.8f, 0))
        val clamped = AutoSettings(burst = 25, burstIntervalMs = 5000, keepPerBurst = 30).clamped()
        assertEquals(10, clamped.burst)
        assertEquals(1000, clamped.burstIntervalMs)
        assertEquals(10, clamped.keepPerBurst)
    }

    @Test
    fun aOneFrameGhostNeverFires() {
        val e = engine(AutoSettings(cooldownMs = 0))
        e.arm(0, testMode = false)
        // Reflexo/sombra: aparece de um lado num quadro e do outro no seguinte, e some.
        assertEquals(0, e.onFrame(0, listOf(at(0.45f))))
        assertEquals(0, e.onFrame(50, listOf(at(0.55f))))
        assertEquals(0, e.onFrame(900, emptyList()))
        assertTrue(events.none { it.kind == AutoEvent.Kind.FIRE })
    }

    @Test
    fun someoneStandingOnTheLineDoesNotFire() {
        val e = engine(AutoSettings(cooldownMs = 0))
        e.arm(0, testMode = false)
        var shots = 0
        // Público parado em cima da linha, balançando um pouco (centro vai de 0,49 a 0,51).
        for (i in 0..60) shots += e.onFrame(i * 50L, listOf(at(0.5f + if (i % 2 == 0) 0.01f else -0.01f)))
        assertEquals(0, shots)
        // E quem cruza devagar, quase parado, também não.
        e.tracker.clear()
        for (i in 0..80) shots += e.onFrame(10_000 + i * 100L, listOf(at(0.46f + i * 0.001f)))
        assertEquals(0, shots)
        assertTrue(events.any { it.kind == AutoEvent.Kind.STILL })
    }

    @Test
    fun theSecondRunnerOfAGroupStillGetsHisBurst() {
        val e = engine(AutoSettings(cooldownMs = 300, burst = 2))
        e.arm(0, testMode = false)
        var shots = 0
        var t = 0L
        // Dois atletas, o segundo 0,1 atrás: cruza com a câmera ainda fotografando o primeiro.
        for (i in 0..16) {
            t = i * 50L
            val a = 0.2f + i * 0.05f
            val n = e.onFrame(t, listOf(at(a, y = 0.3f), at(a - 0.1f, y = 0.75f)))
            if (n > 0 && shots == 0) e.captureDone(t + 150, ok = true, photos = n)
            shots += n
        }
        assertEquals(4, shots)
        assertEquals(1, events.count { it.kind == AutoEvent.Kind.LATE_FIRE })
    }

    @Test
    fun firesEarlyToMakeUpForTheCameraDelay() {
        fun fireX(lead: Long): Float {
            val e = engine(AutoSettings(cooldownMs = 0))
            e.leadMs = lead
            e.arm(0, testMode = false)
            for (i in 0..40) {
                val x = 0.2f + i * 0.02f
                if (e.onFrame(i * 33L, listOf(at(x))) > 0) return x
            }
            return 1f
        }
        // 0,6 imagem por segundo; 150 ms de atraso = 0,09 de imagem.
        assertTrue(fireX(150) < fireX(0) - 0.05f)
    }

    @Test
    fun startsDisarmedAndNeverFiresDisarmed() {
        val e = engine()
        assertEquals(AutoState.DISARMED, e.state)
        assertEquals(0, walk(e, 0.2f, 0.8f, 0))
        assertTrue(events.none { it.kind == AutoEvent.Kind.FIRE })
    }

    @Test
    fun crossingTheLineFiresABurstOnce() {
        val e = engine()
        e.arm(0, testMode = false)
        assertEquals(3, walk(e, 0.2f, 0.8f, 0))
        assertEquals(AutoState.CAPTURING, e.state)
        assertEquals(1, events.count { it.kind == AutoEvent.Kind.FIRE })
        // A mesma pessoa parada do outro lado não dispara de novo.
        e.captureDone(1000, ok = true, photos = 3)
        assertEquals(0, e.onFrame(3000, listOf(at(0.8f))))
    }

    @Test
    fun directionIsRespected() {
        val e = engine(AutoSettings(direction = Direction.FORWARD, cooldownMs = 0))
        e.arm(0, testMode = false)
        assertEquals("da direita para a esquerda é a volta", 0, walk(e, 0.8f, 0.2f, 0))
        assertEquals(1, events.count { it.kind == AutoEvent.Kind.WRONG_WAY })
        e.tracker.clear()
        assertTrue("da esquerda para a direita é a ida", walk(e, 0.2f, 0.8f, 10_000) > 0)
    }

    @Test
    fun smallFarAwayOrUnsurePeopleAreIgnored() {
        val e = engine(AutoSettings(minHeight = 0.3f, minConfidence = 0.6f, zone = Zone(0f, 0f, 1f, 0.8f), cooldownMs = 0))
        e.arm(0, testMode = false)
        assertEquals(0, walk(e, 0.2f, 0.8f, 0, h = 0.1f))
        e.tracker.clear()
        assertEquals(0, walk(e, 0.2f, 0.8f, 5000, conf = 0.3f))
        e.tracker.clear()
        assertEquals("abaixo da zona", 0, walk(e, 0.2f, 0.8f, 10_000, h = 0.3f, y = 0.85f))
        assertEquals(1, events.count { it.kind == AutoEvent.Kind.SMALL })
        assertEquals(1, events.count { it.kind == AutoEvent.Kind.LOW_CONFIDENCE })
        assertEquals(1, events.count { it.kind == AutoEvent.Kind.OUTSIDE })
    }

    @Test
    fun anotherAthleteInTheCooldownStillGetsABurst() {
        val e = engine(AutoSettings(cooldownMs = 2000, burst = 1))
        e.arm(0, testMode = false)
        assertEquals(1, walk(e, 0.2f, 0.8f, 0))
        e.captureDone(700, ok = true, photos = 1)
        e.tracker.clear()
        assertEquals("outro atleta 1 s depois: dispara mesmo na pausa", 1, walk(e, 0.2f, 0.8f, 1000))
        assertEquals(1, events.count { it.kind == AutoEvent.Kind.COOLDOWN })
        assertEquals(1, events.count { it.kind == AutoEvent.Kind.LATE_FIRE })
    }

    @Test
    fun whoLeftTheFrameDuringTheBurstIsDropped() {
        val e = engine(AutoSettings(cooldownMs = 0, burst = 1))
        e.arm(0, testMode = false)
        var shots = 0
        // O segundo cruza com a câmera ocupada e sai da imagem antes de ela ficar livre.
        for (i in 0..16) {
            val a = 0.2f + i * 0.05f
            shots += e.onFrame(i * 50L, listOf(at(a, y = 0.3f), at(a + 0.05f, y = 0.75f)))
        }
        e.captureDone(2000, ok = true, photos = 1)
        shots += e.onFrame(2050, emptyList())
        assertEquals(1, shots)
    }

    @Test
    fun limitsPerMinuteAndPerSession() {
        val e = engine(AutoSettings(cooldownMs = 0, burst = 2, maxPerMinute = 4, maxPerSession = 5))
        e.arm(0, testMode = false)
        var t = 0L
        fun pass(): Int {
            e.tracker.clear()
            val n = walk(e, 0.2f, 0.8f, t)
            e.captureDone(t + 900, ok = true, photos = n)
            t += 2000
            return n
        }
        assertEquals(2, pass())
        assertEquals(2, pass())
        assertEquals("4 fotos no minuto", 0, pass())
        assertEquals(1, events.count { it.kind == AutoEvent.Kind.LIMIT_MINUTE })
        t = 70_000
        assertEquals("passou o minuto; só falta 1 para o limite da sessão", 1, pass())
        assertEquals(0, pass())
        assertEquals(1, events.count { it.kind == AutoEvent.Kind.LIMIT_SESSION })
        assertEquals(5, e.sessionShots)
    }

    @Test
    fun testModeCountsButDoesNotShoot() {
        val e = engine()
        e.arm(0, testMode = true)
        assertEquals(AutoState.TEST, e.state)
        assertEquals(0, walk(e, 0.2f, 0.8f, 0))
        assertEquals(1, events.count { it.kind == AutoEvent.Kind.TEST_FIRE })
        assertEquals(0, e.sessionShots)
    }

    @Test
    fun threeCaptureErrorsStop() {
        val e = engine(AutoSettings(cooldownMs = 0, burst = 1))
        e.arm(0, testMode = false)
        repeat(3) { i ->
            e.tracker.clear()
            assertEquals(1, walk(e, 0.2f, 0.8f, i * 5000L))
            e.captureDone(i * 5000L + 900, ok = false, photos = 0)
        }
        assertEquals(AutoState.STOPPED, e.state)
        assertNotNull(e.stopReason)
        e.tracker.clear()
        assertEquals("parado não dispara", 0, walk(e, 0.2f, 0.8f, 60_000))
        e.arm(70_000, testMode = false)
        assertEquals(AutoState.ARMED, e.state)
    }

    @Test
    fun horizontalLineForwardIsUpwards() {
        val e = engine(AutoSettings(line = Line(0f, 0.5f, 1f, 0.5f), direction = Direction.FORWARD, cooldownMs = 0, minHeight = 0f))
        e.arm(0, testMode = false)
        var shots = 0
        for (i in 0..10) shots += e.onFrame(i * 50L, listOf(Box(0.45f, 0.8f - i * 0.06f - 0.1f, 0.55f, 0.8f - i * 0.06f + 0.1f, 0.9f)))
        assertTrue("subindo cruza a linha deitada na ida", shots > 0)
    }

    @Test
    fun twoAthletesAreTrackedSeparately() {
        val e = engine(AutoSettings(cooldownMs = 0, burst = 1))
        e.arm(0, testMode = false)
        var shots = 0
        for (i in 0..12) {
            val a = 0.2f + i * 0.05f
            val b = 0.8f - i * 0.05f
            shots += e.onFrame(i * 50L, listOf(at(a, y = 0.3f), at(b, y = 0.75f)))
            if (shots > 0) e.captureDone(i * 50L, ok = true, photos = 1)
        }
        assertEquals(2, events.count { it.kind == AutoEvent.Kind.CROSS })
    }

    @Test
    fun safetyStopsOnHeatBatteryStorageAndQueue() {
        fun r(battery: Int = 80, charging: Boolean = false, temp: Float = 30f, thermal: Int = 0, free: Long = 10L shl 30, queue: Int = 0) =
            AutoSafety.check(AutoSafety.Reading(battery, charging, temp, thermal, free, queue))
        assertNull(r().stop)
        assertTrue(r().warnings.isEmpty())
        assertNotNull(r(thermal = 3).stop)
        assertNotNull(r(temp = 46f).stop)
        assertNotNull(r(battery = 9).stop)
        assertNull("carregando não para pela bateria", r(battery = 9, charging = true).stop)
        assertNotNull(r(free = 100L shl 20).stop)
        assertNotNull(r(queue = 400).stop)
        assertFalse(r(battery = 18).warnings.isEmpty())
        assertFalse(r(thermal = 2).warnings.isEmpty())
    }

    @Test
    fun shutterPriorityRaisesIsoUntilTheLimit() {
        val target = ExposureLoop.target(0f)
        var iso = 400
        repeat(20) { iso = ExposureLoop.next(iso, 40f * iso / 400, target, 50, 3200) }
        assertTrue("escuro: subiu o ISO", iso > 800)
        assertTrue(iso <= 3200)
        assertEquals(3200, ExposureLoop.next(3200, 10f, target, 50, 3200))
        assertTrue(ExposureLoop.tooDark(3200, 10f, target, 3200))
        assertEquals("brilho certo: não mexe", 400, ExposureLoop.next(400, target, target, 50, 3200))
    }

    @Test
    fun motionDetectorFindsAMovingBlock() {
        val w = 320
        val h = 240
        val d = MotionDetector()
        fun frame(x0: Int): ByteArray = ByteArray(w * h) { i ->
            val x = i % w
            val y = i / w
            if (x in x0 until x0 + 30 && y in 60 until 200) 220.toByte() else 40.toByte()
        }
        assertTrue("primeiro quadro só aprende o fundo", d.detect(ByteArray(w * h) { 40 }, w, h).isEmpty())
        val boxes = d.detect(frame(100), w, h)
        assertEquals(1, boxes.size)
        val b = boxes[0]
        assertTrue(b.left in 0.28f..0.34f)
        assertTrue(b.height in 0.5f..0.65f)
        // Girada 90° (celular em pé): o que estava em cima vai para a direita.
        val r = MotionDetector.rotate(Box(0.1f, 0.0f, 0.2f, 0.3f, 1f), 90)
        assertEquals(0.7f, r.left, 1e-4f)
        assertEquals(0.1f, r.top, 1e-4f)
    }

    @Test
    fun reportCountsUsefulBursts() {
        val e = engine(AutoSettings(cooldownMs = 0, burst = 3))
        val report = AutoReport()
        val eng = AutoEngine(AutoSettings(cooldownMs = 0, burst = 3)) { report.add(it) }
        eng.arm(0, testMode = false)
        assertEquals(3, walk(eng, 0.2f, 0.8f, 0))
        report.shots += AutoReport.Shot(1, blurry = false, duplicate = false)
        report.shots += AutoReport.Shot(1, blurry = false, duplicate = true)
        report.shots += AutoReport.Shot(1, blurry = true, duplicate = false)
        report.manualCount = 1
        val text = report.text(60_000, listOf("teste"))
        assertTrue(text, text.contains("Cruzamentos válidos: 1"))
        assertTrue(text, text.contains("Fotos aproveitáveis: 1 de 3"))
        assertTrue(text, text.contains("Cruzamentos reais com foto nítida: 100%"))
        assertEquals(AutoState.DISARMED, e.state)
    }
}
