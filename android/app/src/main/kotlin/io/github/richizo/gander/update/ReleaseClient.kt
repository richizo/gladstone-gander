package io.github.richizo.gander.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class UpdateException(message: String) : Exception(message)

private val apiHosts = setOf("api.github.com")
private val downloadHosts = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
private const val TIMEOUT_MS = 15_000
private const val DEADLINE_MS = 15 * 60_000L
private const val MAX_JSON_BYTES = 1024 * 1024L
private const val MAX_REDIRECTS = 3

class ReleaseClient(private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }) {
    fun latest(): Release = request("https://api.github.com/repos/$REPOSITORY/releases/latest", apiHosts) { body ->
        val json = ByteArrayOutputStream()
        copy(body, MAX_JSON_BYTES) { bytes, count -> json.write(bytes, 0, count) }
        parseRelease(json.toString("UTF-8")) ?: throw UpdateException("Resposta inesperada do GitHub.")
    }

    fun download(release: Release, target: File) {
        var complete = false
        try {
            val url = "https://github.com/$REPOSITORY/releases/download/v${release.version}/$APK_NAME"
            request(url, downloadHosts) { body ->
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                target.outputStream().use { out ->
                    copy(body, release.size) { bytes, count ->
                        out.write(bytes, 0, count)
                        digest.update(bytes, 0, count)
                        total += count
                    }
                }
                if (total != release.size || digest.hex() != release.sha256) {
                    throw UpdateException("O arquivo baixado não confere com o publicado.")
                }
            }
            complete = true
        } finally {
            if (!complete) target.delete()
        }
    }

    // os redirecionamentos são seguidos à mão para que cada endereço seja conferido
    private fun <T> request(start: String, hosts: Set<String>, read: (InputStream) -> T): T {
        try {
            var url = URL(start)
            repeat(MAX_REDIRECTS + 1) {
                requireAllowed(url, hosts)
                val connection = connect(url)
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = TIMEOUT_MS
                    connection.readTimeout = TIMEOUT_MS
                    connection.setRequestProperty("User-Agent", "gander")
                    when (val status = connection.responseCode) {
                        200 -> return connection.inputStream.use(read)
                        301, 302, 303, 307, 308 ->
                            url = URL(url, connection.getHeaderField("Location") ?: throw UpdateException("Redirecionamento inválido."))
                        else -> throw UpdateException("O GitHub respondeu $status. Tente mais tarde.")
                    }
                } finally {
                    connection.disconnect()
                }
            }
            throw UpdateException("Redirecionamentos demais.")
        } catch (_: IOException) {
            throw UpdateException("Falha de conexão ou de armazenamento.")
        }
    }

    private fun requireAllowed(url: URL, hosts: Set<String>) {
        val allowed = url.protocol == "https" && url.host in hosts && url.userInfo == null && url.port in setOf(-1, 443)
        if (!allowed) throw UpdateException("Endereço de atualização não permitido.")
    }

    private fun copy(input: InputStream, limit: Long, write: (ByteArray, Int) -> Unit) {
        val deadline = System.currentTimeMillis() + DEADLINE_MS
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return
            total += count
            if (total > limit) throw UpdateException("O arquivo é maior que o esperado.")
            if (System.currentTimeMillis() > deadline) throw UpdateException("O download demorou demais.")
            write(buffer, count)
        }
    }
}

fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }
