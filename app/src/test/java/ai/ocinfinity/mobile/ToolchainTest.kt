package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolchainTest {
    private val links = Toolchain.LINKS.toMap()

    @Test
    fun everyToolTheAgentNeedsHasALink() {
        assertTrue(links.containsKey("bash"))
        assertTrue(links.containsKey("rg"))
        assertTrue(links.containsKey("git"))
        assertTrue(links.containsKey("git-remote-http"))
        assertTrue(links.containsKey("git-remote-https"))
        assertTrue(links.containsKey("node"))
        assertTrue(links.containsKey("sh"))
    }

    @Test
    fun shippedBinariesUsePackerSafeNames() {
        listOf(
            Toolchain.BASH,
            Toolchain.NODE,
            Toolchain.RIPGREP,
            Toolchain.GIT,
            Toolchain.GIT_REMOTE_HTTP,
        ).forEach { name ->
            assertTrue(name, name.startsWith("lib"))
            assertTrue(name, name.endsWith(".so"))
        }
    }

    @Test
    fun shComesFromTheSystemNotTheApk() {
        assertEquals(Toolchain.systemSh(), links.getValue("sh"))
        assertTrue(Toolchain.isSystemLink(links.getValue("sh")))
        assertFalse(Toolchain.isSystemLink(links.getValue("bash")))
    }

    @Test
    fun stopUsesTheSystemKill() {
        assertEquals("/system/bin/kill", Toolchain.systemKill())
        assertTrue(Toolchain.isSystemLink(Toolchain.systemKill()))
    }

    @Test
    fun linkNamesAreUnique() {
        assertEquals(Toolchain.LINKS.size, Toolchain.LINKS.map { it.first }.toSet().size)
    }

    @Test
    fun requiredBinariesAreTheOnesDiagnosticsReports() {
        assertEquals(
            setOf(Toolchain.BASH, Toolchain.RIPGREP, Toolchain.GIT, Toolchain.GIT_REMOTE_HTTP),
            Toolchain.REQUIRED.toSet(),
        )
    }

    @Test
    fun theTunnelIsLinkedUnderEveryNameTheEngineLooksFor() {
        val optional = Toolchain.OPTIONAL.toMap()
        assertEquals(Toolchain.WIREPROXY, optional["wireproxy"])
        assertEquals(Toolchain.WIREPROXY, optional["wireproxy-linux-arm64"])
        assertEquals(Toolchain.WIREPROXY, optional["wireproxy-linux-x64"])
        // Optional links never collide with the required ones.
        assertTrue(Toolchain.LINKS.map { it.first }.none { optional.containsKey(it) })
    }

    @Test
    fun optionalBinariesUsePackerSafeNames() {
        assertTrue(Toolchain.WIREPROXY, Toolchain.WIREPROXY.startsWith("lib"))
        assertTrue(Toolchain.WIREPROXY, Toolchain.WIREPROXY.endsWith(".so"))
    }
}
