package com.phill.sonytether

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTargetTest {
    @Test
    fun driveGetsOneSubfolderPerSession() {
        assertEquals("Google Drive/Benza no P10 2026-12-06", LiveTarget.DRIVE.folderFor("Benza no P10 2026-12-06"))
        assertEquals("Imagens › Revela › Google Drive", LiveTarget.DRIVE.path)
        assertTrue(LiveTarget.DRIVE.canSendLarge)
    }

    @Test
    fun platformsKeepTheirFixedFolder() {
        assertEquals("Fotop ao vivo", LiveTarget.FOTOP.folderFor("qualquer sessão"))
        assertEquals("Banlek ao vivo", LiveTarget.BANLEK.folderFor("qualquer sessão"))
        assertFalse(LiveTarget.FOTOP.canSendLarge)
    }
}
