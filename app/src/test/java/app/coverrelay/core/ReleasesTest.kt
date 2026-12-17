package app.coverrelay.core

import org.junit.Assert.*
import org.junit.Test

class ReleasesTest {
    private fun release(tag: String, pre: Boolean = false, draft: Boolean = false, file: String = "CoverRelay.apk") =
        """{"tag_name":"$tag","prerelease":$pre,"draft":$draft,"assets":[{"name":"$file","browser_download_url":"https://x/$tag"}]}"""
    private fun newest(current: String, vararg releases: String) = Releases.newest(releases.joinToString(",", "[", "]"), current)?.version

    @Test fun numbersAreComparedAsNumbers() {
        assertTrue(Releases.newer("0.4.10-beta", "0.4.9-beta"))
        assertFalse(Releases.newer("0.4.4-beta", "0.4.4-beta"))
        assertFalse(Releases.newer("0.4.4-beta", "0.5"))
        assertTrue(Releases.newer("0.5.0", "0.5.0-beta"))
        assertFalse(Releases.newer("0.5.0-beta", "0.5.0"))
    }

    @Test fun picksTheNewestWhateverTheOrder() =
        assertEquals("0.10.0-beta", newest("0.4.4-beta", release("v0.5.0-beta", pre = true), release("v0.10.0-beta", pre = true), release("v0.9.0-beta", pre = true)))

    @Test fun onlyTestVersionsGetPreReleases() {
        assertNull(newest("1.0.0", release("v1.1.0-beta", pre = true)))
        assertEquals("1.1.0", newest("1.0.0", release("v1.2.0-beta", pre = true), release("v1.1.0")))
    }

    @Test fun skipsDraftsAndReleasesWithoutAnApk() =
        assertNull(newest("0.4.4-beta", release("v0.6.0", draft = true), release("v0.5.0", file = "notes.txt")))
}
