package ai.ocinfinity.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The panel reads the daemon's `/state`. A key this side stops reading is a
 * control that silently shows its default — the proxy list looking empty while
 * the daemon still holds it, or Auto-rotate looking off while it is armed.
 */
class InfiniteStateTest {
    private fun state(json: String) = InfiniteState.fromJson(JSONObject(json), available = true, running = true)

    @Test
    fun `every option the panel edits is read back`() {
        val route = state(
            """
            {"mode":"PROXY","ip":"203.0.113.9","auto":false,"autoRoute":true,
             "fast":true,"country":"ES","custom":"1.2.3.4:8080","socks":"5.6.7.8:1080",
             "rotateUrl":"https://provider.example/rotate","warpEngine":"builtin",
             "warpStable":true,"attempts":20,"rotateForever":true,"autoResumeGoal":true,
             "burned":7,"rotating":false,"recovering":false,"engine":true,"note":"ready"}
            """.trimIndent(),
        )

        assertEquals("PROXY", route.mode)
        assertEquals("203.0.113.9", route.ip)
        assertFalse(route.auto)
        assertTrue(route.autoRoute)
        assertTrue(route.fast)
        assertEquals("ES", route.country)
        assertEquals("1.2.3.4:8080", route.custom)
        assertEquals("5.6.7.8:1080", route.socks)
        assertEquals("https://provider.example/rotate", route.rotateUrl)
        assertEquals("builtin", route.warpEngine)
        assertTrue(route.warpStable)
        assertEquals(20, route.attempts)
        assertTrue(route.rotateForever)
        assertTrue(route.autoResumeGoal)
        assertEquals(7, route.burned)
        assertTrue(route.engine)
    }

    @Test
    fun `the token totals are split the way the panel prints them`() {
        val route = state(
            """
            {"mode":"WARP","auto":true,
             "tokens":{"allTime":{"input":1000,"output":200,"reasoning":30,"cacheRead":50,"total":1280},
                       "ip":"203.0.113.9",
                       "ipTokens":{"input":100,"output":20,"reasoning":3,"cacheRead":5,"total":128},
                       "ipCount":4}}
            """.trimIndent(),
        )

        assertEquals(1280L, route.tokens.allTime.total)
        assertEquals(50L, route.tokens.allTime.cacheRead)
        assertEquals(128L, route.tokens.ipTokens.total)
        assertEquals(4, route.tokens.ipCount)
    }

    @Test
    fun `a missing daemon leaves empty totals instead of failing`() {
        val route = state("""{"mode":"NONE"}""")
        assertEquals(0L, route.tokens.allTime.total)
        assertEquals(0L, route.tokens.ipTokens.total)
        assertEquals(0, route.tokens.ipCount)
    }

    @Test
    fun `an undefined sentinel is not a mode or an address`() {
        val route = state("""{"mode":"{\"undefined\":true}","ip":"{\"undefined\":true}"}""")
        assertEquals("NONE", route.mode)
        assertNull(route.ip)
    }

    @Test
    fun `the change history is read newest first with its address`() {
        val route = state(
            """
            {"mode":"WARP","auto":true,
             "history":[{"at":1700000000000,"mode":"PROXY","ok":true,"ip":"203.0.113.9"},
                        {"at":1699999990000,"mode":"AUTO","ok":false,"ip":""}]}
            """.trimIndent(),
        )

        assertEquals(2, route.history.size)
        assertEquals("PROXY", route.history[0].mode)
        assertTrue(route.history[0].ok)
        assertEquals("203.0.113.9", route.history[0].ip)
        assertEquals(1_700_000_000_000L, route.history[0].at)
        assertFalse(route.history[1].ok)
        assertNull("an empty address must not become a blank one", route.history[1].ip)
        assertEquals("AUTO", route.history[1].mode)
    }

    @Test
    fun `a daemon without history leaves an empty list`() {
        assertEquals(0, state("""{"mode":"NONE"}""").history.size)
    }

    @Test
    fun `a bare boolean warp answer still counts as ready`() {
        assertTrue(state("""{"warp":true}""").warpReady)
        assertFalse(state("""{"warp":{"ok":false}}""").warpReady)
    }
}
