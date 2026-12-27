package io.github.richizo.gander.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyTest {
    private val release = Release("1.1.0", "", 1, "")
    private val installed = ApkInfo("app", "1.0.0", 1, "chave")
    private val good = ApkInfo("app", "1.1.0", 2, "chave")

    @Test
    fun acceptsOnlyANewerApkWithTheSameSigner() {
        assertNull(rejection(good, installed, release))
        listOf(
            good.copy(packageName = "outro"),
            good.copy(versionName = "1.2.0"),
            good.copy(versionCode = 1),
            good.copy(signer = "outra"),
            good.copy(signer = null),
        ).forEach { assertNotNull(it.toString(), rejection(it, installed, release)) }
        assertNotNull(rejection(good.copy(signer = null), installed.copy(signer = null), release))
    }

    @Test
    fun checksOncePerDayAndRecoversFromAClockSetBack() {
        val day = 24 * 60 * 60 * 1000L
        assertTrue(isDue(now = 10 * day, last = 0))
        assertFalse(isDue(now = 10 * day, last = 10 * day - 1000))
        assertTrue(isDue(now = 10 * day, last = 9 * day - 1000))
        assertTrue(isDue(now = 10 * day, last = 11 * day))
    }

    @Test
    fun onlyTheUpdaterAndTheSenderUseTheNetwork() {
        val network = Regex("""java\.net\.|openConnection|HttpURLConnection|android\.net\.http|WebView|DownloadManager""")
        val offenders = File("src/main/kotlin").walk()
            .filter { it.extension == "kt" && it.parentFile?.name !in setOf("update", "send") && network.containsMatchIn(it.readText()) }
            .map { it.name }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }
}
