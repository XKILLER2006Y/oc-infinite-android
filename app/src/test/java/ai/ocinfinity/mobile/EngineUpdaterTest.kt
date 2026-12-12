package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream

class EngineUpdaterTest {
    @Test
    fun `engine tags become comparable versions`() {
        assertEquals(listOf(0, 1, 2), EngineUpdater.version("engine-v0.1.2"))
        assertEquals(listOf(1, 0), EngineUpdater.version("v1.0"))
        assertEquals(listOf(2), EngineUpdater.version("engine-v2"))
        assertNull(EngineUpdater.version("app-v1.4.0"))
        assertNull(EngineUpdater.version("nightly"))
    }

    @Test
    fun `compare pads missing components`() {
        assertTrue(EngineUpdater.compare(listOf(0, 2), listOf(0, 1, 9)) > 0)
        assertEquals(0, EngineUpdater.compare(listOf(1), listOf(1, 0, 0)))
        assertTrue(EngineUpdater.compare(listOf(0, 9), listOf(1)) < 0)
    }

    @Test
    fun `only engine releases with an android asset count`() {
        val json = """
            [
              {"tag_name":"app-v1.4.0","assets":[{"name":"app-release.apk","browser_download_url":"x","size":1}]},
              {"tag_name":"engine-v0.1.0","assets":[
                {"name":"oc-engine-android-arm64.tar.gz","browser_download_url":"https://example/1","size":10}
              ]},
              {"tag_name":"engine-v0.1.1","assets":[
                {"name":"notes.txt","browser_download_url":"https://example/notes","size":1}
              ]},
              {"tag_name":"engine-v0.1.2","assets":[
                {"name":"oc-engine-android-x86.tar.gz","browser_download_url":"https://example/x","size":5},
                {"name":"oc-engine-android-arm64.tar.gz","browser_download_url":"https://example/2","size":20}
              ]}
            ]
        """.trimIndent()
        val releases = EngineUpdater.releases(json)
        assertEquals(2, releases.size)
        assertEquals("engine-v0.1.0", releases[0].tag)
        assertEquals("engine-v0.1.2", releases[1].tag)
        assertEquals("https://example/2", releases[1].url)
        assertEquals(20L, releases[1].size)
    }

    @Test
    fun `newest skips the installed version`() {
        val releases = listOf(
            EngineUpdater.Release("engine-v0.1.0", "a", 1),
            EngineUpdater.Release("engine-v0.1.2", "b", 2),
            EngineUpdater.Release("engine-v0.1.1", "c", 3),
        )
        assertEquals("engine-v0.1.2", EngineUpdater.newest(releases, listOf(0, 1, 0))?.tag)
        assertNull(EngineUpdater.newest(releases, listOf(0, 1, 2)))
        assertNull(EngineUpdater.newest(releases, listOf(1, 0)))
        assertNull(EngineUpdater.newest(emptyList(), null))
        assertEquals("engine-v0.1.2", EngineUpdater.newest(releases, null)?.tag)
    }

    @Test
    fun `only the arm64 asset is an installable engine`() {
        val json = """
            [{"tag_name":"engine-v9.9.9","assets":[
              {"name":"oc-engine-android-x86_64.tar.gz","browser_download_url":"https://x","size":1},
              {"name":"oc-engine-android-arm64.tar.gz.sha256","browser_download_url":"https://y","size":1}
            ]}]
        """.trimIndent()
        assertTrue(EngineUpdater.releases(json).isEmpty())
    }

    @Test
    fun `a failed boot can put the old bundle back`() {
        val root = File.createTempFile("engine-swap", null).apply { delete(); mkdirs() }
        val dir = File(root, "engine").apply { mkdirs(); File(this, "opencode.mjs").writeText("old") }
        val stage = File(root, "engine.stage").apply { mkdirs(); File(this, "opencode.mjs").writeText("new") }
        val aside = File(root, "engine.old")

        assertTrue(EngineUpdater.swapIn(dir, stage, aside))
        assertEquals("new", File(dir, "opencode.mjs").readText())
        assertEquals("old", File(aside, "opencode.mjs").readText())

        assertTrue(EngineUpdater.restore(dir, aside))
        assertEquals("old", File(dir, "opencode.mjs").readText())
        root.deleteRecursively()
    }

