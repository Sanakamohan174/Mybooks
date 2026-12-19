package com.bookshelf.videoplayer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class GestureMathTest {
    @Test
    fun seekRangeScalesWithLength() {
        assertEquals(60_000L, GestureMath.msPerScreenWidth(2 * 60_000L))   // short clip: 1 minute per width
        assertEquals(120_000L, GestureMath.msPerScreenWidth(10 * 60_000L))  // 10 minutes: 2 minutes
        assertEquals(300_000L, GestureMath.msPerScreenWidth(2 * 3600_000L)) // a movie: capped at 5 minutes
        assertEquals(60_000L, GestureMath.msPerScreenWidth(0))
    }

    @Test
    fun seekTargetStaysInsideTheVideo() {
        val len = 10 * 60_000L
        assertEquals(60_000L + 60_000L, GestureMath.seekTarget(60_000L, len, 0.5f))
        assertEquals(0L, GestureMath.seekTarget(10_000L, len, -1f))
        assertEquals(len - 500, GestureMath.seekTarget(len - 1_000, len, 1f))
    }

    @Test
    fun volumeAndBoost() {
        assertEquals(1f, GestureMath.volume(0.9f, 0.5f, 1f), 0f)
        assertEquals(1.4f, GestureMath.volume(0.9f, 0.5f, 2f), 1e-5f)
        assertEquals(0f, GestureMath.volume(0.1f, -0.5f, 2f), 0f)
        assertEquals(15, GestureMath.systemVolumeIndex(1.7f, 15))
        assertEquals(8, GestureMath.systemVolumeIndex(0.5f, 15))
        assertEquals(100, GestureMath.vlcVolume(0.4f))
        assertEquals(150, GestureMath.vlcVolume(1.5f))
        assertEquals(200, GestureMath.vlcVolume(2.5f))
        assertEquals("Boost 150%", GestureMath.volumeLabel(1.5f, 15))
        assertEquals("Volume 15", GestureMath.volumeLabel(1f, 15))
    }

    @Test
    fun brightnessNeverGoesFullyBlack() {
        assertEquals(0.01f, GestureMath.brightness(0.2f, -1f), 0f)
        assertEquals(1f, GestureMath.brightness(0.8f, 0.5f), 0f)
    }

    @Test
    fun zoomAndPanLimits() {
        assertEquals(5f, GestureMath.zoom(4f, 2f), 0f)
        assertEquals(0.5f, GestureMath.zoom(0.6f, 0.5f), 0f)
        assertEquals(0f to 0f, GestureMath.clampPan(100f, 100f, 1f, 1000f, 500f))
        assertEquals(500f to -250f, GestureMath.clampPan(900f, -900f, 2f, 1000f, 500f))
        assertEquals(1f, GestureMath.snapZoom(1.04f), 0f)
        assertEquals(1.2f, GestureMath.snapZoom(1.2f), 0f)
    }

    @Test
    fun tapZones() {
        assertEquals(-1, GestureMath.tapZone(0.1f))
        assertEquals(0, GestureMath.tapZone(0.5f))
        assertEquals(1, GestureMath.tapZone(0.9f))
    }

    @Test
    fun timeLabels() {
        assertEquals("0:00", TimeFormat.clock(0))
        assertEquals("1:05", TimeFormat.clock(65_000))
        assertEquals("1:02:05", TimeFormat.clock(3_725_000))
        assertEquals("+0:35", TimeFormat.signed(35_000))
        assertEquals("-1:00", TimeFormat.signed(-60_000))
    }

    @Test
    fun pictureInPictureShape() {
        assertEquals(1920 to 1080, PipMath.aspect(1920, 1080))
        assertEquals(239 to 100, PipMath.aspect(3000, 1000))
        assertEquals(100 to 239, PipMath.aspect(500, 2000))
        assertEquals(16 to 9, PipMath.aspect(0, 0))
        assertEquals(853, PipMath.displayWidth(720, 32, 27))
        assertEquals(720, PipMath.displayWidth(720, 1, 1))
    }
}
