package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test
    fun `a digest is read only when it is a real sha256`() {
        val hex = "ae3ba732e224b226a9427544ed6f0c097a01bd7a2c625127df617cff1bcdeb89"
        assertEquals(hex, AppUpdater.digest("sha256:$hex"))
        assertEquals(hex, AppUpdater.digest(hex.uppercase()))
        assertEquals("", AppUpdater.digest(""))
        assertTrue("a short digest was accepted", AppUpdater.digest("sha256:abc").isEmpty())
        assertTrue("another algorithm was accepted as sha256", AppUpdater.digest("md5:$hex").isEmpty())
    }

    @Test
    fun `only app releases carrying an apk count`() {
        val hex = "ae3ba732e224b226a9427544ed6f0c097a01bd7a2c625127df617cff1bcdeb89"
        val json = """
            [
              {"tag_name":"engine-v0.1.9","body":"engine","assets":[
                {"name":"oc-infinite-android-aarch64.tar.gz","browser_download_url":"https://example/e","size":8}
              ]},
              {"tag_name":"app-v1.9.8","body":"notes","published_at":"2026-12-14T00:00:00Z","assets":[
                {"name":"app-release-x86_64.apk","browser_download_url":"https://example/x86","size":98},
                {"name":"app-release.apk","browser_download_url":"https://example/arm","size":97,"digest":"sha256:$hex"}
              ]},
              {"tag_name":"app-v1.9.9","body":"no asset","assets":[]}
            ]
        """.trimIndent()

        val releases = AppUpdater.releases(json)
        assertEquals(1, releases.size)
        val release = releases.single()
        assertEquals("app-v1.9.8", release.tag)
        assertEquals("https://example/arm", release.url)
        assertEquals(97L, release.size)
        assertEquals(hex, release.sha256)
        assertEquals("notes", release.notes)
        assertEquals(listOf(1, 9, 8), release.version)
    }

    @Test
    fun `the newest app wins and an older one is never offered`() {
        val json = """
            [
              {"tag_name":"app-v1.9.6","assets":[{"name":"app-release.apk","browser_download_url":"https://example/6","size":1}]},
              {"tag_name":"app-v1.9.10","assets":[{"name":"app-release.apk","browser_download_url":"https://example/10","size":1}]},
              {"tag_name":"app-v1.9.9","assets":[{"name":"app-release.apk","browser_download_url":"https://example/9","size":1}]}
            ]
        """.trimIndent()
        val releases = AppUpdater.releases(json)

        // 1.9.10, not 1.9.9: string order would have picked the wrong one.
        assertEquals("app-v1.9.10", AppUpdater.newest(releases, null)?.tag)
        assertEquals(
            "a newer release was not offered to an older install",
            "app-v1.9.10",
            AppUpdater.newest(releases, listOf(1, 9, 7))?.tag,
        )
        assertTrue(
            "the installed version was offered back to itself",
            AppUpdater.newest(releases, listOf(1, 9, 10)) == null,
        )
        assertTrue(
            "an older release was offered over a newer install",
            AppUpdater.newest(releases, listOf(2, 0, 0)) == null,
        )
    }

    @Test
    fun `an older release than the install is never the answer`() {
        val json = """
            [{"tag_name":"app-v1.9.5","assets":[{"name":"app-release.apk","browser_download_url":"https://example/5","size":1}]}]
        """.trimIndent()
        assertNull(AppUpdater.newest(AppUpdater.releases(json), listOf(1, 9, 7)))
        assertTrue(AppUpdater.releases("[]").isEmpty())
    }
}