    @Test
    fun `tar gz round trips a bundle`() {
        val target = tempDir()
        val payload = "console.log('engine')".toByteArray()
        val archive = tarGz(
            file("opencode.mjs", payload),
            dir("node_modules"),
            file("node_modules/tool.js", "export const x = 1".toByteArray()),
        )
        val count = archive.inputStream().use { TarGz.extract(it, target) }
        assertEquals(2, count)
        assertEquals(String(payload), File(target, "opencode.mjs").readText())
        assertEquals("export const x = 1", File(target, "node_modules/tool.js").readText())
    }

    @Test
    fun `tar gz refuses traversal and honours skips`() {
        val target = tempDir()
        val archive = tarGz(
            file("../escape.txt", "nope".toByteArray()),
            file("native/pty.node", "glibc".toByteArray()),
            file("pty/arm64/build/Release/pty.node", "bionic".toByteArray()),
            file("VERSION", "engine-v9".toByteArray()),
        )
        val count = archive.inputStream().use { input ->
            TarGz.extract(input, target) { name ->
                (name.startsWith("opencode-pty/")) ||
                    (name.endsWith(".node") && !name.startsWith("pty/") &&
                        !name.startsWith("assets/@lydell/node-pty-linux-arm64/"))
            }
        }
        assertEquals(2, count)
        assertFalse(File(target.parentFile, "escape.txt").exists())
        assertFalse(File(target, "native/pty.node").exists())
        assertTrue(File(target, "pty/arm64/build/Release/pty.node").isFile)
        assertEquals("engine-v9", File(target, "VERSION").readText())
    }

    private fun tempDir(): File =
        File.createTempFile("oc-tar", "").let { file ->
            file.delete()
            file.mkdirs()
            file
        }

    private class Entry(val name: String, val bytes: ByteArray, val directory: Boolean = false)

    private fun file(name: String, bytes: ByteArray) = Entry(name, bytes)

    private fun dir(name: String) = Entry(name, ByteArray(0), directory = true)

    private fun tarGz(vararg entries: Entry): ByteArray {
        val tar = ByteArrayOutputStream()
        entries.forEach { entry ->
            tar.write(header(entry.name, entry.bytes.size.toLong(), if (entry.directory) '5' else '0'))
            if (!entry.directory) {
                tar.write(entry.bytes)
                val padding = (512 - entry.bytes.size % 512) % 512
                tar.write(ByteArray(padding))
            }
        }
        tar.write(ByteArray(1024))
        val gzip = ByteArrayOutputStream()
        GZIPOutputStream(gzip).use { it.write(tar.toByteArray()) }
        return gzip.toByteArray()
    }

    private fun header(name: String, size: Long, type: Char): ByteArray {
        val block = ByteArray(512)
        name.toByteArray().copyInto(block, 0)
        "0000644\u0000".toByteArray().copyInto(block, 100)
        "0000000\u0000".toByteArray().copyInto(block, 108)
        "0000000\u0000".toByteArray().copyInto(block, 116)
        String.format("%011o", size).toByteArray().copyInto(block, 124)
        "00000000000\u0000".toByteArray().copyInto(block, 136)
        "        ".toByteArray().copyInto(block, 148)
        block[156] = type.code.toByte()
        "ustar\u0000".toByteArray().copyInto(block, 257)
        "00".toByteArray().copyInto(block, 263)
        var checksum = 0
        block.forEach { checksum += it.toInt() and 0xFF }
        String.format("%06o\u0000 ", checksum).toByteArray().copyInto(block, 148)
        return block
    }
}
