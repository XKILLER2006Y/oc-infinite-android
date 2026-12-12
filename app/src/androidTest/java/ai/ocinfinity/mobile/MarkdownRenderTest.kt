package ai.ocinfinity.mobile

import ai.ocinfinity.mobile.ui.Markdown
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Render-level tests for the markup that parser tests cannot prove: a table
 * wider than the phone, a single code line longer than the screen, and a fence
 * inside a list. Each of these was a release-note claim with only a unit test
 * behind it.
 */
@RunWith(AndroidJUnit4::class)
class MarkdownRenderTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun aTwelveColumnTableRendersEveryColumn() {
        val header = (1..12).joinToString("|") { "h$it" }
        val separator = (1..12).joinToString("|") { "---" }
        val row = (1..12).joinToString("|") { "cell$it" }
        rule.setContent {
            MaterialTheme { Markdown(listOf(header, separator, row).joinToString("\n")) }
        }
        rule.waitForIdle()
        // The last column is the one that falls off a phone screen; if the row
        // is still one grid it is reachable by scrolling, not dropped.
        rule.onNodeWithText("cell12", substring = true).fetchSemanticsNode()
    }

    @Test
    fun aTenThousandCharacterLineRendersInACodeBlock() {
        val line = "x".repeat(10_000)
        rule.setContent { MaterialTheme { Markdown("```\n$line\n```") } }
        rule.waitForIdle()
        // The copy control only exists when the fenced block became a CodeBlock.
        rule.onNodeWithText("COPY", substring = true).fetchSemanticsNode()
    }

    @Test
    fun aFenceInsideAListRenders() {
        val md = "- step one\n\n  ```\n  echo hi\n  ```\n\n- step two"
        rule.setContent { MaterialTheme { Markdown(md) } }
        rule.waitForIdle()
        rule.onNodeWithText("step one", substring = true).fetchSemanticsNode()
        rule.onNodeWithText("echo hi", substring = true).fetchSemanticsNode()
        rule.onNodeWithText("step two", substring = true).fetchSemanticsNode()
    }
}
