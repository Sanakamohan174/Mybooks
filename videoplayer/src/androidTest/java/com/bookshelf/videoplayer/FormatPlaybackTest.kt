package com.bookshelf.videoplayer

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.UiDevice
import com.bookshelf.videoplayer.data.AppSettings
import com.bookshelf.videoplayer.data.LeaveMode
import com.bookshelf.videoplayer.data.ResumeStore
import com.bookshelf.videoplayer.player.PlayerEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Plays one short sample of each container and codec family through the real player screen and
 * checks that time moves, the picture has a size and VLC reports no error. Screenshots go to CI.
 */
@RunWith(AndroidJUnit4::class)
class FormatPlaybackTest {
    private val samples = listOf(
        "sample_h264_ac3_aac_sub.mkv", // Matroska, H.264, AC-3 + AAC audio, embedded subtitles
        "sample_hevc_aac.mp4",         // MP4, HEVC (H.265)
        "sample_vp9_opus.webm",        // WebM, VP9, Opus
        "sample_mpeg4_mp3.avi",        // AVI, MPEG-4 Part 2 (DivX/Xvid style), MP3
        "sample_wmv2_wma.wmv",         // Windows Media (WMV2 + WMA2)
        "sample_flv1_mp3.flv",         // Flash video
        "sample_mpeg2_mp2.ts",         // MPEG-TS, MPEG-2 video, MP2 audio
    )

    companion object {
        private var warmedUp = false
    }

    @Before
    fun setUp() {
        if (!warmedUp) {
            // The emulator's sound system can take a while to wake up for the very first video.
            warmedUp = true
            open("long_h264.mp4")
            runCatching { TestSupport.waitFor(40_000, "warm-up") { it.timeMs >= 800 } }
            UiDevice.getInstance(TestSupport.instrumentation).pressBack()
            Thread.sleep(1500)
        }
        ResumeStore.clearHistory()
        AppSettings.leaveMode = LeaveMode.PAUSE
        AppSettings.hardwareDecoding = true
    }

    @After
    fun tearDown() {
        UiDevice.getInstance(TestSupport.instrumentation).pressBack()
        Thread.sleep(800)
    }

    private fun open(name: String) {
        val file = TestSupport.sample(name)
        TestSupport.app.startActivity(
            Intent(TestSupport.app, PlayerActivity::class.java)
                .setData(Uri.fromFile(file))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    @Test
    fun everySamplePlays() {
        val failures = ArrayList<String>()
        for (name in samples) {
            open(name)
            try {
                val s = TestSupport.waitFor(25_000, "$name to play") {
                    it.item?.title == name && (it.error != null || (it.timeMs >= 1_500 && it.hasVideo) || it.ended)
                }
                assertNull("$name: ${s.error}", s.error)
                assertTrue("$name: no picture (${s.videoWidth}x${s.videoHeight}, outputs ${s.voutCount})", s.hasVideo)
                android.util.Log.i("CineTest", "PLAYED $name ${s.videoWidth}x${s.videoHeight} vout=${s.voutCount} t=${s.timeMs} hw=${s.hwDecoding}")
                TestSupport.instrumentation.runOnMainSync { PlayerEngine.pause() }
                TestSupport.screenshot("format_" + name.substringBefore('.'))
            } catch (e: Throwable) {
                android.util.Log.e("CineTest", "FAILED $name: ${e.message}")
                TestSupport.screenshot("format_FAILED_" + name.substringBefore('.'))
                failures += "$name: ${e.message}"
            }
        }
        assertEquals("Formats that failed: $failures", emptyList<String>(), failures)
    }

    @Test
    fun tracksAndExternalSubtitles() {
        open("sample_h264_ac3_aac_sub.mkv")
        TestSupport.waitFor(40_000, "mkv to play") { it.item?.title == "sample_h264_ac3_aac_sub.mkv" && it.timeMs >= 1_000 && it.hasVideo }
        var audio = 0
        var subs = 0
        TestSupport.instrumentation.runOnMainSync {
            audio = PlayerEngine.audioTracks().count { it.id >= 0 }
            subs = PlayerEngine.subtitleTracks().count { it.id >= 0 }
        }
        android.util.Log.i("CineTest", "TRACKS audio=$audio subs=$subs")
        assertEquals("two audio tracks (AC-3 and AAC)", 2, audio)
        assertTrue("embedded subtitle track", subs >= 1)

        // Switch to the second audio track.
        TestSupport.instrumentation.runOnMainSync {
            val second = PlayerEngine.audioTracks().filter { it.id >= 0 }[1]
            PlayerEngine.selectAudioTrack(second.id)
        }
        Thread.sleep(500)
        var current = -1
        var second = -2
        TestSupport.instrumentation.runOnMainSync {
            current = PlayerEngine.currentAudioTrack()
            second = PlayerEngine.audioTracks().filter { it.id >= 0 }[1].id
        }
        assertEquals(second, current)

        // Load an external .srt file.
        val srt = TestSupport.sample("external.srt")
        var added = false
        TestSupport.instrumentation.runOnMainSync { added = PlayerEngine.addSubtitleFile(srt) }
        assertTrue(added)
        TestSupport.waitUntil(5_000, "external subtitle track") {
            var n = 0
            TestSupport.instrumentation.runOnMainSync { n = PlayerEngine.subtitleTracks().count { it.id >= 0 } }
            n > subs
        }
    }

    @Test
    fun softwareDecoderAlsoPlays() {
        AppSettings.hardwareDecoding = false
        open("sample_hevc_aac.mp4")
        val s = TestSupport.waitFor(40_000, "software decoding") {
            it.item?.title == "sample_hevc_aac.mp4" && (it.error != null || (it.timeMs >= 1_500 && it.hasVideo))
        }
        assertNull(s.error)
        assertTrue("decoder should be software", !s.hwDecoding)
    }
}
