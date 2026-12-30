package com.bookshelf.expenses

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Step 3: the script revoked SMS and marked it "don't ask again", which is how Android treats a sideloaded app
 * whose SMS permission is a restricted setting. Tapping Allow must show the steps and open the App info page.
 */
@RunWith(AndroidJUnit4::class)
class SmsHelpTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val device = UiDevice.getInstance(inst)

    private fun shot(name: String) {
        inst.uiAutomation.executeShellCommand("screencap -p /data/local/tmp/spendsplit-ci/$name.png").close()
        Thread.sleep(900)
    }

    @Test fun allowButtonShowsStepsAndOpensAppInfo() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val allow = device.wait(Until.findObject(By.text("Allow reading bank texts")), 10000)
        assertNotNull("Allow button not shown without SMS permission", allow)
        allow.click()
        assertNotNull("steps dialog not shown", device.wait(Until.findObject(By.text("Allow SMS in the phone's settings")), 8000))
        shot("12-sms-help")
        device.findObject(By.text("Open app settings")).click()
        assertNotNull("App info page did not open", device.wait(Until.hasObject(By.pkg("com.android.settings")), 8000).takeIf { it }?.let { true })
        shot("13-app-info")
    }
}
