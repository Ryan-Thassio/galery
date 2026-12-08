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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF111111)) { Root() }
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
private fun Root() {
    val context = LocalContext.current
    var folder by remember { mutableStateOf(savedFolder(context)) }
    var reloadKey by remember { mutableIntStateOf(0) }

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

    val current = folder
    if (current == null) {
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
            Button(onClick = { picker.launch(null) }) { Text("Escolher pasta") }
        }
        return
    }

    var items by remember { mutableStateOf<List<MediaEntry>?>(null) }
    LaunchedEffect(current, reloadKey) {
        items = null
        items = withContext(Dispatchers.IO) { MediaRepository.loadFolder(context, current) }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Galeria", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { reloadKey++ }) { Text("Atualizar") }
            TextButton(onClick = { picker.launch(null) }) { Text("Trocar pasta") }
        }

        val list = items
        when {
            list == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text("Nenhuma foto ou vídeo nesta pasta", textAlign = TextAlign.Center)
            }
            else -> GalleryScreen(list)
        }
    }
}
