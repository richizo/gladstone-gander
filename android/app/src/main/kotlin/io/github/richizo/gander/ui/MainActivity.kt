package io.github.richizo.gander.ui

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

enum class Screen { HOME, APPS, EXPORT, SERVER }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // texto de banco não aparece em capturas de tela nem nos apps recentes;
        // o build debug fica livre para gerar screenshots com dados fictícios
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
                    BackHandler(screen != Screen.HOME) { screen = Screen.HOME }
                    val modifier = Modifier.safeDrawingPadding().padding(horizontal = 16.dp)
                    when (screen) {
                        Screen.HOME -> HomeScreen(modifier, onNavigate = { screen = it })
                        Screen.APPS -> AppsScreen(modifier)
                        Screen.EXPORT -> ExportScreen(modifier)
                        Screen.SERVER -> ServerScreen(modifier)
                    }
                }
            }
        }
    }
}
