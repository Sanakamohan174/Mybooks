package com.bookshelf.expenses

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bookshelf.expenses.core.AppData
import com.bookshelf.expenses.core.Settings
import com.bookshelf.expenses.data.Repository
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Step 1 of the device test (see tools/expenses-ci/run-device-tests.sh): start from empty data and let texts
 * from the emulator's phone number count, because the emulator cannot send from a bank sender ID.
 */
@RunWith(AndroidJUnit4::class)
class PrepareTest {
    @Test fun prepare() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        Repository.get(ctx).replaceAll(AppData(settings = Settings(includePhoneSenders = true, onboarded = true, myName = "Tester")))
        Repository.get(ctx).updateNow { it }
    }
}
