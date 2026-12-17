package com.example.galeria

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = AppSettings(getSharedPreferences(PREFS, Context.MODE_PRIVATE))
        setContent {
            val scheme = if (settings.neon)
                darkColorScheme(primary = Color(settings.color1), onPrimary = Color.Black)
            else darkColorScheme()
            MaterialTheme(colorScheme = scheme) {
                Box(Modifier.fillMaxSize()) {
                    AppBackground(settings, Modifier.fillMaxSize())
                    Surface(
                        Modifier.fillMaxSize(),
                        color = Color.Transparent,
                        contentColor = Color.White,
                    ) { Root(settings) }
                }
            }
        }
    }
}

private const val PREFS = "galeria"
private const val KEY_FOLDER = "folder"

private fun savedFolder(context: Context): Uri? {
    val uri = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_FOLDER, null)?.let(Uri::parse) ?: return null
    // Só vale se a permissão persistente ainda existir.
    val ok = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    return if (ok) uri else null
}

@Composable
private fun Root(settings: AppSettings) {
    val context = LocalContext.current
    var showSettings by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf(savedFolder(context)) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var raw by remember { mutableStateOf<List<MediaEntry>?>(null) }

    // Muda a cada abertura do app, mas fica fixo enquanto o app está aberto.
    val seed = rememberSaveable { System.nanoTime() }
    val items = remember(raw, settings.shuffle) {
        raw?.let { if (settings.shuffle) it.shuffled(Random(seed)) else it }
    }

    // Vídeos são pausados quando o app vai para segundo plano.
    var active by remember { mutableStateOf(true) }
    DisposableEffect(context) {
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) active = false
            else if (event == Lifecycle.Event.ON_START) active = true
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_FOLDER, uri.toString()).apply()
            folder = uri
        }
    }

    LaunchedEffect(folder, reloadKey) {
        val f = folder
        if (f != null) {
            raw = null
            raw = withContext(Dispatchers.IO) { MediaRepository.loadFolder(context, f) }
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Galeria", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (folder != null) {
                TextButton(onClick = { reloadKey++ }) { Text("Atualizar") }
                TextButton(onClick = { picker.launch(null) }) { Text("Trocar pasta") }
            }
            IconButton(onClick = { showSettings = true }) { Text("⚙", fontSize = 22.sp) }
        }

        when {
            folder == null -> Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Primeira abertura: pede a pasta padrão.
                Text("Bem-vindo!", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(12.dp))
                Text(
                    "Escolha a pasta com as fotos e vídeos que a galeria vai mostrar.",
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Button(onClick = { picker.launch(null) }) { Text("Escolher pasta") }
            }
            items == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            items.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text("Nenhuma foto ou vídeo nesta pasta", textAlign = TextAlign.Center)
            }
            else -> GalleryScreen(items, active)
        }
    }

    if (showSettings) SettingsDialog(settings) { showSettings = false }
}
