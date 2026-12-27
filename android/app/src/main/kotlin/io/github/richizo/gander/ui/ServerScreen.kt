package io.github.richizo.gander.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.richizo.gander.data.AppDatabase
import io.github.richizo.gander.data.SendStatus
import io.github.richizo.gander.data.Settings
import io.github.richizo.gander.send.DeviceKeys
import io.github.richizo.gander.send.changesServer
import io.github.richizo.gander.send.explainSendError
import io.github.richizo.gander.send.formError
import io.github.richizo.gander.send.renewToken
import io.github.richizo.gander.send.saveServer
import io.github.richizo.gander.send.scheduleSend
import io.github.richizo.gander.send.serverOrigin
import io.github.richizo.gander.send.usesPlainHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ServerScreen(modifier: Modifier) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    val counts by remember { dao.sendCounts() }.collectAsStateWithLifecycle(emptyList())

    var address by rememberSaveable { mutableStateOf(settings.serverUrl) }
    var encrypt by rememberSaveable { mutableStateOf(settings.encrypt) }
    var serverKey by rememberSaveable { mutableStateOf(settings.serverKey) }
    var saved by remember { mutableStateOf(settings.serverUrl) }
    var version by remember { mutableIntStateOf(0) }
    var changing by remember { mutableStateOf<Int?>(null) }
    var renewing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        version++
        onPauseOrDispose {}
    }
    val lastError by remember { settings.sendErrors() }.collectAsStateWithLifecycle("")
    // a primeira chave demora a ser gerada no Keystore
    val registration by produceState<Result<Pair<String, String>>?>(null, saved, version) {
        value = if (saved.isEmpty()) null else withContext(Dispatchers.IO) { runCatching { DeviceKeys.registration(settings) } }
    }

    fun save(keepPending: Boolean) {
        // o que vale é o que estava na tela no clique
        val form = Triple(address.trim(), encrypt, serverKey)
        changing = null
        saving = true
        scope.launch {
            withContext(Dispatchers.IO) { saveServer(context, form.first, form.second, form.third, keepPending) }
            saved = form.first
            saving = false
            version++
        }
    }

    val error = formError(address, encrypt, serverKey)
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Servidor (opcional)", style = MaterialTheme.typography.titleLarge)
        Text("O app funciona sem servidor. Com um endereço salvo, os campos lidos de cada aviso novo são enviados; o texto do aviso não.")
        OutlinedTextField(
            address,
            { address = it },
            Modifier.fillMaxWidth(),
            label = { Text("Endereço (vazio desliga; a fila fica guardada)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        )
        if (usesPlainHttp(address)) {
            Text(
                "⚠ Sem HTTPS, quem estiver na rede pode ler o token e os dados, e fingir a resposta do servidor. " +
                    "A cifra extra esconde os dados, mas não o token.",
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(
            Modifier.fillMaxWidth().toggleable(encrypt, role = Role.Switch) { encrypt = it },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Cifra extra")
            Switch(encrypt, onCheckedChange = null)
        }
        if (encrypt) {
            OutlinedTextField(
                serverKey,
                { serverKey = it },
                Modifier.fillMaxWidth(),
                label = { Text("Chave pública do servidor") },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            )
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
        Button(
            onClick = {
                if (changesServer(settings.tokenOrigin, serverOrigin(address))) {
                    scope.launch { changing = withContext(Dispatchers.IO) { dao.pendingCount() } }
                } else {
                    save(keepPending = true)
                }
            },
            enabled = error == null && !saving,
        ) { Text(if (saving) "Salvando…" else "Salvar") }

        val edited = address.trim() != saved
        if (edited) Text("Alterações ainda não salvas.", style = MaterialTheme.typography.bodySmall)
        // o código de um endereço ainda não salvo pode deixar de valer ao salvar
        registration?.takeUnless { edited || saving }?.onSuccess { (code, fingerprint) ->
            Text("Cadastro do celular", style = MaterialTheme.typography.titleMedium)
            Text("No computador do servidor, rode bun run cadastrar com o código e compare a conferência.")
            SelectionContainer {
                Text("Conferência: $fingerprint", style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
            }
            OutlinedButton(onClick = { share(context, code) }) { Text("Compartilhar código de cadastro") }
            TextButton(onClick = { renewing = true }) { Text("Gerar novo cadastro") }
        }?.onFailure {
            Text("Não consegui ler a chave do aparelho (${it.javaClass.simpleName}).", color = MaterialTheme.colorScheme.error)
        }

        if (saved.isNotEmpty()) {
            val total = counts.associate { it.status to it.total }
            Text(
                "${total[SendStatus.SENT] ?: 0} enviados · ${total[SendStatus.PENDING] ?: 0} na fila · " +
                    "${total[SendStatus.REJECTED] ?: 0} recusados",
            )
            if (lastError.isNotEmpty()) Text(explainSendError(lastError), color = MaterialTheme.colorScheme.error)
            if ((total[SendStatus.PENDING] ?: 0) > 0) {
                TextButton(onClick = { scope.launch(Dispatchers.IO) { scheduleSend(context) } }) { Text("Tentar agora") }
            }
        }
    }

    changing?.let { queued ->
        AlertDialog(
            onDismissRequest = { changing = null },
            title = { Text("Outro servidor") },
            text = {
                val question = if (queued > 0) " Há $queued aviso(s) na fila: enviar ao servidor novo?" else ""
                Text("O celular precisará ser cadastrado de novo.$question")
            },
            confirmButton = {
                TextButton(onClick = { save(keepPending = true) }) { Text(if (queued > 0) "Enviar ao novo" else "Trocar") }
            },
            dismissButton = {
                if (queued > 0) {
                    TextButton(onClick = { save(keepPending = false) }) { Text("Descartar a fila") }
                } else {
                    TextButton(onClick = { changing = null }) { Text("Cancelar") }
                }
            },
        )
    }

    if (renewing) {
        AlertDialog(
            onDismissRequest = { renewing = false },
            title = { Text("Gerar novo cadastro?") },
            text = { Text("O envio para até o código novo ser cadastrado no servidor.") },
            confirmButton = {
                TextButton(onClick = {
                    renewing = false
                    scope.launch {
                        withContext(Dispatchers.IO) { renewToken(context) }
                        version++
                    }
                }) { Text("Gerar") }
            },
            dismissButton = { TextButton(onClick = { renewing = false }) { Text("Cancelar") } },
        )
    }
}

private fun share(context: Context, code: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code)
    context.startActivity(Intent.createChooser(send, "Código de cadastro"))
}
