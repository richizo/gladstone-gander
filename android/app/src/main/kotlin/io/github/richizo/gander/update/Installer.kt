package io.github.richizo.gander.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import java.io.File
import java.io.IOException
import java.security.MessageDigest

fun installedVersion(context: Context) =
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

/** Só chama o instalador do sistema para um APK mais novo e assinado pela mesma chave. */
fun install(context: Context, release: Release, apk: File) {
    verify(context, release, apk)
    val installer = context.packageManager.packageInstaller
    installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
    params.setAppPackageName(context.packageName)
    params.setSize(release.size)
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
        params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
    }
    try {
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            var committed = false
            try {
                // o hash é refeito na cópia: o sistema recebe exatamente o que foi conferido
                val digest = MessageDigest.getInstance("SHA-256")
                session.openWrite("base.apk", 0, release.size).use { out ->
                    apk.inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            digest.update(buffer, 0, count)
                            out.write(buffer, 0, count)
                        }
                    }
                    session.fsync(out)
                }
                if (digest.hex() != release.sha256) throw UpdateException("O arquivo mudou antes da instalação.")
                // mutável porque o sistema preenche o resultado; o destino é explícito e não exportado
                val status = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, InstallStatusReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
                )
                session.commit(status.intentSender)
                committed = true
            } finally {
                if (!committed) session.abandon()
            }
        }
    } catch (_: IOException) {
        throw UpdateException("Não foi possível preparar a instalação. Há espaço livre?")
    }
}

private fun verify(context: Context, release: Release, apk: File) {
    val packages = context.packageManager
    val flags = PackageManager.GET_SIGNING_CERTIFICATES
    val archive = packages.getPackageArchiveInfo(apk.path, flags) ?: throw UpdateException("APK ilegível.")
    val installed = packages.getPackageInfo(context.packageName, flags)
    rejection(archive.summary(), installed.summary(), release)?.let { throw UpdateException(it) }
}

private fun PackageInfo.summary() = ApkInfo(
    packageName = packageName,
    versionName = versionName.orEmpty(),
    versionCode = longVersionCode,
    signer = signingInfo?.takeUnless { it.hasMultipleSigners() }?.apkContentsSigners?.singleOrNull()?.toCharsString(),
)
