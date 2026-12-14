package ai.ocinfinity.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A stop request is only valid until the next start. The phone proved why:
 * `EngineService.stop` is delivered on the main thread and the stop itself runs
 * on the service worker, so a caller that stops and then starts had its queued
 * stop run *after* the start and kill the engine it had just brought up
 * (`Long monitor contention ... at EngineRuntime.start ... in EngineRuntime.stop()
 * for 1.047s`, run 49271611143).
 */
class EngineRuntimeTest {
    @Test
    fun `a start supersedes a stop that has not run yet`() {
        val queued = EngineRuntime.requestStop()
        assertTrue("a fresh stop token was not current", EngineRuntime.isCurrentStop(queued))

        // Any later request - the service starting the engine, or a start from
        // the UI - makes that queued stop pointless.
        EngineRuntime.requestStop()
        assertFalse("a superseded stop was still current", EngineRuntime.isCurrentStop(queued))
    }
}
