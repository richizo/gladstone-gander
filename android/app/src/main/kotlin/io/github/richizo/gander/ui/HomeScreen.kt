package io.github.richizo.gander.ui

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
import android.service.notification.NotificationListenerService
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.richizo.gander.R
import io.github.richizo.gander.bank.hasReader
import io.github.richizo.gander.bank.read
import io.github.richizo.gander.bank.summary
import io.github.richizo.gander.capture.PurchaseListenerService
import io.github.richizo.gander.capture.Reason
import io.github.richizo.gander.data.AppDatabase
import io.github.richizo.gander.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(modifier: Modifier, onNavigate: (Screen) -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val captures by remember { dao.captures() }.collectAsStateWithLifecycle(emptyList())
    val discards by remember { dao.discards() }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()

    var hasAccess by remember { mutableStateOf(hasNotificationAccess(context)) }
    var lastConnected by remember { mutableStateOf(0L) }
    var selected by remember { mutableStateOf(Settings(context).allowedApps.size) }
    var batteryUnrestricted by remember { mutableStateOf(isBatteryUnrestricted(context)) }
    var backgroundConfirmed by remember { mutableStateOf(Settings(context).backgroundConfirmed) }
    var confirmDelete by remember { mutableStateOf(false) }
    val updater = rememberUpdater()

    LifecycleResumeEffect(Unit) {
        hasAccess = hasNotificationAccess(context)
        lastConnected = Settings(context).lastConnected
        selected = Settings(context).allowedApps.size
        batteryUnrestricted = isBatteryUnrestricted(context)
        backgroundConfirmed = Settings(context).backgroundConfirmed
        // a MIUI mata o processo sem avisar o serviço; abrir o app religa a captura
        if (hasAccess) {
            NotificationListenerService.requestRebind(ComponentName(context, PurchaseListenerService::class.java))
        }
        onPauseOrDispose {}
    }

    LazyColumn(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            // o logo tem letras escuras, então leva o próprio fundo claro também no tema escuro
            Image(
                painterResource(R.drawable.logo),
                contentDescription = "Gladstone Gander",
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFFBF6EA), RoundedCornerShape(12.dp))
                    .padding(12.dp),
            )
        }
        item {
            val status = SetupStatus(selected, hasAccess, batteryUnrestricted, backgroundConfirmed, hasHiddenAutostart())
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (status.ready) "✓ Tudo pronto" else "Configuração: ${status.doneCount} de ${SetupStatus.STEPS}",
                    style = MaterialTheme.typography.titleLarge,
                )
                if (status.ready && captures.isEmpty()) Text("Faça uma compra para testar.")
                SetupCard(
                    done = status.appsDone,
                    title = "Apps escolhidos",
                    detail = if (status.appsDone) "$selected marcado(s)" else "Nenhum app marcado",
                    action = "Escolher apps",
                ) { onNavigate(Screen.APPS) }
                SetupCard(
                    done = status.hasAccess,
                    title = "Acesso a notificações",
                    detail = if (status.hasAccess) "Liberado" else "Ainda não liberado",
                    action = "Abrir configuração",
                ) { context.startActivity(Intent(ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                SetupCard(
                    done = status.backgroundDone,
                    title = "Bateria e início automático",
                    detail = status.backgroundDetail,
                    action = "Abrir configuração",
                ) { openAppDetails(context) }
                if (status.confirmedByUser || !status.backgroundDone) {
                    TextButton(onClick = {
                        backgroundConfirmed = !backgroundConfirmed
                        Settings(context).backgroundConfirmed = backgroundConfirmed
                    }) { Text(if (status.confirmedByUser) "Desfazer minha confirmação" else "Já configurei bateria e início automático") }
                }
                Text(
                    "Última conexão: ${if (lastConnected == 0L) "nunca" else formatTime(lastConnected)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        item { UpdateCard(updater) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = { onNavigate(Screen.EXPORT) },
                    Modifier.fillMaxWidth(),
                    enabled = captures.isNotEmpty(),
                ) { Text("Exportar amostras") }
                OutlinedButton(onClick = { onNavigate(Screen.SERVER) }, Modifier.fillMaxWidth()) { Text("Servidor (opcional)") }
                TextButton(onClick = { confirmDelete = true }) { Text("Apagar tudo") }
            }
        }
        item { Text("Capturados (${captures.size})", style = MaterialTheme.typography.titleMedium) }
        items(captures, key = { it.id }) { capture ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        "${appLabel(context, capture.packageName)} · ${formatTime(capture.postedAt)}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(capture.title)
                    Text(capture.bigText.ifEmpty { capture.text })
                    if (capture.lines.isNotEmpty()) Text(capture.lines)
                    if (hasReader(capture.packageName)) {
                        val event = remember(capture) { read(capture.toNotice()) }
                        Text(
                            event?.summary() ?: "Formato não reconhecido",
                            color = with(MaterialTheme.colorScheme) { if (event == null) onSurfaceVariant else primary },
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
        if (discards.isNotEmpty()) {
            item { Text("Descartados (sem texto)", style = MaterialTheme.typography.titleMedium) }
            items(discards, key = { "${it.packageName}/${it.reason}" }) { discard ->
                Text(
                    "${discard.total}× ${appLabel(context, discard.packageName)}: ${discard.reason.label()}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Apagar tudo?") },
            text = { Text("Avisos capturados, contagens e a fila de envio serão removidos deste aparelho; o que já foi enviado continua no servidor. Não há como desfazer.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    Settings(context).deletedAt = System.currentTimeMillis()
                    scope.launch(Dispatchers.IO) {
                        deletePendingExport(context)
                        dao.deleteAll()
                    }
                }) { Text("Apagar") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun SetupCard(done: Boolean, title: String, detail: String, action: String, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("${if (done) "✓" else "✗"} $title", style = MaterialTheme.typography.titleMedium)
            Text(detail)
            Text(
                action,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

private fun isBatteryUnrestricted(context: Context) =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

// Redmi e POCO também se declaram como Xiaomi
private fun hasHiddenAutostart() = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

private fun Reason.label() = when (this) {
    Reason.APP_NOT_ALLOWED -> "tem R$, mas o app não está marcado"
    Reason.NO_AMOUNT -> "sem valor em R$"
    Reason.SENSITIVE -> "parece código ou senha"
    Reason.MESSAGE -> "é mensagem"
}

private fun formatTime(millis: Long) = DateFormat.format("dd/MM HH:mm", millis).toString()

private fun hasNotificationAccess(context: Context) =
    context.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(context, PurchaseListenerService::class.java))

private fun openAppDetails(context: Context) {
    context.startActivity(
        Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
    )
}
