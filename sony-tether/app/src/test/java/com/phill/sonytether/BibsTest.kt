package com.phill.sonytether

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BibsTest {
    private fun c(text: String, h: Float) = Bibs.Candidate(text, h)

    @Test
    fun keepsTheBigNumberAndDropsSmallText() {
        val read = Bibs.pick(listOf(c("1234", 0.08f), c("UNIMED", 0.05f), c("10", 0.01f), c("2026", 0.015f)))
        assertEquals(listOf("1234"), read)
    }

    @Test
    fun twoRunnersSideBySide() {
        assertEquals(listOf("1234", "567"), Bibs.pick(listOf(c("567", 0.06f), c("1234", 0.08f), c("1234", 0.07f))))
    }

    @Test
    fun fixesCommonMisreadsAndRejectsWords() {
        assertEquals("102", Bibs.clean("1O2"))
        assertEquals("123", Bibs.clean("0123"))
        assertNull(Bibs.clean("10km"))
        assertNull(Bibs.clean("RUN"))
        assertNull(Bibs.clean("1234567"))
    }

    @Test
    fun aLonelyDigitNeedsToBeBig() {
        assertTrue(Bibs.pick(listOf(c("7", 0.03f))).isEmpty())
        assertEquals(listOf("7"), Bibs.pick(listOf(c("7", 0.09f))))
    }

    @Test
    fun searchAndFileName() {
        assertTrue(Bibs.matches(listOf("123"), "0123"))
        assertFalse(Bibs.matches(listOf("1234"), "123"))
        assertFalse(Bibs.matches(listOf("1234"), ""))
        assertEquals("1234-567_Prova_0001.jpg", Bibs.fileName(listOf("1234", "567"), "Prova_0001.jpg"))
        assertEquals("Prova_0001.jpg", Bibs.fileName(emptyList(), "Prova_0001.jpg"))
    }
}
