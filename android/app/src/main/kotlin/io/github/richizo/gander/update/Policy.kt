package io.github.richizo.gander.update

data class ApkInfo(val packageName: String, val versionName: String, val versionCode: Long, val signer: String?)

private const val DAY_MS = 24 * 60 * 60 * 1000L

/** Motivo para não instalar, ou null se o APK é a atualização esperada. */
fun rejection(archive: ApkInfo, installed: ApkInfo, release: Release): String? = when {
    archive.packageName != installed.packageName -> "O APK é de outro app."
    archive.versionName != release.version || archive.versionCode <= installed.versionCode ->
        "O APK não é a versão nova anunciada."
    installed.signer == null || archive.signer != installed.signer -> "A assinatura do APK é diferente."
    else -> null
}

// data no futuro (relógio corrigido) conta como vencida
fun isDue(now: Long, last: Long) = now - last !in 0 until DAY_MS
