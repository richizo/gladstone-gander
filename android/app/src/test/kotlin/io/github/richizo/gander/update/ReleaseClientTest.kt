package io.github.richizo.gander.update

import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private class Reply(url: URL, private val status: Int, private val body: ByteArray, private val location: String?) :
    HttpURLConnection(url) {
    override fun connect() = Unit
    override fun disconnect() = Unit
    override fun usingProxy() = false
    override fun getResponseCode() = status
    override fun getInputStream() = ByteArrayInputStream(body)
    override fun getHeaderField(name: String) = location.takeIf { name.equals("Location", true) }
}

class ReleaseClientTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val apk = "conteudo do apk".toByteArray()
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private val release = Release("1.2.3", "", apk.size.toLong(), sha)
    private val visited = mutableListOf<String>()

    private fun client(redirect: String = "https://release-assets.githubusercontent.com/f", body: ByteArray = apk) =
        ReleaseClient { url ->
            visited += url.toString()
            if (url.host == "github.com") Reply(url, 302, ByteArray(0), redirect) else Reply(url, 200, body, null)
        }

    private fun target() = File(folder.root, "update.apk")

    @Test
    fun downloadsFromAUrlBuiltFromTheVersion() {
        client().download(release, target())
        assertArrayEquals(apk, target().readBytes())
        assertEquals("https://github.com/richizo/gladstone-gander/releases/download/v1.2.3/app-release.apk", visited.first())
    }

    @Test
    fun refusesRedirectsOutsideGitHubOrWithoutTls() {
        listOf(
            "https://evil.example/f",
            "http://release-assets.githubusercontent.com/f",
            "https://user@release-assets.githubusercontent.com/f",
            "https://release-assets.githubusercontent.com:8443/f",
        ).forEach {
            assertThrows(it, UpdateException::class.java) { client(redirect = it).download(release, target()) }
        }
    }

    @Test
    fun deletesAFileThatDoesNotMatch() {
        listOf("conteudo do APK".toByteArray(), apk + 1, apk.copyOf(3)).forEach {
            assertThrows(UpdateException::class.java) { client(body = it).download(release, target()) }
            assertFalse(target().exists())
        }
    }

    @Test
    fun readsTheLatestReleaseFromTheApi() {
        val client = ReleaseClient { url -> visited += url.toString(); Reply(url, 200, releaseJson().toByteArray(), null) }
        assertEquals("1.2.3", client.latest().version)
        assertEquals("https://api.github.com/repos/richizo/gladstone-gander/releases/latest", visited.single())
    }

    @Test
    fun reportsAnErrorStatusAndAHugeAnswer() {
        assertThrows(UpdateException::class.java) { ReleaseClient { Reply(it, 403, ByteArray(0), null) }.latest() }
        assertThrows(UpdateException::class.java) { ReleaseClient { Reply(it, 200, ByteArray(2_000_000), null) }.latest() }
    }
}
