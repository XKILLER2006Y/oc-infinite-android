package ai.ocinfinity.mobile

import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The exemption itself is a user decision, so the test proves what the app
 * controls: the request targets this package, the fallback needs no URI, and the
 * status read is safe on the real system.
 */
@RunWith(AndroidJUnit4::class)
class BatteryTest {

    @Test
    fun requestIntentTargetsThisPackage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Battery.requestIntent(context)
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, intent.action)
        assertEquals("package:${context.packageName}", intent.data.toString())
    }

    @Test
    fun listIntentOpensTheSystemList() {
        val intent = Battery.listIntent()
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, intent.action)
    }

    @Test
    fun exemptionStatusIsReadableAndStable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val first = Battery.exempt(context)
        val second = Battery.exempt(context)
        assertEquals(first, second)
    }
}
