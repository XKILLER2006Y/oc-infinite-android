package ai.ocinfinity.mobile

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

    @Test
    fun heroAndEngineCardRender() {
        rule.waitForIdle()
        rule.onNodeWithText("OPENCODE INFINITE").fetchSemanticsNode()
        rule.onNodeWithText("Your agent.").fetchSemanticsNode()
        rule.onNodeWithText("On your phone.").fetchSemanticsNode()
        rule.onNodeWithText("ENGINE ON DEVICE").fetchSemanticsNode()
    }

    @Test
    fun loopbackAddressIsShown() {
        rule.waitForIdle()
        val nodes = rule.onAllNodesWithText("127.0.0.1:4096").fetchSemanticsNodes()
        assertTrue("engine address should be on the connect screen", nodes.isNotEmpty())
    }

    @Test
    fun connectionControlsAreReachable() {
        rule.waitForIdle()
        rule.onNodeWithText("Connect to server").fetchSemanticsNode()
        rule.onNodeWithText("Pairing code").fetchSemanticsNode()
    }
}
