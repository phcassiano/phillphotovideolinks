package com.phill.sonytether

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class FotopExportTest {

    @Test
    fun namesAreUniqueAndWithoutAccentsOrSpaces() {
        val created = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 7, 21, 0) }.timeInMillis
        val name = FotopExport.fileName("Benza no P10 — Área VIP!", created, 23)
        assertEquals("Benza_no_P10_Area_VIP_20261207_0023.jpg", name)
        assertTrue(Regex("[A-Za-z0-9_]+\\.jpg").matches(name))
        assertEquals("cao_20261207_0001.jpg", FotopExport.fileName("ção!!", created, 1))
    }

    @Test
    fun sizeFollowsFotopRules() {
        assertEquals(3000 to 2000, FotopExport.targetSize(3976, 2651).let { (w, h) -> w to (h / 10 * 10) })
        assertEquals(2000 to 3000, FotopExport.targetSize(2651, 3976).let { (w, h) -> (w / 10 * 10) to h })
        assertEquals(2800 to 1867, FotopExport.targetSize(2800, 1867)) // já dentro: fica como está
        assertEquals(2400, FotopExport.targetSize(1600, 1200).first) // muito recortada: sobe até o mínimo
    }
}
