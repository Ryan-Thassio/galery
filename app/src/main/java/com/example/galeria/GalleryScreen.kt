package com.example.galeria

import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

/** Quantos vídeos tocam ao mesmo tempo (limite de decoders de hardware). */
private const val MAX_AUTOPLAY = 4

@Composable
fun GalleryScreen(items: List<MediaEntry>, active: Boolean) {
    val gridState = rememberLazyStaggeredGridState()
    var selected by remember { mutableStateOf<MediaEntry?>(null) }
    var playing by remember { mutableStateOf(emptySet<Uri>()) }
    val currentItems by rememberUpdatedState(items)
    val isActive by rememberUpdatedState(active)

    // Otimização: os vídeos só (re)começam quando a rolagem para. Durante a rolagem
    // nenhum player novo é criado, e tudo é pausado se o app sai da tela ou se há
    // um item aberto em tela cheia.
    LaunchedEffect(gridState) {
        snapshotFlow {
            when {
                !isActive || selected != null -> emptySet<Uri>()
                gridState.isScrollInProgress -> null
                else -> gridState.layoutInfo.visibleItemsInfo
                    .mapNotNull { currentItems.getOrNull(it.index)?.takeIf { e -> e.isVideo } }
                    .take(MAX_AUTOPLAY)
                    .map { it.uri }
                    .toSet()
            }
        }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { playing = it }
    }

    LazyVerticalStaggeredGrid(
        state = gridState,
        columns = StaggeredGridCells.Fixed(2),   // use Adaptive(160.dp) para tablets
        contentPadding = PaddingValues(8.dp),
        verticalItemSpacing = 8.dp,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(
            items,
            key = { it.uri.toString() },
            contentType = { if (it.isVideo) 1 else 0 },
        ) { entry ->
            MediaCard(
                entry = entry,
                autoplay = entry.uri in playing,
                onClick = { selected = entry },
            )
        }
    }

    selected?.let { Viewer(it) { selected = null } }
}

@Composable
private fun MediaCard(entry: MediaEntry, autoplay: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(entry.aspect)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF222222))
            .clickable(onClick = onClick)
    ) {
        // Imagens e GIFs (o Coil anima GIFs automaticamente) + thumbnail de vídeo.
        AsyncImage(
            model = entry.uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (entry.isVideo && autoplay) {
            AutoPlayVideo(entry.uri, Modifier.fillMaxSize())
        }
        if (entry.isVideo) {
            Text(
                "▶",
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .background(Color(0x99000000), RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/** Vídeo mudo em loop, sem controles, com buffer pequeno. TextureView evita bugs de z-order em listas. */
@OptIn(UnstableApi::class)
@Composable
private fun AutoPlayVideo(uri: Uri, modifier: Modifier) {
    val context = LocalContext.current
    var firstFrame by remember { mutableStateOf(false) }

    val player = remember(uri) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1500, 5000, 500, 1000)   // menos memória que o padrão
            .build()
        ExoPlayer.Builder(context).setLoadControl(loadControl).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ALL
            volume = 0f
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() { firstFrame = true }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }

    AndroidView(
        factory = { ctx -> TextureView(ctx).also { player.setVideoTextureView(it) } },
        modifier = modifier,
    )
    // Mantém o thumbnail por cima até o primeiro frame, evitando "piscar" preto.
    if (!firstFrame) {
        AsyncImage(
            model = uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    }
}

/** Visualização em tela cheia (com som e controles para vídeos). */
@OptIn(UnstableApi::class)
@Composable
private fun Viewer(entry: MediaEntry, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onDismiss)) {
            if (entry.isVideo) {
                val context = LocalContext.current
                val player = remember(entry.uri) {
                    ExoPlayer.Builder(context).build().apply {
                        setMediaItem(MediaItem.fromUri(entry.uri))
                        repeatMode = Player.REPEAT_MODE_ONE
                        playWhenReady = true
                        prepare()
                    }
                }
                DisposableEffect(player) { onDispose { player.release() } }
                AndroidView(
                    factory = { PlayerView(it).apply { this.player = player } },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                AsyncImage(
                    model = entry.uri,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
