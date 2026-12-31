package com.phill.sonytether

import android.net.Uri
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LiveUploadTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun copiesSurviveSavingAndOldFotopFolderIsMigrated() {
        val s = ShootSession("1", "Benza", "Benza", 0L)
        s.photos += SessionPhoto(1, "Benza_0001.jpg").apply {
            uploads["fotop"] = LiveCopy(Uri.parse("content://media/1"), "look-a", 0)
            uploads["banlek"] = LiveCopy(Uri.parse("content://media/2"), "look-b", 3)
        }
        val back = ShootSession.fromJson(JSONObject(s.toJson().toString())).photos.single()
        assertEquals("content://media/2", back.uploads["banlek"]!!.uri.toString())
        assertEquals(3, back.uploads["banlek"]!!.round)
        assertEquals("look-a", back.uploads["fotop"]!!.with)

        // Sessão salva pela 0.10.0: a cópia da Fotop ficava na pasta da sessão ("sale").
        val old = JSONObject(s.toJson().toString())
        old.getJSONArray("photos").getJSONObject(0).remove("uploads")
        old.getJSONArray("photos").getJSONObject(0).put("sale", "content://media/9").put("saleWith", "x")
        val migrated = ShootSession.fromJson(old).photos.single()
        assertEquals(-1, migrated.uploads["fotop"]!!.round) // não está na pasta ao vivo, mas é apagada com a foto
        assertNull(LiveSettings(context, LiveTarget.FOTOP).copy(migrated))
    }

    @Test
    fun eachPlatformHasItsOwnRulesAndEmptyingStartsANewRound() {
        val fotop = LiveSettings(context, LiveTarget.FOTOP)
        val banlek = LiveSettings(context, LiveTarget.BANLEK)
        banlek.mode = 1
        val photo = SessionPhoto(1, "a.jpg")
        assertTrue(fotop.wants(photo))
        assertFalse(banlek.wants(photo)) // Banlek só com favoritas
        photo.favorite = true
        assertTrue(banlek.wants(photo))
        photo.issues = PhotoCheck.BLURRY
        assertFalse(banlek.wants(photo)) // tremida fica de fora

        photo.uploads["banlek"] = LiveCopy(Uri.parse("content://media/1"), "x", banlek.round)
        assertNotNull(banlek.copy(photo))
        banlek.round = banlek.round + 1 // pasta esvaziada para o próximo evento
        assertNull(banlek.copy(photo))
        assertEquals("Banlek ao vivo", LiveTarget.BANLEK.folder)
    }
}
