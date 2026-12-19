package com.bookshelf.videoplayer

import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.bookshelf.videoplayer.data.AppSettings
import com.bookshelf.videoplayer.data.LeaveMode
import com.bookshelf.videoplayer.data.ResumeStore
import com.bookshelf.videoplayer.player.PlaybackService
import com.bookshelf.videoplayer.player.PlayerEngine
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Drives the player with real touch events: double tap, swipes, lock, picture-in-picture, background audio. */
@RunWith(AndroidJUnit4::class)
class PlayerGestureTest {
    private val device: UiDevice get() = UiDevice.getInstance(TestSupport.instrumentation)
    private val w get() = device.displayWidth.toFloat()
    private val h get() = device.displayHeight.toFloat()

    @Before
    fun setUp() {
        ResumeStore.clearHistory()
        AppSettings.leaveMode = LeaveMode.PAUSE
        AppSettings.doubleTapSeconds = 10
        AppSettings.hardwareDecoding = true
        val file = TestSupport.sample("long_h264.mp4")
        TestSupport.app.startActivity(
            Intent(TestSupport.app, PlayerActivity::class.java).setData(Uri.fromFile(file)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        TestSupport.waitFor(25_000, "long video to play") { it.timeMs >= 1_000 && it.hasVideo }
        Thread.sleep(4200) // let the screen settle after turning to landscape, and the controls hide
        TestSupport.dismissSystemDialogs()
    }

    @After
    fun tearDown() {
        TestSupport.instrumentation.runOnMainSync { PlayerEngine.stop() }
        TestSupport.activity<PlayerActivity>()?.let { a -> TestSupport.instrumentation.runOnMainSync { a.finish() } }
        PlaybackService.stop(TestSupport.app)
        Thread.sleep(800)
    }

    private fun now() = PlayerEngine.currentTimeSafe()

    @Test
    fun doubleTapRightJumpsForwardAndLeftJumpsBack() {
        val before = now()
        TestSupport.doubleTap(w * 0.85f, h * 0.5f)
        Thread.sleep(700)
        val after = now()
        if (after - before !in 8_000..14_000) TestSupport.screenshot("FAILED_double_tap")
        assertTrue("double tap right should jump about 10 s: $before -> $after", after - before in 8_000..14_000)
        TestSupport.screenshot("gesture_double_tap")
        Thread.sleep(900)
        val before2 = now()
        TestSupport.doubleTap(w * 0.15f, h * 0.5f)
        Thread.sleep(700)
        val after2 = now()
        assertTrue("double tap left should jump back about 10 s: $before2 -> $after2", before2 - after2 in 7_000..13_000)
    }

    @Test
    fun horizontalSwipeSeeks() {
        val before = now()
        TestSupport.swipe(w * 0.25f, h * 0.5f, w * 0.75f, h * 0.5f, 25)
        Thread.sleep(1200)
        val after = now()
        // A 60 s video: one screen width = 60 s, so half a width is about 30 s.
        assertTrue("swipe right should seek forward ~30 s: $before -> $after (${PlayerEngine.state.value})", after - before in 20_000..40_000)
    }

    @Test
    fun verticalSwipeOnRightChangesVolume() {
        val am = TestSupport.app.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, max / 3, 0)
        TestSupport.swipe(w * 0.8f, h * 0.75f, w * 0.8f, h * 0.35f, 25)
        Thread.sleep(300)
        TestSupport.screenshot("gesture_volume")
        val v = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        assertTrue("volume should go up from ${max / 3}: now $v", v > max / 3)
    }

    @Test
    fun verticalSwipeOnLeftChangesBrightness() {
        val a = TestSupport.activity<PlayerActivity>()
        assertNotNull(a)
        var b1 = 0f
        TestSupport.instrumentation.runOnMainSync { b1 = a!!.window.attributes.screenBrightness }
        TestSupport.swipe(w * 0.2f, h * 0.35f, w * 0.2f, h * 0.75f, 25)
        Thread.sleep(300)
        TestSupport.screenshot("gesture_brightness")
        var b2 = 0f
        TestSupport.instrumentation.runOnMainSync { b2 = a!!.window.attributes.screenBrightness }
        assertTrue("swipe down on the left should dim: $b1 -> $b2", b2 in 0f..0.99f && (b1 < 0f || b2 < b1))
    }

    @Test
    fun tapShowsControlsAndLockBlocksGestures() {
        TestSupport.tap(w * 0.5f, h * 0.5f)
        val lock = device.wait(Until.findObject(By.desc("Lock screen")), 3_000)
        if (lock == null) TestSupport.screenshot("FAILED_tap_controls")
        assertNotNull("a tap shows the controls", lock)
        TestSupport.screenshot("player_controls")
        lock.click()
        Thread.sleep(600)
        val before = now()
        TestSupport.swipe(w * 0.25f, h * 0.5f, w * 0.75f, h * 0.5f, 25)
        Thread.sleep(800)
        val after = now()
        assertTrue("locked screen must not seek: $before -> $after", abs(after - before) < 5_000)
        assertFalse("controls stay hidden while locked", device.hasObject(By.desc("Lock screen")))
        TestSupport.tap(w * 0.5f, h * 0.5f)
        val unlock = device.wait(Until.findObject(By.desc("Unlock screen")), 3_000)
        assertNotNull("tapping a locked screen shows the unlock button", unlock)
        TestSupport.screenshot("player_locked")
        unlock.click()
    }

    @Test
    fun homeButtonGoesToPictureInPicture() {
        AppSettings.leaveMode = LeaveMode.PIP
        TestSupport.instrumentation.runOnMainSync { PlayerEngine.play() }
        Thread.sleep(500)
        device.pressHome()
        Thread.sleep(1500)
        TestSupport.screenshot("pip_after_home")
        TestSupport.waitUntil(6_000, "picture-in-picture") {
            val a = TestSupport.activity<PlayerActivity>()
            var pip = false
            if (a != null) TestSupport.instrumentation.runOnMainSync { pip = a.isInPictureInPictureMode }
            pip
        }
        Thread.sleep(1000)
        TestSupport.screenshot("pip_window")
        assertTrue("keeps playing in the small window", PlayerEngine.isPlaying)
    }

    @Test
    fun backgroundAudioKeepsPlaying() {
        AppSettings.leaveMode = LeaveMode.BACKGROUND
        TestSupport.instrumentation.runOnMainSync { PlayerEngine.play() }
        Thread.sleep(500)
        device.pressHome()
        TestSupport.waitUntil(6_000, "background service") { PlaybackService.running }
        val t1 = now()
        Thread.sleep(2500)
        val t2 = now()
        assertTrue("sound keeps playing in the background: $t1 -> $t2", t2 - t1 >= 1_500)
        device.openNotification()
        Thread.sleep(1200)
        TestSupport.screenshot("background_notification")
        device.pressBack()
    }
}
