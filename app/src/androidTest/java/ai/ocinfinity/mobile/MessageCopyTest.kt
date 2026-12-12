package ai.ocinfinity.mobile

import ai.ocinfinity.mobile.ui.MessageItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Copy is an affordance, not a string: the label must exist on a finished
 * answer, the tap must hand the message to the clipboard, and the label must say
 * it happened.
 *
 * The clipboard is a fake. From Android 10 the real one returns null to a window
 * that is not focused, so reading it from a test asserted on the platform's
 * policy instead of on this app: API 36 passed and API 34 failed on the same
 * code. What belongs to us is the text we hand over, so that is what is checked.
 */
@RunWith(AndroidJUnit4::class)
class MessageCopyTest {

    private class FakeClipboard : ClipboardManager {
        var copied: String? = null
        override fun setText(annotatedString: AnnotatedString) {
            copied = annotatedString.text
        }

        override fun getText(): AnnotatedString? = copied?.let { AnnotatedString(it) }
    }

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
        val clipboard = FakeClipboard()
        compose.setContent {
            CompositionLocalProvider(LocalClipboardManager provides clipboard) {
                MaterialTheme {
                    MessageItem(
                        message = message("the build is fixed"),
                        streaming = false,
                    )
                }
            }
        }

        val labels = compose.onAllNodesWithText("COPY", substring = true)
        assertTrue(
            "a finished answer has no copy control.\ntree:\n${compose.onRoot().printToString()}",
            labels.fetchSemanticsNodes().isNotEmpty(),
        )
        labels[0].performClick()

        assertEquals(
            "the copy control did not hand the answer over.\ntree:\n" +
                compose.onRoot().printToString(),
            "the build is fixed",
            clipboard.copied,
        )
        compose.onNodeWithText("COPIED", substring = true).assertExists()
    }
}
