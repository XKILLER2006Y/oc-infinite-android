package ai.ocinfinity.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {
    private val text = Diagnostics.build(
        appVersion = "1.3.0",
        androidRelease = "14",
        androidSdk = 34,
        device = "Google Pixel 6",
        engine = EngineState(
            status = EngineStatus.Running,
            runtimeInstalled = true,
            pid = 5531,
            version = "0.0.0-main-10",
        ),
        tools = mapOf("bash" to true, "rg" to false),
        bundleInstalled = true,
        toolchainError = "Missing tool links: rg",
        logTail = "listening on 127.0.0.1:4096",
    )

    @Test
    fun namesTheAppThePhoneAndTheEngine() {
        assertTrue(text, text.contains("OC Infinite 1.3.0"))
        assertTrue(text, text.contains("API 34"))
        assertTrue(text, text.contains("pid=5531"))
        assertTrue(text, text.contains("version=0.0.0-main-10"))
        assertTrue(text, text.contains("runtime=embedded"))
    }

    @Test
    fun reportsToolHealthAndTheTail() {
        assertTrue(text, text.contains("bash=ok"))
        assertTrue(text, text.contains("rg=missing"))
        assertTrue(text, text.contains("Missing tool links: rg"))
        assertTrue(text, text.contains("listening on 127.0.0.1:4096"))
    }

    @Test
    fun carriesNoCredentialMaterial() {
        assertFalse(text, text.contains("sk-"))
        assertFalse(text, text.contains("OPENCODE_PASSWORD"))
    }
}
