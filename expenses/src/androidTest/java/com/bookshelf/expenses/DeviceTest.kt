package com.bookshelf.expenses

import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.bookshelf.expenses.core.Ops
import com.bookshelf.expenses.core.TxnType
import com.bookshelf.expenses.data.Repository
import com.bookshelf.expenses.sms.SmsReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Step 2, after the script sent bank-style texts to the emulator with "adb emu sms send":
 * checks the receiver added them, a rescan adds nothing twice, then drives the screens:
 * split a bank expense with a group, see balances, settle up. Screenshots go to /data/local/tmp/spendsplit-ci.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class DeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val repo get() = Repository.get(ctx)

    /** A screenshot of whatever was on screen when a test failed. */
    @get:org.junit.Rule val onFail = object : org.junit.rules.TestWatcher() {
        override fun failed(e: Throwable?, description: org.junit.runner.Description) { shot("zz-failed-" + description.methodName) }
    }

    private fun shot(name: String) {
        inst.uiAutomation.executeShellCommand("mkdir -p /data/local/tmp/spendsplit-ci").close()
        Thread.sleep(600)
        inst.uiAutomation.executeShellCommand("screencap -p /data/local/tmp/spendsplit-ci/$name.png").close()
        Thread.sleep(900)
    }

    /** Clicks the first match; Compose may redraw between finding and clicking, so try again on a stale object. */
    private fun clickBy(sel: androidx.test.uiautomator.BySelector, what: String, timeout: Long) {
        repeat(4) {
            val o = device.wait(Until.findObject(sel), timeout)
            assertNotNull("not on screen: $what", o)
            try { o.click(); device.waitForIdle(); Thread.sleep(500); return } catch (_: androidx.test.uiautomator.StaleObjectException) { Thread.sleep(400) }
        }
        throw AssertionError("kept changing under the click: $what")
    }

    private fun click(text: String, timeout: Long = 8000) = clickBy(By.text(text), text, timeout)

    /** Finds [text], scrolling the screen up a few times if it is below the fold. */
    private fun clickScrolling(text: String) {
        repeat(6) {
            val o = device.wait(Until.findObject(By.text(text)), 2500)
            if (o != null) {
                try { o.click(); device.waitForIdle(); Thread.sleep(500); return } catch (_: androidx.test.uiautomator.StaleObjectException) {}
            } else {
                device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 4, 30)
                device.waitForIdle()
                Thread.sleep(800)
            }
        }
        throw AssertionError("not on screen even after scrolling: $text")
    }

    private fun clickContains(text: String, timeout: Long = 8000) = clickBy(By.textContains(text), text, timeout)

    private fun see(text: String, timeout: Long = 8000) =
        assertNotNull("not on screen: $text", device.wait(Until.findObject(By.textContains(text)), timeout))

    @Test fun a_receiverAddedTheTexts() {
        val d = repo.current
        d.txns.forEach { Log.i("SpendSplitTest", "txn ${it.type} ${it.amount} ${it.merchant} ${it.category} ref=${it.ref}") }
        val swiggy = d.txns.firstOrNull { it.merchant == "Swiggy" }
        assertNotNull("Swiggy text not added by the receiver", swiggy)
        assertEquals(60000L, swiggy!!.amount)
        assertEquals(TxnType.DEBIT, swiggy.type)
        assertTrue(d.txns.any { it.type == TxnType.CREDIT && it.amount == 250000L })
        assertTrue(d.txns.any { it.merchant == "Uber India Systems" && it.amount == 30000L })
        // The OTP text must not be added; the duplicate second text for the same payment must not be added.
        assertEquals("transactions: " + d.txns.map { it.merchant }, 4, d.txns.size)
    }

    @Test fun b_rescanAddsNothingTwice() {
        val before = repo.current.txns.size
        val r = SmsReader.scanInbox(ctx, 30)
        Log.i("SpendSplitTest", "inbox scan looked=${r.looked} added=${r.added} dup=${r.duplicates}")
        assertEquals(before, repo.current.txns.size)
    }

    @Test fun c_splitFromBankTextAndSettle() {
        // A group to split with.
        repo.updateNow { d0 ->
            var d = d0
            val (d1, a) = Ops.addPerson(d, "Arun"); d = d1
            val (d2, b) = Ops.addPerson(d, "Bala"); d = d2
            Ops.addGroup(d, "Goa trip", listOf(a.id, b.id), System.currentTimeMillis()).first
        }
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        see("SpendSplit")
        shot("01-home")
        clickScrolling("Swiggy")
        see("Split with friends")
        shot("02-detail")
        click("Split with friends")
        click("Goa trip")
        see("Paid by")
        shot("03-split-form")
        clickScrolling("Save")
        Thread.sleep(800)
        val e = repo.current.groupExpenses.single()
        assertEquals(60000L, e.amount)
        val txn = repo.current.txns.first { it.merchant == "Swiggy" }
        assertEquals(e.id, txn.linkedGroupExpenseId)
        assertEquals(20000L, txn.myShareOverride)
        shot("04-detail-after-split")

        device.pressBack(); Thread.sleep(500)
        click("Split")
        see("Overall, you are owed")
        shot("05-split-friends")
        click("Groups")
        click("Goa trip")
        see("Fewest payments to settle")
        shot("06-group")
        click("Settle")
        click("Record payment")
        Thread.sleep(800)
        assertEquals(1, repo.current.settlements.size)
        assertEquals(20000L, repo.current.settlements.single().amount)
        assertEquals(20000L, Ops.totals(repo.current).first)
        shot("07-group-after-settle")

        device.pressBack(); Thread.sleep(500)
        click("Expenses")
        see("spent")
        shot("08-expenses")
        click("Settings")
        see("Bank texts")
        shot("09-settings")
        click("Expenses")
        clickBy(By.desc("Add expense"), "Add expense button", 8000)
        see("Amount")
        val fields = device.wait(Until.findObjects(By.clazz("android.widget.EditText")), 5000)
        assertTrue("edit fields: ${fields?.size}", fields != null && fields.size >= 2)
        fields!![0].text = "250"
        fields[1].text = "Chai with team"
        Thread.sleep(500)
        shot("10-add-expense")
        clickScrolling("Save")
        Thread.sleep(800)
        val manual = repo.current.txns.firstOrNull { it.merchant == "Chai with team" }
        assertNotNull("manual expense not saved", manual)
        assertEquals(25000L, manual!!.amount)
        shot("11-home-after-add")
    }
}
