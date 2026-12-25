package io.github.richizo.gander.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.richizo.gander.data.Settings
import io.github.richizo.gander.update.Release
import io.github.richizo.gander.update.ReleaseClient
import io.github.richizo.gander.update.UpdateException
import io.github.richizo.gander.update.install
import io.github.richizo.gander.update.installedVersion
import io.github.richizo.gander.update.isNewer
import java.io.File
import io.github.richizo.gander.update.isDue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// vive com o processo: trocar de tela ou recriar a activity não perde a versão achada nem duplica o download
object Updater {
    private val scope = MainScope()
    private var loaded = false
    private lateinit var context: Context
    private lateinit var settings: Settings

    var automatic by mutableStateOf(false)
        private set
    var available by mutableStateOf<Release?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    fun load(source: Context) {
        if (loaded) return
        context = source.applicationContext
        settings = Settings(context)
        automatic = settings.autoUpdate
        loaded = true
    }

    fun setAutomaticCheck(enabled: Boolean) {
        automatic = enabled
        settings.autoUpdate = enabled
        if (enabled) check()
    }

    fun checkIfDue() {
        if (!automatic) return
        // o Android pode encerrar o app ao conceder a permissão de instalar; a versão achada volta
        val lost = available == null && isNewer(settings.foundVersion, installedVersion(context))
        if (lost || isDue(System.currentTimeMillis(), settings.lastUpdateCheck)) check()
    }

    fun check() = run("Procurando…") {
        val latest = withContext(Dispatchers.IO) { ReleaseClient().latest() }
        // só depois da resposta, para uma falha de rede não adiar a procura em um dia
        settings.lastUpdateCheck = System.currentTimeMillis()
        available = latest.takeIf { isNewer(it.version, installedVersion(context)) }
        settings.foundVersion = available?.version.orEmpty()
        message = if (available == null) "Você já tem a versão mais nova." else null
    }

    fun update(release: Release) = run("Baixando…") {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val uri = Uri.fromParts("package", context.packageName, null)
            context.startActivity(Intent(ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            message = "Permita que o Gander instale apps, volte e toque em Baixar de novo."
            return@run
        }
        withContext(Dispatchers.IO) {
            val apk = File(context.cacheDir, "update.apk")
            try {
                ReleaseClient().download(release, apk)
                install(context, release, apk)
            } finally {
                apk.delete()
            }
        }
        message = "Confirme a instalação. Se a tela não abriu, toque em Baixar de novo."
    }

    private fun run(progress: String, block: suspend CoroutineScope.() -> Unit) {
        if (busy) return
        busy = true
        message = progress
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateException) {
                message = e.message
            } catch (e: Exception) {
                // uma falha aqui não pode derrubar o processo, que também captura os avisos
                message = "Não foi possível atualizar (${e.javaClass.simpleName})."
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun rememberUpdater(): Updater {
    val context = LocalContext.current
    val updater = remember { Updater.apply { load(context) } }
    LifecycleResumeEffect(Unit) {
        updater.checkIfDue()
        onPauseOrDispose {}
    }
    return updater
}

@Composable
fun UpdateCard(updater: Updater) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Atualização · versão ${remember { installedVersion(context) }}", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Procurar no GitHub ao abrir o app (1x por dia)", Modifier.weight(1f))
                Switch(updater.automatic, onCheckedChange = updater::setAutomaticCheck)
            }
            updater.message?.let { Text(it) }
            val release = updater.available
            if (release == null) {
                OutlinedButton(onClick = updater::check, enabled = !updater.busy) { Text("Procurar agora") }
            } else {
                Text("Versão ${release.version} disponível")
                if (release.notes.isNotEmpty()) Text(release.notes, style = MaterialTheme.typography.bodySmall)
                Button(onClick = { updater.update(release) }, enabled = !updater.busy) { Text("Baixar e instalar") }
            }
        }
    }
}
