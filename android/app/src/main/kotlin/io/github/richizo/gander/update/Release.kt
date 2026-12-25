package io.github.richizo.gander.update

import org.json.JSONException
import org.json.JSONObject

const val REPOSITORY = "richizo/gladstone-gander"
const val APK_NAME = "app-release.apk"
private const val MAX_APK_BYTES = 50L * 1024 * 1024
private const val MAX_NOTES = 4000
private const val MAX_BODY = 64 * 1024
private val htmlComment = Regex("""<!--[\s\S]*?(-->|$)""")

private val tagPattern = Regex("""v([0-9]{1,4}\.[0-9]{1,4}\.[0-9]{1,4})""")
private val digestPattern = Regex("""sha256:([0-9a-f]{64})""")

// controles, marcas de direção e caracteres invisíveis que poderiam disfarçar o texto
private val unsafe = Regex("""[\u0000-\u0009\u000B-\u001F\u007F-\u009F\u061C\u200B-\u200F\u2028-\u202E\u2060-\u2069\u00AD\uFEFF]""")

data class Release(val version: String, val notes: String, val size: Long, val sha256: String)

/** O endereço do APK nunca vem da resposta: é montado a partir da versão validada. */
fun parseRelease(json: String): Release? = try {
    read(JSONObject(json))
} catch (_: JSONException) {
    null
}

private fun read(release: JSONObject): Release? {
    if (release.getBoolean("draft") || release.getBoolean("prerelease")) return null
    val version = tagPattern.matchEntire(release.getString("tag_name"))?.groupValues?.get(1) ?: return null
    val assets = release.getJSONArray("assets")
    val asset = (0 until assets.length()).map(assets::getJSONObject).singleOrNull { it.getString("name") == APK_NAME }
        ?: return null
    if (asset.getString("state") != "uploaded") return null
    val size = asset.getLong("size")
    if (size !in 1..MAX_APK_BYTES) return null
    val sha256 = digestPattern.matchEntire(asset.getString("digest"))?.groupValues?.get(1) ?: return null
    return Release(version, plainNotes(release.optString("body")), size, sha256)
}

private fun plainNotes(body: String) = body
    .take(MAX_BODY)
    .replace(htmlComment, "")
    .substringBefore("## Verify the Android APK")
    .lines()
    .filterNot { it.startsWith("**Full Changelog**") }
    .joinToString("\n")
    .replace(unsafe, "")
    .trim()
    .take(MAX_NOTES)

fun isNewer(candidate: String, installed: String): Boolean {
    val new = numbers(candidate) ?: return false
    val old = numbers(installed) ?: return false
    return new.zip(old).firstOrNull { (a, b) -> a != b }?.let { (a, b) -> a > b } ?: false
}

private fun numbers(version: String) =
    version.split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 }
