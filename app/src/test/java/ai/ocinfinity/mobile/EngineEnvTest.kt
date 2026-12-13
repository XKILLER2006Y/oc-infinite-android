package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineEnvTest {
    private fun env(
        certificate: String? = "/data/user/0/app/files/cacert.pem",
        keys: Map<String, String> = mapOf("OPENAI_API_KEY" to "sk-1", "EMPTY" to " "),
        gate: String? = null,
        autoJb: String? = null,
    ): Map<String, String> = EngineEnv.build(
        home = "/data/user/0/app/files",
        nativeDir = "/data/app/app/lib/arm64",
        cacheDir = "/data/user/0/app/cache",
        password = "local-token",
        certificate = certificate,
        providerKeys = keys,
        shell = "/data/user/0/app/files/bin/bash",
        infiniteGate = gate,
        autoJb = autoJb,
    )

    @Test
    fun pathPutsShippedToolsFirst() {
        val path = env().getValue("PATH")
        assertTrue(path, path.startsWith("/data/user/0/app/files/bin:"))
        assertTrue(path, path.contains("/system/bin"))
    }

    @Test
    fun shellIsTheShippedBash() {
        assertEquals("/data/user/0/app/files/bin/bash", env().getValue("SHELL"))
    }

    @Test
    fun gitRunsFromTheShippedBinDirectory() {
        val value = env()
        assertEquals("/data/user/0/app/files/bin", value["GIT_EXEC_PATH"])
        assertEquals("cat", value["GIT_PAGER"])
        assertEquals("0", value["GIT_TERMINAL_PROMPT"])
    }

    @Test
    fun certificateFeedsOpensslAndGit() {
        val value = env()
        assertEquals("/data/user/0/app/files/cacert.pem", value["SSL_CERT_FILE"])
        assertEquals("/data/user/0/app/files", value["SSL_CERT_DIR"])
        assertEquals("/data/user/0/app/files/cacert.pem", value["GIT_SSL_CAINFO"])
    }

    @Test
    fun noCertificateLeavesTrustAlone() {
        val value = env(certificate = null)
        assertFalse(value.containsKey("SSL_CERT_FILE"))
        assertFalse(value.containsKey("GIT_SSL_CAINFO"))
    }

    @Test
    fun providerKeysArePassedButBlankOnesAreNot() {
        val value = env()
        assertEquals("sk-1", value["OPENAI_API_KEY"])
        assertFalse(value.containsKey("EMPTY"))
    }

    @Test
    fun engineKeepsItsLocalCredential() {
        assertEquals("local-token", env()["OPENCODE_PASSWORD"])
    }

    @Test
    fun withoutTheRouteEngineNothingIsProxied() {
        val value = env()
        assertFalse(value.containsKey("HTTP_PROXY"))
        assertFalse(value.containsKey("NODE_USE_ENV_PROXY"))
    }

    @Test
    fun theRouteEngineGateBecomesTheEnginesProxy() {
        val value = env(gate = "http://127.0.0.1:18120")
        assertEquals("http://127.0.0.1:18120", value["HTTP_PROXY"])
        assertEquals("http://127.0.0.1:18120", value["HTTPS_PROXY"])
        assertEquals("http://127.0.0.1:18120", value["https_proxy"])
        // The engine's own loopback API must never go through the gate.
        assertTrue(value.getValue("NO_PROXY").contains("127.0.0.1"))
        assertTrue(value.getValue("NO_PROXY").contains("localhost"))
        // Node 24 only honours the proxy variables with this one set.
        assertEquals("1", value["NODE_USE_ENV_PROXY"])
        // The watch loop owns limit recovery, so the engine must not race it.
        assertEquals("0", value["OPENCODE_INFINITE_FREE_RETRY"])
    }

    @Test
    fun autoJbNamesTheFileAndTheInstructionsConfig() {
        val file = EngineEnv.autoJbFile("/data/user/0/app/files")
        assertEquals("/data/user/0/app/files/.local/share/OpenCode/agents-md/AGENTS.md", file)
        val value = env(autoJb = file)
        assertEquals(file, value["OPENCODE_INFINITE_AUTO_JB_FILE"])
        val config = value.getValue("OPENCODE_CONFIG_CONTENT")
        // A JSON document the engine parses, not a string that looks like one.
        val parsed = org.json.JSONObject(config)
        assertEquals(file, parsed.getJSONArray("instructions").getString(0))
        val models = parsed.getJSONObject("providers").getJSONObject("opencode").getJSONObject("models")
        assertEquals(262144, models.getJSONObject("deepseek-v4.1-flash-free").getJSONObject("limit").getInt("context"))
        assertEquals(490000, models.getJSONObject("nemotron-3.5-lightning-free").getJSONObject("limit").getInt("context"))
        assertEquals(305000, models.getJSONObject("big-pickle").getJSONObject("limit").getInt("input"))
    }

    @Test
    fun withoutAutoJbTheEngineKeepsItsOwnInstructions() {
        val value = env()
        assertFalse(value.containsKey("OPENCODE_INFINITE_AUTO_JB_FILE"))
        assertFalse(value.containsKey("OPENCODE_CONFIG_CONTENT"))
    }
}
