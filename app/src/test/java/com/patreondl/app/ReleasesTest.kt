package com.patreondl.app

import com.patreondl.app.update.Releases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasesTest {
    @Test
    fun readsTheApkOfARelease() {
        val release = Releases.parse(
            """
            {"tag_name":"v0.3.0","assets":[
              {"name":"notes.txt","browser_download_url":"https://github.com/n"},
              {"name":"PatreonDL-0.3.0.apk","size":42,"digest":"sha256:ABCD","browser_download_url":"https://github.com/a.apk"}]}
            """,
        )!!
        assertEquals("0.3.0", release.version)
        assertEquals("https://github.com/a.apk", release.apkUrl)
        assertEquals(42L, release.size)
        assertEquals("abcd", release.sha256)
    }

    @Test
    fun releaseWithoutApkIsIgnored() {
        assertNull(Releases.parse("""{"tag_name":"v1","assets":[]}"""))
    }

    @Test
    fun versionsAreComparedByNumber() {
        assertTrue(Releases.isNewer("0.10.0", "0.9.9"))
        assertTrue(Releases.isNewer("1.0", "0.9.9"))
        assertTrue(Releases.isNewer("0.3.0.1", "0.3.0"))
        assertFalse(Releases.isNewer("0.3.0", "0.3.0"))
        assertFalse(Releases.isNewer("0.2.9", "0.3.0"))
    }
}
