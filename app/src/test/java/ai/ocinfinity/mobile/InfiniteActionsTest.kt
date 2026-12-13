package ai.ocinfinity.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tile and the notification action are outside the panel, so they cannot
 * read its state object; they read `/state` themselves. These tests pin the
 * words they show, because a tile that says "Auto" while the route engine is
 * stopped is a lie a person only notices when the limit lands.
 */
class InfiniteActionsTest {
    private fun state(json: String = "{}") =
        InfiniteState.fromJson(JSONObject(json), available = true, running = true)

    @Test
    fun `both route actions parse and nothing else does`() {
        assertEquals(InfiniteActions.Act.NEW_IP, InfiniteActions.parse(InfiniteActions.ACTION_NEW_IP))
        assertEquals(InfiniteActions.Act.FIX, InfiniteActions.parse(InfiniteActions.ACTION_FIX))
        assertNull(InfiniteActions.parse(null))
        assertNull(InfiniteActions.parse(""))
        assertNull(InfiniteActions.parse("ai.ocinfinity.mobile.engine.STOP"))
        // The intent extra names the action, so the pair has to round-trip.
        assertEquals(
            InfiniteActions.ACTION_NEW_IP,
            InfiniteActions.action(InfiniteActions.Act.NEW_IP),
        )
        assertEquals(InfiniteActions.ACTION_FIX, InfiniteActions.action(InfiniteActions.Act.FIX))
    }

    @Test
    fun `a build without the route engine says so instead of looking ready`() {
        val missing = InfiniteState(available = false, running = false)
        assertEquals("No route engine in this build", InfiniteActions.tileSubtitle(missing))
        assertFalse(InfiniteActions.tileActive(missing))
    }

    @Test
    fun `a stopped engine says to open the app`() {
        val stopped = InfiniteState(available = true, running = false)
        assertEquals("Open the app to start it", InfiniteActions.tileSubtitle(stopped))
        assertFalse(InfiniteActions.tileActive(stopped))
    }

    @Test
    fun `a rotating engine names the work`() {
        val rotating = state("""{"mode":"WARP","ip":"203.0.113.9","rotating":true}""")
        assertEquals("Changing the address", InfiniteActions.tileSubtitle(rotating))
        assertTrue(InfiniteActions.tileActive(rotating))
    }

    @Test
    fun `a recovery outranks the address it is about to change`() {
        val recovering = state("""{"mode":"AUTO","ip":"203.0.113.9","recovering":true}""")
        assertEquals("Recovering a limit", InfiniteActions.tileSubtitle(recovering))
    }

    @Test
    fun `the mode and the address are the subtitle when nothing is moving`() {
        assertEquals(
            "WARP - 203.0.113.9",
            InfiniteActions.tileSubtitle(state("""{"mode":"WARP","ip":"203.0.113.9"}""")),
        )
        assertEquals(
            "WARP - no address yet",
            InfiniteActions.tileSubtitle(state("""{"mode":"WARP"}""")),
        )
        assertEquals("Direct - no route", InfiniteActions.tileSubtitle(state("""{"mode":"NONE"}""")))
    }

    @Test
    fun `the daemons message wins and a failure is not dressed as success`() {
        val ok = JSONObject().put("ok", true).put("message", "New address 198.51.100.7")
        assertEquals(
            "New address 198.51.100.7",
            InfiniteActions.answer(InfiniteActions.Act.NEW_IP, ok, state()),
        )
        val refused = JSONObject().put("ok", false).put("message", "Rotation is already running.")
        assertEquals(
            "Rotation is already running.",
            InfiniteActions.answer(InfiniteActions.Act.NEW_IP, refused, state()),
        )
        val silent = JSONObject().put("ok", false)
        assertEquals(
            "The route engine did not answer",
            InfiniteActions.answer(InfiniteActions.Act.NEW_IP, silent, state()),
        )
    }

    @Test
    fun `without a message the answer comes from the new state`() {
        val moved = state("""{"mode":"WARP","ip":"198.51.100.7"}""")
        assertEquals(
            "New address 198.51.100.7",
            InfiniteActions.answer(InfiniteActions.Act.NEW_IP, JSONObject().put("ok", true), moved),
        )
        assertEquals(
            "Route answers from 198.51.100.7",
            InfiniteActions.answer(InfiniteActions.Act.FIX, JSONObject().put("ok", true), moved),
        )
        val blind = InfiniteState(available = true, running = true)
        assertEquals(
            "Address changed",
            InfiniteActions.answer(InfiniteActions.Act.NEW_IP, JSONObject().put("ok", true), blind),
        )
        assertEquals(
            "Route checked",
            InfiniteActions.answer(InfiniteActions.Act.FIX, JSONObject().put("ok", true), blind),
        )
    }
}
