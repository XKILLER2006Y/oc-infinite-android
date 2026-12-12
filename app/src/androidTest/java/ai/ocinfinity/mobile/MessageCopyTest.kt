package ai.ocinfinity.mobile

import android.content.ClipboardManager
import android.content.Context
import ai.ocinfinity.mobile.ui.MessageItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Copy is an affordance, not a string: the label must exist on a finished
 * answer, the tap must reach the clipboard, and the label must say it happened.
 * Runs against the real Compose text stack, so a broken modifier chain fails here
 * instead of only in a hand test.
 *
 * The label is matched by prefix, because the wording is a design choice
 * ("COPY TEXT") and a test that pins the exact word fails on a copy edit instead
 * of on a broken control. Every failure carries the semantics tree, so the next
 * red run explains itself without a second round.
 */
@RunWith(AndroidJUnit4::class)
class MessageCopyTest {

    @get:Rule
    val compose = createComposeRule()

    private fun message(text: String) = ChatMessage(
        id = "msg_copy",
        role = Role.Assistant,
        text = "",
        files = emptyList(),
        parts = listOf(Part.Text(text)),
        created = 1L,
        completed = true,
        error = null,
        cost = 0.0,
    )

    @Test
    fun assistantAnswerCopiesItsProse() {
        compose.setContent {
            MaterialTheme {
                MessageItem(
                    message = message("the build is fixed"),
                    streaming = false,
                )
            }
        }

        val labels = compose.onAllNodesWithText("COPY", substring = true)
        assertTrue(
            "a finished answer has no copy control.\ntree:\n${compose.onRoot().printToString()}",
            labels.fetchSemanticsNodes().isNotEmpty(),
        )
        labels[0].performClick()

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        var copied: String? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            copied = clip.primaryClip?.getItemAt(0)?.text?.toString()
        }
        assertEquals(
            "the copy control did not put the answer on the clipboard.\ntree:\n" +
                compose.onRoot().printToString(),
            "the build is fixed",
            copied,
        )
        compose.onNodeWithText("COPIED", substring = true).assertExists()
    }
}
