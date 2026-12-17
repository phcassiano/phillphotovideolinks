package com.phill.sonytether

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveTargetTest {
    @Test
    fun driveGetsOneSubfolderPerSession() {
        assertEquals("/DCIM/revela/drive/Benza no P10 2026-12-06", LiveTarget.DRIVE.folderFor("Benza no P10 2026-12-06"))
        assertEquals("DCIM › revela › drive", LiveTarget.DRIVE.path)
        assertTrue(LiveTarget.DRIVE.canSendLarge)
    }

    @Test
    fun platformsKeepTheirFixedFolder() {
        assertEquals("Fotop ao vivo", LiveTarget.FOTOP.folderFor("qualquer sessão"))
        assertEquals("Banlek ao vivo", LiveTarget.BANLEK.folderFor("qualquer sessão"))
        assertFalse(LiveTarget.FOTOP.canSendLarge)
    }

    @Test
    fun drivePathStartsAtInternalStorage() {
        assertEquals("DCIM/revela/drive/Sessão", PhotoStore.relativePath("/DCIM/revela/drive/Sessão"))
        assertEquals("Pictures/Revela/Fotop ao vivo", PhotoStore.relativePath("Fotop ao vivo"))
    }

    @Test
    fun driveStartsOnOnlyWithDriveSyncInstalled() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        assertFalse("sem o DriveSync, não grava nada à toa", LiveSettings(context, LiveTarget.DRIVE).auto)
        val component = android.content.ComponentName("com.ttxapps.drivesync", "com.ttxapps.drivesync.MainActivity")
        val pm = org.robolectric.Shadows.shadowOf(context.packageManager)
        pm.addActivityIfNotPresent(component)
        pm.addIntentFilterForActivity(component, android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply { addCategory(android.content.Intent.CATEGORY_LAUNCHER) })
        val drive = LiveSettings(context, LiveTarget.DRIVE)
        assertTrue("com o DriveSync, toda foto nova vai para o Drive", drive.auto)
        assertFalse("inclusive as separadas pela seleção", drive.skipRejected)
        assertFalse(LiveSettings(context, LiveTarget.FOTOP).auto)
        drive.auto = false
        assertFalse("a escolha do fotógrafo vale", LiveSettings(context, LiveTarget.DRIVE).auto)
    }
}
