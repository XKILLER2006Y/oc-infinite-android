package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineEnvTest {
    private fun env(
        certificate: String? = "/data/user/0/app/files/cacert.pem",
        keys: Map<String, String> = mapOf("OPENAI_API_KEY" to "sk-1", "EMPTY" to " "),
    ): Map<String, String> = EngineEnv.build(
        home = "/data/user/0/app/files",
        nativeDir = "/data/app/app/lib/arm64",
        cacheDir = "/data/user/0/app/cache",
        password = "local-token",
        certificate = certificate,
        providerKeys = keys,
        shell = "/data/user/0/app/files/bin/bash",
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
}
