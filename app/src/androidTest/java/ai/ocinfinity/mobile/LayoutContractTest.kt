package ai.ocinfinity.mobile

import ai.ocinfinity.mobile.ui.ConnectScreen
import ai.ocinfinity.mobile.ui.OcTheme
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A layout contract, not a screenshot: at a large font and in landscape, every
 * control on the first screen must still exist, be reachable by scrolling, and
 * keep its touch height. Taste cannot be asserted here; disappearing controls
 * can.
 *
 * The overrides are per-test and local to the composition, so the emulator's
 * own configuration is untouched and the test does not leak state into the
 * suite.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LayoutContractTest {

    @get:Rule
    val compose = createComposeRule()

    private val vm: AppViewModel by lazy {
        AppViewModel(ApplicationProvider.getApplicationContext(), autoProbe = false)
    }

    private fun show(fontScale: Float, size: DpSize) {
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.FontScale(fontScale) then
                    DeviceConfigurationOverride.ForcedSize(size),
            ) {
                OcTheme(themeMode = 2, accent = 0, dynamic = false) {
                    ConnectScreen(vm)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun assertReachable(label: String, atLeast44Dp: Boolean = false) {
        val node = compose.onAllNodesWithText(label)[0]
        node.assertExists()
        node.performScrollTo()
        node.assertIsDisplayed()
        if (atLeast44Dp) node.assertHeightIsAtLeast(44.dp)
    }

    private fun firstScreen() {
        assertReachable("OPENCODE INFINITE")
        assertReachable("Your agent.")
        assertReachable("ENGINE ON DEVICE")
        assertReachable("Start engine", atLeast44Dp = true)
        assertReachable("Address")
        assertReachable("Pairing code")
        assertReachable("Connect to server", atLeast44Dp = true)
    }

    @Test
    fun everyControlIsReachableOnAPhone() {
        show(fontScale = 1f, size = DpSize(411.dp, 891.dp))
        firstScreen()
    }

    @Test
    fun everyControlIsReachableAtTwoHundredPercentFont() {
        show(fontScale = 2f, size = DpSize(411.dp, 891.dp))
        firstScreen()
    }

    @Test
    fun everyControlIsReachableInLandscape() {
        show(fontScale = 1f, size = DpSize(891.dp, 411.dp))
        firstScreen()
    }
}
