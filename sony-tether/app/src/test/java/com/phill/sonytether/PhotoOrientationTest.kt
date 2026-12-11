package com.phill.sonytether

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhotoOrientationTest {
    @Test
    fun verticalStandsUpHorizontalLiesDownSquareStays() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, PhotoOrientation.forSize(2000, 3000))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, PhotoOrientation.forSize(3000, 2000))
        assertNull(PhotoOrientation.forSize(2000, 2050))
        assertNull(PhotoOrientation.forSize(0, 0))
    }
}
