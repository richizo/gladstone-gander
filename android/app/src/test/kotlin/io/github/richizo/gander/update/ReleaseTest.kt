package io.github.richizo.gander.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val digest = "a".repeat(64)

fun releaseJson(
    tag: String = "v1.2.3",
    draft: Boolean = false,
    prerelease: Boolean = false,
    name: String = "app-release.apk",
    state: String = "uploaded",
    size: Long = 10,
    hash: String = "sha256:$digest",
    body: String = "Novidade",
) = """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"body":"$body",
    "assets":[{"name":"$name","state":"$state","size":$size,"digest":"$hash",
    "browser_download_url":"https://evil.example/app.apk"}]}"""

class ReleaseTest {
    @Test
    fun readsAPublishedRelease() {
        assertEquals(Release("1.2.3", "Novidade", 10, digest), parseRelease(releaseJson()))
    }

    @Test
    fun refusesAnythingThatIsNotACompleteRelease() {
        listOf(
            releaseJson(draft = true),
            releaseJson(prerelease = true),
            releaseJson(tag = "v1.2"),
            releaseJson(tag = "v1.2.3/../x"),
            releaseJson(name = "outro.apk"),
            releaseJson(state = "starter"),
            releaseJson(size = 0),
            releaseJson(size = 500_000_000),
            releaseJson(hash = "md5:abc"),
            "[]",
            "não é json",
        ).forEach { assertNull(it, parseRelease(it)) }
    }

    @Test
    fun keepsNotesPlainAndWithoutTheVerificationSteps() {
        val notes = parseRelease(
            releaseJson(body = """Corrige X\u202e\n**Full Changelog**: https://x\n\n## Verify the Android APK\ngh attestation"""),
        )?.notes
        assertEquals("Corrige X", notes)
    }

    @Test
    fun dropsTheGeneratedHtmlComment() {
        val body = """<!-- Release notes generated using configuration in .github/release.yml at v1.2.3 -->\n\n\n\n**Full Changelog**: https://x"""
        assertEquals("", parseRelease(releaseJson(body = body))?.notes)
    }

    @Test
    fun comparesVersionsByNumber() {
        assertTrue(isNewer("0.10.0", "0.9.9"))
        assertTrue(isNewer("1.0.0", "0.9.9"))
        assertFalse(isNewer("0.4.0", "0.4.0"))
        assertFalse(isNewer("0.3.9", "0.4.0"))
        assertFalse(isNewer("lixo", "0.4.0"))
    }
}
