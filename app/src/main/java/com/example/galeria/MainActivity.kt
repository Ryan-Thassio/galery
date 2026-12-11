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
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf(savedFolder(context)) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var raw by remember { mutableStateOf<List<MediaEntry>?>(null) }

    // Muda a cada abertura do app, mas fica fixo enquanto o app está aberto.
    val seed = rememberSaveable { System.nanoTime() }
    val feed = remember { FeedState(seed) }
    SideEffect { feed.shuffle = settings.shuffle }

    val items = remember(raw, settings.shuffle) {
        raw?.let { if (settings.shuffle) it.shuffled(Random(seed)) else it }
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            TabRow(
                selectedTabIndex = tab,
                containerColor = Color.Transparent,
                modifier = Modifier.weight(1f),
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Minha pasta") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Reddit") })
            }
            IconButton(onClick = { showSettings = true }) { Text("⚙", fontSize = 22.sp) }
        }
        if (tab == 0) {
            LocalTab(
                folder = folder,
                items = items,
                onReload = { reloadKey++ },
                onPick = { picker.launch(null) },
            )
        } else {
            FeedScreen(feed)
        }
    }

    if (showSettings) SettingsDialog(settings) { showSettings = false }
}

@Composable
private fun LocalTab(
    folder: Uri?,
    items: List<MediaEntry>?,
    onReload: () -> Unit,
    onPick: () -> Unit,
) {
    if (folder == null) {
        // Primeira abertura: pede a pasta padrão.
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Bem-vindo!", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            Text(
                "Escolha a pasta com as fotos e vídeos que a galeria vai mostrar.",
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onPick) { Text("Escolher pasta") }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onReload) { Text("Atualizar") }
            TextButton(onClick = onPick) { Text("Trocar pasta") }
        }
        when {
            items == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            items.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text("Nenhuma foto ou vídeo nesta pasta", textAlign = TextAlign.Center)
            }
            else -> GalleryScreen(items)
        }
    }
}
