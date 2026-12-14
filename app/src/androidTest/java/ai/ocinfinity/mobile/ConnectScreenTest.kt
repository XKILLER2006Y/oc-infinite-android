package ai.ocinfinity.mobile

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConnectScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    /**
     * The activity draws a loading state before the first frame that has the
     * hero, and `waitForIdle` returns during it. On a slower emulator the first
     * assertion ran against that frame and found nothing. Wait for the screen
     * rather than for idleness.
     *
     * Two things this has to get right, both learned from run 49261248389, where
     * it timed out on API 34 twice while API 36 was green:
     *
     * - the budget. Engine spawn plus first frame on a loaded API-34 emulator
     *   can take longer than 20 s, and 20 s of silence told nobody anything.
     * - the diagnosis. A bare `Condition still not satisfied` cannot be
     *   investigated after the runner is gone, so the timeout now reports every
     *   string that was actually on screen.
     */
    private fun awaitConnectScreen() {
        val hero = "OPENCODE INFINITE"
        val satisfied = runCatching {
            rule.waitUntil(timeoutMillis = 60_000) {
                rule.onAllNodesWithText(hero).fetchSemanticsNodes().isNotEmpty()
            }
        }.isSuccess
        if (satisfied) return
        val visible = runCatching {
            rule.onAllNodes(hasText("", substring = true))
                .fetchSemanticsNodes()
                .mapNotNull { node ->
                    node.config.getOrNull(SemanticsProperties.Text)
                        ?.joinToString(" ") { it.text }
                }
                .filter { it.isNotBlank() }
                .distinct()
        }.getOrDefault(emptyList())
        throw AssertionError(
            "the connect screen did not appear within 60 s; it asked for " +
                "\"$hero\" and the screen held: " +
                if (visible.isEmpty()) "nothing with text" else visible.joinToString(" | "),
        )
    }

    @Test
    fun heroAndEngineCardRender() {
        awaitConnectScreen()
        rule.onNodeWithText("Your agent.").fetchSemanticsNode()
        rule.onNodeWithText("On your phone.").fetchSemanticsNode()
        rule.onNodeWithText("ENGINE ON DEVICE").fetchSemanticsNode()
    }

    @Test
    fun loopbackAddressIsShown() {
        awaitConnectScreen()
        val nodes = rule.onAllNodesWithText("127.0.0.1:4096").fetchSemanticsNodes()
        assertTrue("engine address should be on the connect screen", nodes.isNotEmpty())
    }

    @Test
    fun connectionControlsAreReachable() {
        awaitConnectScreen()
        rule.onNodeWithText("Connect to server").fetchSemanticsNode()
        rule.onNodeWithText("Pairing code").fetchSemanticsNode()
    }
}
