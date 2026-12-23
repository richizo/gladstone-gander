package io.github.richizo.gander.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.richizo.gander.data.AppDatabase
import io.github.richizo.gander.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private data class InstalledApp(val packageName: String, val label: String)

fun appLabel(context: Context, packageName: String): String = try {
    val manager = context.packageManager
    manager.getApplicationLabel(manager.getApplicationInfo(packageName, 0)).toString()
} catch (e: PackageManager.NameNotFoundException) {
    packageName
}

/** Inclui quem já mandou aviso com R$, pois o emissor pode não ter ícone na gaveta de apps. */
private suspend fun listApps(context: Context): List<InstalledApp> {
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val visible = context.packageManager.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }
    val seen = AppDatabase.get(context).dao().discards().first().map { it.packageName }
    return (visible + seen + Settings(context).allowedApps)
        .distinct()
        .filter { it != context.packageName }
        .map { InstalledApp(it, appLabel(context, it)) }
        .sortedBy { it.label.lowercase() }
}

@Composable
fun AppsScreen(modifier: Modifier) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var selected by remember { mutableStateOf(settings.allowedApps) }
    var search by rememberSaveable { mutableStateOf("") }
    val apps by produceState(emptyList<InstalledApp>()) {
        val initial = settings.allowedApps
        value = withContext(Dispatchers.IO) { listApps(context).sortedBy { it.packageName !in initial } }
    }
    val filtered = apps.filter {
        it.label.contains(search, ignoreCase = true) || it.packageName.contains(search, ignoreCase = true)
    }

    Column(modifier.fillMaxSize()) {
        Text("Apps que podem ser lidos", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text("Buscar") })
        LazyColumn {
            items(filtered, key = { it.packageName }) { app ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(app.packageName in selected) { checked ->
                            selected = if (checked) selected + app.packageName else selected - app.packageName
                            settings.allowedApps = selected
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = app.packageName in selected, onCheckedChange = null)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(app.label)
                        Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
