package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

        val releases = AppUpdater.releases(json, listOf("arm64-v8a"))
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
        val releases = AppUpdater.releases(json, listOf("arm64-v8a"))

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
    fun `the apk offered is the one the phone can run`() {
        val hex = "ae3ba732e224b226a9427544ed6f0c097a01bd7a2c625127df617cff1bcdeb89"
        val json = """
            [{"tag_name":"app-v1.9.9","assets":[
              {"name":"app-release.apk","browser_download_url":"https://example/arm","size":97,"digest":"sha256:$hex"},
              {"name":"app-release-x86_64.apk","browser_download_url":"https://example/x86","size":98,"digest":"sha256:$hex"}
            ]}]
        """.trimIndent()

        val arm = AppUpdater.releases(json, listOf("arm64-v8a", "armeabi-v7a")).single()
        assertEquals("app-release.apk", arm.asset)
        assertEquals("https://example/arm", arm.url)
        assertEquals("arm64-v8a", AppUpdater.abiOf(arm.asset))

        val x86 = AppUpdater.releases(json, listOf("x86_64", "x86")).single()
        assertEquals("app-release-x86_64.apk", x86.asset)
        assertEquals("https://example/x86", x86.url)
        assertEquals(98L, x86.size)
        assertEquals("x86_64", AppUpdater.abiOf(x86.asset))
    }

    @Test
    fun `a release carrying only the other abi still offers that one`() {
        val hex = "ae3ba732e224b226a9427544ed6f0c097a01bd7a2c625127df617cff1bcdeb89"
        val armOnly = """
            [{"tag_name":"app-v1.9.9","assets":[
              {"name":"app-release.apk","browser_download_url":"https://example/arm","size":97,"digest":"sha256:$hex"}
            ]}]
        """.trimIndent()
        // A present-but-other-ABI APK beats no update at all; the package manager
        // refuses it cleanly, and the sheet still shows what was found.
        val picked = AppUpdater.releases(armOnly, listOf("x86_64")).single()
        assertEquals("app-release.apk", picked.asset)
    }

    @Test
    fun `dismissed releases are a set, not one tag`() {
        assertEquals(setOf("app-v1.9.13"), AppUpdater.dismissedOf("app-v1.9.13"))
        assertEquals(
            setOf("app-v1.9.13", "app-v1.9.14"),
            AppUpdater.dismissedOf("app-v1.9.13\napp-v1.9.14"),
        )
        assertTrue(AppUpdater.dismissedOf("").isEmpty())
        assertTrue(AppUpdater.dismissedOf("  \n\n ").isEmpty())
        // Dismissing the second must not forget the first.
        val both = AppUpdater.dismissedOf("app-v1.9.13") + "app-v1.9.14"
        assertTrue("the first dismissal was forgotten", "app-v1.9.13" in both)
    }

    @Test
    fun `the channel is asked again only after the interval`() {
        val now = 10_000_000_000L
        val minute = 60 * 1000L
        assertTrue("a first ask was throttled", AppUpdater.shouldRecheck(0, now))
        assertFalse("an ask inside the interval happened", AppUpdater.shouldRecheck(now - 5 * minute, now))
        assertTrue("an ask past the interval was skipped", AppUpdater.shouldRecheck(now - 16 * minute, now))
        // A clock that jumped backwards must not silence the channel forever.
        assertTrue(AppUpdater.shouldRecheck(now + 60 * minute, now))
    }

    @Test
    fun `a transfer that goes quiet is stalled, not busy`() {
        val now = 10_000_000L
        assertFalse("a fresh transfer was called stalled", AppUpdater.stalled(now - 5_000, now))
        assertTrue("30 s of silence was not stalled", AppUpdater.stalled(now - 30_000, now))
        assertFalse("a transfer that never started was called stalled", AppUpdater.stalled(0, now))
    }

    @Test
    fun `the rate counts only the bytes this attempt moved`() {
        // A resumed transfer starts at 14 MB; 2 MB moved in 4 s is 500 KB/s, not
        // 4 MB/s with the prefix counted in.
        assertEquals(500_000L, AppUpdater.transferRate(16_000_000, 14_000_000, 4_000))
        assertEquals("nothing moved yet", 0L, AppUpdater.transferRate(14_000_000, 14_000_000, 4_000))
        assertEquals("no time passed", 0L, AppUpdater.transferRate(16_000_000, 14_000_000, 0))
        // The first half second is a burst; extrapolating it read 2.6 MB/s on a
        // link doing 286 KB/s, so a young attempt reports no rate at all.
        assertEquals("a burst was reported as a rate", 0L, AppUpdater.transferRate(15_000_000, 14_000_000, 500))
        assertEquals("a young attempt was reported", 0L, AppUpdater.transferRate(15_000_000, 14_000_000, 2_999))
        assertEquals(1_000_000L, AppUpdater.transferRate(17_000_000, 14_000_000, 3_000))
    }

    @Test
    fun `silenced releases are named oldest first`() {
        assertEquals("1.9.13, 1.9.15", AppUpdater.silencedLine(setOf("app-v1.9.15", "app-v1.9.13")))
        assertEquals("1.9.2, 1.9.10", AppUpdater.silencedLine(setOf("app-v1.9.10", "app-v1.9.2")))
        assertEquals("", AppUpdater.silencedLine(emptySet()))
    }

    @Test
    fun `only an apk newer than the install is an update`() {
        assertTrue("a higher versionCode was refused", AppUpdater.newerThan(30, 29))
        assertFalse("the same versionCode was accepted", AppUpdater.newerThan(29, 29))
        assertFalse("a lower versionCode was accepted", AppUpdater.newerThan(28, 29))
    }

    @Test
    fun `a progress line says how much, how fast and how long`() {
        assertEquals("a size in MB", "93.7 MB", AppUpdater.size(98_280_832))
        assertEquals("a size in KB", "812 KB", AppUpdater.size(831_488))
        assertEquals("a zero size", "0 B", AppUpdater.size(0))
        assertEquals(
            "a full line",
            "34.2 MB of 93.7 MB at 320 KB/s - 3 min left",
            AppUpdater.progressLine(35_861_708, 98_280_832, 327_680),
        )
        assertEquals(
            "an unknown total and rate still reports what is held",
            "1.0 MB",
            AppUpdater.progressLine(1_048_576, 0, 0),
        )
        assertEquals("an unknown rate makes no estimate", "", AppUpdater.remaining(50_000_000, 0))
        assertEquals("a fast tail", "under a minute left", AppUpdater.remaining(1_000_000, 500_000))
        assertEquals("an hour plus", "over an hour left", AppUpdater.remaining(4_000_000_000, 500_000))
    }

    @Test
    fun `a resumed download starts where it stopped`() {
        assertEquals(0L, AppUpdater.resumeFrom(0, 98_000_000))
        assertEquals(34_000_000L, AppUpdater.resumeFrom(34_000_000, 98_000_000))
        assertEquals("a complete part was resumed", 0L, AppUpdater.resumeFrom(98_000_000, 98_000_000))
        assertEquals("a part longer than the file was resumed", 0L, AppUpdater.resumeFrom(120_000_000, 98_000_000))
        assertEquals("an unknown total stopped a resume", 1000L, AppUpdater.resumeFrom(1000, 0))
        assertEquals(0L, AppUpdater.resumeFrom(-5, 98_000_000))
    }

    @Test
    fun `a partial download carries the version it belongs to`() {
        assertEquals(listOf(1, 9, 13), AppUpdater.versionOf("update-1.9.13.apk.part"))
        assertEquals(listOf(1, 9, 13), AppUpdater.versionOf("update-1.9.13.apk"))
        assertNull(AppUpdater.versionOf("update-1.9.13.txt.part"))
        assertNull(AppUpdater.versionOf("notes-1.9.13.apk"))
    }

    @Test
    fun `an apk older than the install can never be installed again`() {
        val now = 10_000_000_000L
        val hour = 60 * 60 * 1000L
        val installed = listOf(1, 9, 11)
        val cached = listOf(
            // Stale by version: Android refuses a downgrade, so these are garbage
            // however recently they were written. This is the case the age-only
            // rule got wrong - two updates inside an hour left 282 MB on the phone.
            "update-1.9.9.apk" to now - 52 * 60 * 1000L,
            "update-1.9.10.apk" to now - 26 * 60 * 1000L,
            // A partial for a version that can never be installed is garbage too.
            "update-1.9.9.apk.part" to now - 30 * 60 * 1000L,
            // The one the installer may still be reading.
            "update-1.9.11.apk" to now - 5 * 60 * 1000L,
            // An update in flight is never touched.
            "update-1.9.12.apk" to now - 30 * 60 * 1000L,
            // Not ours.
            "engine-download.tar.gz" to now - 90 * 60 * 1000L,
            "open-1.9.9.apk" to now - 90 * 60 * 1000L,
        )
        assertEquals(
            listOf("update-1.9.9.apk", "update-1.9.10.apk", "update-1.9.9.apk.part"),
            AppUpdater.prunable(cached, installed, now),
        )
        // The installed version's own APK goes once it is past the grace.
        assertEquals(
            listOf("update-1.9.11.apk"),
            AppUpdater.prunable(listOf("update-1.9.11.apk" to now - 2 * hour), installed, now),
        )
        // An unknown install falls back to age alone, and nothing is new enough
        // to be pruned when everything is fresh.
        assertEquals(
            listOf("update-1.0.0.apk"),
            AppUpdater.prunable(listOf("update-1.0.0.apk" to now - 2 * hour), emptyList(), now),
        )
        assertTrue(
            AppUpdater.prunable(listOf("update-2.0.0.apk" to now - 1000L), emptyList(), now).isEmpty(),
        )
        assertTrue(AppUpdater.prunable(emptyList(), installed, now).isEmpty())
    }

    @Test
    fun `only update apk names carry a version`() {
        assertEquals(listOf(1, 9, 11), AppUpdater.versionOf("update-1.9.11.apk"))
        assertNull(AppUpdater.versionOf("open-1.9.11.apk"))
        assertNull(AppUpdater.versionOf("update-1.9.11.txt"))
        assertNull(AppUpdater.versionOf("engine-download.tar.gz"))
    }

    @Test
    fun `the installer is named, not chosen`() {
        // A real phone answers ACTION_VIEW for an APK with file managers, Termux
        // and App Manager too. The installer is the only right answer.
        assertEquals(
            "com.google.android.packageinstaller",
            AppUpdater.installerPackage(
                listOf("com.termux", "com.google.android.packageinstaller", "io.github.muntashirakon.AppManager"),
            ),
        )
        assertEquals(
            "com.android.packageinstaller",
            AppUpdater.installerPackage(listOf("com.android.packageinstaller", "com.termux")),
        )
        // A vendor build that still calls itself a package installer.
        assertEquals(
            "com.miui.packageinstaller",
            AppUpdater.installerPackage(listOf("com.termux", "com.miui.packageinstaller")),
        )
        // Nothing claims to install; the chooser is the honest result.
        assertNull(AppUpdater.installerPackage(listOf("com.termux", "io.github.muntashirakon.AppManager")))
    }

    @Test
    fun `an older release than the install is never the answer`() {
        val json = """
            [{"tag_name":"app-v1.9.5","assets":[{"name":"app-release.apk","browser_download_url":"https://example/5","size":1}]}]
        """.trimIndent()
        assertNull(AppUpdater.newest(AppUpdater.releases(json, listOf("arm64-v8a")), listOf(1, 9, 7)))
        assertTrue(AppUpdater.releases("[]", listOf("arm64-v8a")).isEmpty())
    }
}
