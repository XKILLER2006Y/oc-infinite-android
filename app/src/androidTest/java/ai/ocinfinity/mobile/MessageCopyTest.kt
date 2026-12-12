package ai.ocinfinity.mobile

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Copy is an affordance, not a string: the label must exist on a finished
 * answer, the tap must reach the clipboard, and the label must say it happened.
 * Runs against the real Compose text stack, so a broken modifier chain fails here
 * instead of only in a hand test.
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
                ai.ocinfinity.mobile.ui.MessageItem(
                    message = message("the build is fixed"),
                    streaming = false,
                )
            }
        }

        compose.onNodeWithText("COPY").assertIsDisplayed()
        compose.onNodeWithText("COPY").performClick()

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        var copied: String? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            copied = clip.primaryClip?.getItemAt(0)?.text?.toString()
        }
        assertEquals("the build is fixed", copied)
        compose.onNodeWithText("COPIED").assertIsDisplayed()
    }
}
