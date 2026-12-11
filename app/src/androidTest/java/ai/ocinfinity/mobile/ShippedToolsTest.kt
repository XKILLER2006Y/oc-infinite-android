package ai.ocinfinity.mobile

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Proves the on-device toolchain, not just the server: bash, ripgrep and git
 * are Termux's bionic builds shipped as native libraries and reached through
 * `$HOME/bin`. This is what makes the agent's shell, grep and glob tools work
 * without Termux or a PC.
 */
@RunWith(AndroidJUnit4::class)
class ShippedToolsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun run(vararg command: String): Pair<Int, String> {
        val bin = EngineRuntime.binDir(context)
        val builder = ProcessBuilder(*command)
            .redirectErrorStream(true)
            .directory(EngineRuntime.workspace(context))
        builder.environment().apply {
            put("PATH", "$bin:/system/bin:/system/xbin")
            put("LD_LIBRARY_PATH", context.applicationInfo.nativeLibraryDir)
            put("HOME", context.filesDir.absolutePath)
            put("TMPDIR", context.cacheDir.absolutePath)
            put("TERM", "dumb")
        }
        val process = builder.start()
        val output = process.inputStream.bufferedReader().readText()
        assertTrue("command timed out: ${command.joinToString(" ")}", process.waitFor(30, TimeUnit.SECONDS))
        return process.exitValue() to output
    }

    @Test
    fun everyShippedToolIsLinkedAndExecutable() {
        assumeTrue("embedded Node runtime not staged in this build", EngineRuntime.available(context))
        assertTrue("engine failed to start: ${EngineRuntime.lastError}", EngineRuntime.start(context).isSuccess)
        try {
            val tools = EngineRuntime.toolStatus(context)
            Log.i(TAG, "tools: $tools")
            tools.forEach { (name, ready) ->
                assertTrue("tool $name is not executable: $tools", ready)
            }
            assertFalse("toolchain reports missing links", tools["bash"] == false || tools["rg"] == false)
        } finally {
            EngineRuntime.stop()
        }
    }

    @Test
    fun bashRipgrepAndGitRunOnBionic() {
        assumeTrue("embedded Node runtime not staged in this build", EngineRuntime.available(context))
        assertTrue("engine failed to start: ${EngineRuntime.lastError}", EngineRuntime.start(context).isSuccess)
        try {
            val bin = EngineRuntime.binDir(context)
            val bash = File(bin, "bash")
            assertTrue("bash link missing", bash.canExecute())

            val (bashCode, bashOut) = run(
                bash.absolutePath,
                "-c",
                "echo oc-shell-ok; command -v rg; command -v git; rg --version | head -1; git --version",
            )
            Log.i(TAG, "bash($bashCode):\n$bashOut")
            assertEquals(bashOut, 0, bashCode)
            assertTrue(bashOut, bashOut.contains("oc-shell-ok"))
            assertTrue(bashOut, bashOut.contains("ripgrep"))
            assertTrue(bashOut, bashOut.contains("git version"))

            val (rgCode, rgOut) = run(File(bin, "rg").absolutePath, "--version")
            Log.i(TAG, "rg($rgCode): ${rgOut.take(200)}")
            assertEquals(rgOut, 0, rgCode)
            assertTrue(rgOut, rgOut.contains("ripgrep"))

            val (gitCode, gitOut) = run(File(bin, "git").absolutePath, "--version")
            Log.i(TAG, "git($gitCode): ${gitOut.take(200)}")
            assertEquals(gitOut, 0, gitCode)
            assertTrue(gitOut, gitOut.contains("git version"))
        } finally {
            EngineRuntime.stop()
        }
    }

    @Test
    fun providerKeysAreSealedWithTheKeystore() {
        val prefs = Prefs(context)
        val raw = context.getSharedPreferences("oc_infinite", Context.MODE_PRIVATE)
        try {
            prefs.setProviderKey("OC_TEST_KEY", "sk-secret-value")
            assertEquals("sk-secret-value", prefs.providerKeys["OC_TEST_KEY"])
            assertFalse(
                "a provider key was stored in the clear: ${raw.all}",
                raw.all.values.any { it is String && it.contains("sk-secret-value") },
            )
            val roundTrip = SecretStore(KeystoreCrypto())
            assertEquals("keystore round trip", "abc", roundTrip.open(roundTrip.seal("abc")))
        } finally {
            prefs.setProviderKey("OC_TEST_KEY", "")
        }
    }

    companion object {
        private const val TAG = "ShippedToolsTest"
    }
}
