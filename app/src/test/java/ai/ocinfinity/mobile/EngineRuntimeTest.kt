package ai.ocinfinity.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A stop is ordered by when it was *requested*, not when it arrived.
 *
 * The phone proved the difference: `EngineService.stop` is delivered on the main
 * thread and the stop itself runs on the service worker, so a stop requested
 * before a start could land after it and kill the engine it had just brought up
 * (`Long monitor contention ... at EngineRuntime.start ... in
 * EngineRuntime.stop() for 1.047s`, run 49271611143, and again on emulator-34 in
 * 49276061079).
 */
class EngineRuntimeTest {
    @Test
    fun `a stop requested before the last start is pointless`() {
        assertTrue("a stop older than the start still ran", EngineRuntime.stopIsPointless(2_000, 1_000))
        assertFalse("a stop newer than the start was skipped", EngineRuntime.stopIsPointless(1_000, 2_000))
        assertFalse("a stop at the same instant was skipped", EngineRuntime.stopIsPointless(1_000, 1_000))
    }
}
