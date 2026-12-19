package com.bookshelf.videoplayer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultLogicTest {
    @Test
    fun pinHashVerifies() {
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash("2580", salt, 1000)
        assertTrue(PinHasher.verify("2580", salt, hash, 1000))
        assertFalse(PinHasher.verify("2581", salt, hash, 1000))
        assertFalse(PinHasher.verify("", salt, hash, 1000))
        assertNotEquals(hash, PinHasher.hash("2580", PinHasher.newSalt(), 1000))
        assertFalse(hash.contains("2580"))
    }

    @Test
    fun pinRules() {
        assertTrue(PinHasher.isValidPin("1234"))
        assertTrue(PinHasher.isValidPin("12345678"))
        assertFalse(PinHasher.isValidPin("123"))
        assertFalse(PinHasher.isValidPin("123456789"))
        assertFalse(PinHasher.isValidPin("12a4"))
    }

    @Test
    fun indexRoundTrip() {
        val e = listOf(
            PrivateEntry("trip.mp4", "trip.mp4", "DCIM/Camera/", 123, 4000, 1920, 1080, 99),
            PrivateEntry("a (2).mkv", "a.mkv", null, 5, 0, 0, 0, 1),
        )
        assertEquals(e, PrivateIndex.fromJson(PrivateIndex.toJson(e)))
        assertEquals(emptyList<PrivateEntry>(), PrivateIndex.fromJson("not json"))
        assertEquals(emptyList<PrivateEntry>(), PrivateIndex.fromJson(null))
    }

    @Test
    fun uniqueNamesKeepExtension() {
        assertEquals("a.mp4", PrivateIndex.uniqueStoredName("a.mp4", emptySet()))
        assertEquals("a (2).mp4", PrivateIndex.uniqueStoredName("a.mp4", setOf("a.mp4")))
        assertEquals("a (3).mp4", PrivateIndex.uniqueStoredName("a.mp4", setOf("a.mp4", "a (2).mp4")))
        assertEquals("x_y.mp4", PrivateIndex.uniqueStoredName("x/y.mp4", emptySet()))
        assertEquals("video", PrivateIndex.uniqueStoredName("   ", emptySet()))
    }

    @Test
    fun restoreFolderFollowsAndroidRules() {
        assertEquals("DCIM/Camera/", PrivateIndex.restoreFolder("DCIM/Camera/"))
        assertEquals("Movies/Shows/", PrivateIndex.restoreFolder("Movies/Shows"))
        assertEquals(PrivateIndex.DEFAULT_RESTORE, PrivateIndex.restoreFolder("Download/"))
        assertEquals(PrivateIndex.DEFAULT_RESTORE, PrivateIndex.restoreFolder("WhatsApp/Media/"))
        assertEquals(PrivateIndex.DEFAULT_RESTORE, PrivateIndex.restoreFolder(null))
    }

    @Test
    fun resumeEntryRoundTripAndPrivacy() {
        val e = ResumeEntry(65_000, 600_000, 7, "My movie.mkv", "content://media/1", "/s/My movie.mkv", false)
        assertEquals(e, ResumeEntry.decode(e.encode()))
        val p = ResumeEntry(65_000, 600_000, 7, "Secret.mp4", "file:///data/x", "/data/x", true)
        val decoded = ResumeEntry.decode(p.encode())!!
        assertEquals(65_000L, decoded.positionMs)
        assertTrue(decoded.isPrivate)
        assertEquals("", decoded.title)
        assertNull(decoded.path)
        assertFalse(p.encode().contains("Secret"))
        assertNull(ResumeEntry.decode("garbage"))
    }

    @Test
    fun resumePositions() {
        assertEquals(-1L, ResumeEntry.positionToSave(10_000, 600_000, ended = true))
        assertEquals(-1L, ResumeEntry.positionToSave(595_000, 600_000, ended = false))
        assertEquals(0L, ResumeEntry.positionToSave(3_000, 600_000, ended = false))
        assertEquals(120_000L, ResumeEntry.positionToSave(120_000, 600_000, ended = false))
        assertEquals(0L, ResumeEntry.startPosition(null))
        assertEquals(0L, ResumeEntry.startPosition(ResumeEntry(-1, 1, 1, "", "", null, false)))
        assertEquals(90_000L, ResumeEntry.startPosition(ResumeEntry(90_000, 600_000, 1, "", "", null, false)))
        assertEquals(1f, ResumeEntry(-1, 100, 1, "", "", null, false).progress, 0f)
        assertEquals(0.5f, ResumeEntry(50, 100, 1, "", "", null, false).progress, 0f)
    }
}
