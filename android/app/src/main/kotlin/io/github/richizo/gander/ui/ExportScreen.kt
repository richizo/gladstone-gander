package io.github.richizo.gander.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import io.github.richizo.gander.data.AppDatabase
import io.github.richizo.gander.export.exportSamples
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private class CreateLocalDocument : ActivityResultContracts.CreateDocument("application/json") {
    override fun createIntent(context: Context, input: String) =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

// em arquivo porque o processo pode morrer enquanto o seletor está aberto
private fun pendingFile(context: Context) = File(context.cacheDir, "export.json")

fun deletePendingExport(context: Context) {
    pendingFile(context).delete()
}

private fun save(context: Context, uri: Uri) {
    val pending = pendingFile(context)
    val saved = try {
        context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
            pending.inputStream().use { it.copyTo(output) }
        } != null
    } catch (e: IOException) {
        false
    } catch (e: SecurityException) {
        false
    }
    pending.delete()
    Toast.makeText(context, if (saved) "Arquivo salvo" else "Falha ao salvar", Toast.LENGTH_LONG).show()
}

@Composable
fun ExportScreen(modifier: Modifier) {
    val context = LocalContext.current
    var content by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        content = withContext(Dispatchers.IO) {
            val captures = AppDatabase.get(context).dao().captures().first()
            exportSamples(captures.map { it.toNotice() })
        }
    }
    val picker = rememberLauncherForActivityResult(CreateLocalDocument()) { uri ->
        if (uri != null) save(context, uri) else deletePendingExport(context)
    }

    Column(modifier.fillMaxSize()) {
        Text("Revisar antes de salvar", style = MaterialTheme.typography.titleLarge)
        Text("Números longos já estão zerados. Apague nomes e o que mais for pessoal.")
        Button(
            onClick = {
                try {
                    pendingFile(context).writeText(content)
                    picker.launch("amostras.json")
                } catch (e: IOException) {
                    Toast.makeText(context, "Falha ao salvar", Toast.LENGTH_LONG).show()
                }
            },
            enabled = content.isNotEmpty(),
        ) { Text("Salvar arquivo") }
        OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            modifier = Modifier.fillMaxWidth().weight(1f),
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Text),
        )
    }
}
