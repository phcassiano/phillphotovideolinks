package com.phill.sonytether

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertsTest {
    private val gb = 1024L * 1024 * 1024
    private val mb = 1024L * 1024

    @Test
    fun storageWarnsBelowTwoGigabytesAndEstimatesPhotos() {
        assertNull(Alerts.storage(5 * gb, 25 * mb))
        val low = Alerts.storage(gb + gb / 2, 25 * mb)!!
        assertEquals("storage", low.key)
        assertTrue(low.detail, low.detail.contains("1,5 GB") && low.detail.contains("61 fotos"))
        assertEquals("storage-critical", Alerts.storage(300 * mb, 25 * mb)!!.key)
    }

    @Test
    fun batteryWarnsAtTwentyPercentUnlessCharging() {
        assertNull(Alerts.cameraBattery(null)) // câmera que não informa
        assertNull(Alerts.cameraBattery(21))
        assertEquals("Bateria da câmera: 20%", Alerts.cameraBattery(20)!!.short)
        assertNotNull(Alerts.tabletBattery(15, charging = false))
        assertNull(Alerts.tabletBattery(15, charging = true))
    }

    @Test
    fun internetOnlyMattersWhenUploading() {
        assertNull(Alerts.internet(online = false, uploading = emptyList()))
        assertNull(Alerts.internet(online = true, uploading = listOf("Fotop")))
        assertTrue(Alerts.internet(online = false, uploading = listOf("Fotop", "Banlek"))!!.detail.contains("Fotop e Banlek"))
    }
}
