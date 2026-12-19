package com.bookshelf.videoplayer

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.provider.MediaStore
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.bookshelf.videoplayer.player.PlayerEngine
import com.bookshelf.videoplayer.player.PlayerState
import java.io.File

/** Helpers shared by the device tests. */
object TestSupport {
    val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    val app: Context get() = instrumentation.targetContext

    /** Copies a sample video from the test APK into the app's cache. */
    fun sample(name: String): File {
        val out = File(app.cacheDir, "samples/$name")
        out.parentFile?.mkdirs()
        instrumentation.context.assets.open(name).use { inp -> out.outputStream().use { inp.copyTo(it) } }
        return out
    }

    fun waitFor(timeoutMs: Long, what: String, check: (PlayerState) -> Boolean): PlayerState {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            val s = PlayerEngine.state.value
            if (check(s)) return s
            Thread.sleep(100)
        }
        throw AssertionError("Timed out waiting for $what. Last state: ${PlayerEngine.state.value}")
    }

    fun waitUntil(timeoutMs: Long, what: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (check()) return
            Thread.sleep(100)
        }
        throw AssertionError("Timed out waiting for $what")
    }

    inline fun <reified T : Activity> activity(): T? {
        var found: T? = null
        instrumentation.runOnMainSync {
            for (stage in listOf(Stage.RESUMED, Stage.PAUSED, Stage.STARTED, Stage.STOPPED, Stage.CREATED)) {
                val a = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stage).filterIsInstance<T>().firstOrNull()
                if (a != null) {
                    found = a
                    break
                }
            }
        }
        return found
    }

    /**
     * Saves a small JPEG of the screen into Download/cine-ci/ so CI can copy it off the emulator
     * (the files stay after the test app is uninstalled).
     */
    fun screenshot(name: String) {
        Thread.sleep(400)
        val full = instrumentation.uiAutomation.takeScreenshot() ?: return
        val w = 540
        val h = (full.height * w.toFloat() / full.width).toInt()
        val small = Bitmap.createScaledBitmap(full, w, h, true)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "$name.jpg")
            put(MediaStore.Downloads.MIME_TYPE, "image/jpeg")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/cine-ci/")
        }
        val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        app.contentResolver.openOutputStream(uri)?.use { small.compress(Bitmap.CompressFormat.JPEG, 72, it) }
    }

    /** Closes the emulator's own "... isn't responding" dialogs, which have nothing to do with the app. */
    fun dismissSystemDialogs() {
        val device = androidx.test.uiautomator.UiDevice.getInstance(instrumentation)
        repeat(3) {
            if (!device.hasObject(androidx.test.uiautomator.By.textContains("isn't responding"))) return
            device.findObject(androidx.test.uiautomator.By.text("Wait"))?.click()
            Thread.sleep(500)
        }
    }

    private fun motion(downTime: Long, action: Int, x: Float, y: Float): MotionEvent =
        MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }

    fun tap(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        instrumentation.uiAutomation.injectInputEvent(motion(t, MotionEvent.ACTION_DOWN, x, y), true)
        Thread.sleep(40)
        instrumentation.uiAutomation.injectInputEvent(motion(t, MotionEvent.ACTION_UP, x, y), true)
    }

    /** Two quick taps, well inside the player's double-tap window (sent without waiting, as a finger would). */
    fun doubleTap(x: Float, y: Float) {
        val ua = instrumentation.uiAutomation
        val t1 = SystemClock.uptimeMillis()
        ua.injectInputEvent(motion(t1, MotionEvent.ACTION_DOWN, x, y), false)
        Thread.sleep(30)
        ua.injectInputEvent(motion(t1, MotionEvent.ACTION_UP, x, y), false)
        Thread.sleep(70)
        val t2 = SystemClock.uptimeMillis()
        ua.injectInputEvent(motion(t2, MotionEvent.ACTION_DOWN, x, y), false)
        Thread.sleep(30)
        ua.injectInputEvent(motion(t2, MotionEvent.ACTION_UP, x, y), true)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, steps: Int = 20) {
        val t = SystemClock.uptimeMillis()
        val ua = instrumentation.uiAutomation
        ua.injectInputEvent(motion(t, MotionEvent.ACTION_DOWN, x1, y1), true)
        for (i in 1..steps) {
            val f = i.toFloat() / steps
            Thread.sleep(12)
            ua.injectInputEvent(motion(t, MotionEvent.ACTION_MOVE, x1 + (x2 - x1) * f, y1 + (y2 - y1) * f), true)
        }
        ua.injectInputEvent(motion(t, MotionEvent.ACTION_UP, x2, y2), true)
    }
}
