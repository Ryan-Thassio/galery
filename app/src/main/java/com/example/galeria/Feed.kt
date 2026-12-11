package com.example.galeria

import android.net.Uri
import android.util.Xml
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

enum class FeedSort(val label: String, val path: String) {
    HOT("Em alta", "hot"), NEW("Novos", "new"), TOP("Top da semana", "top")
}

data class RedditPost(
    val id: String,
    val title: String,
    val url: String,        // imagem/gif direto, ou stream de vídeo
    val isVideo: Boolean,
    val isGif: Boolean,
    val thumb: String?,
)

/** Lê o feed RSS público de um subreddit. EXPERIMENTAL: o Reddit pode bloquear. */
object RedditRss {
    class Page(val posts: List<RedditPost>, val after: String?, val rawCount: Int)

    private const val UA = "android:com.example.galeria:v1.0 (personal gallery app)"

    fun cleanSub(input: String): String =
        input.trim().removePrefix("/").removePrefix("r/").trim().filter { it.isLetterOrDigit() || it == '_' }

    fun fetch(sub: String, sort: FeedSort, after: String?): Page {
        val sb = StringBuilder("https://www.reddit.com/r/$sub/${sort.path}/.rss?limit=50")
        if (sort == FeedSort.TOP) sb.append("&t=week")
        if (after != null) sb.append("&after=").append(after)

        val conn = URL(sb.toString()).openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", UA)
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        try {
            val code = conn.responseCode
            if (code != 200) {
                throw IOException(
                    when (code) {
                        403 -> "O Reddit bloqueou o acesso (403)."
                        404 -> "Subreddit não encontrado."
                        429 -> "Muitas requisições (429). Tente de novo em instantes."
                        else -> "Erro HTTP $code."
                    }
                )
            }
            return conn.inputStream.use { parse(it) }
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(input: InputStream): Page {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)

        val posts = mutableListOf<RedditPost>()
        var raw = 0
        var lastId: String? = null
        var inEntry = false
        var id = ""; var title = ""; var content = ""; var thumb: String? = null

        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (p.name) {
                    "entry" -> { inEntry = true; id = ""; title = ""; content = ""; thumb = null }
                    "id" -> if (inEntry) id = p.nextText()
                    "title" -> if (inEntry) title = p.nextText()
                    "content" -> if (inEntry) content = p.nextText()
                    "media:thumbnail" -> if (inEntry) thumb = p.getAttributeValue(null, "url")?.let(::unescape)
                }
            } else if (ev == XmlPullParser.END_TAG && p.name == "entry") {
                inEntry = false
                raw++
                lastId = id
                toPost(id, title, content, thumb)?.let { posts += it }
            }
            ev = p.next()
        }
        return Page(posts, lastId, raw)
    }

    private val hrefRe = Regex("href=\"([^\"]+)\"")
    private val srcRe = Regex("src=\"([^\"]+)\"")
    private val vRedd = Regex("^https://v\\.redd\\.it/([A-Za-z0-9]+)")
    private val gifv = Regex("^https://i\\.imgur\\.com/(\\w+)\\.gifv")
    private val img = Regex(
        "^https://(i\\.redd\\.it|i\\.imgur\\.com)/\\S+?\\.(jpe?g|png|gif|webp)(\\?.*)?$",
        RegexOption.IGNORE_CASE,
    )

    private fun unescape(s: String) = s.replace("&amp;", "&")

    private fun toPost(id: String, title: String, html: String, thumb: String?): RedditPost? {
        val hrefs = hrefRe.findAll(html).map { unescape(it.groupValues[1]) }.toList()
        val srcs = srcRe.findAll(html).map { unescape(it.groupValues[1]) }.toList()

        hrefs.firstNotNullOfOrNull { vRedd.find(it) }?.let {
            return RedditPost(id, title, "https://v.redd.it/${it.groupValues[1]}/HLSPlaylist.m3u8", true, false, thumb ?: srcs.firstOrNull())
        }
        hrefs.firstNotNullOfOrNull { gifv.find(it) }?.let {
            return RedditPost(id, title, "https://i.imgur.com/${it.groupValues[1]}.mp4", true, false, thumb)
        }
        hrefs.firstOrNull { img.matches(it) }?.let {
            return RedditPost(id, title, it, false, it.substringBefore('?').endsWith(".gif", true), thumb)
        }
        // Galerias e outros: usa a imagem de preview, se existir.
        srcs.firstOrNull { it.contains("preview.redd.it") }?.let {
            return RedditPost(id, title, it, false, false, thumb)
        }
        return null
    }
}

class FeedState(seed: Long = System.nanoTime()) {
    var shuffle = true
    private val rng = kotlin.random.Random(seed)

    var sub by mutableStateOf("EarthPorn"); private set
    var sort by mutableStateOf(FeedSort.HOT); private set
    val posts = mutableStateListOf<RedditPost>()
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var ended by mutableStateOf(false); private set

    private var after: String? = null
    private var gen = 0

    fun reset(newSub: String, newSort: FeedSort) {
        gen++
        sub = newSub; sort = newSort
        posts.clear(); after = null; ended = false; error = null; loading = false
    }

    suspend fun loadMore() {
        if (loading || ended) return
        val myGen = gen
        loading = true
        error = null
        try {
            var added = 0
            var tries = 0
            // Algumas páginas não têm mídia: continua buscando até juntar alguns itens.
            while (added < 8 && !ended && tries < 4) {
                tries++
                val page = withContext(Dispatchers.IO) { RedditRss.fetch(sub, sort, after) }
                if (myGen != gen) return
                after = page.after
                val known = posts.map { it.id }.toHashSet()
                val fresh = page.posts.filter { known.add(it.id) }
                posts += if (shuffle) fresh.shuffled(rng) else fresh
                added += fresh.size
                if (page.after == null || page.rawCount == 0) ended = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (myGen == gen) error = e.message ?: "Falha ao carregar."
        } finally {
            if (myGen == gen) loading = false
        }
    }
}

@Composable
fun FeedScreen(state: FeedState) {
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyStaggeredGridState()
    var input by remember { mutableStateOf(state.sub) }
    var selected by remember { mutableStateOf<MediaEntry?>(null) }

    fun go() {
        val s = RedditRss.cleanSub(input)
        if (s.length >= 2) state.reset(s, state.sort)
    }

    LaunchedEffect(state.sub, state.sort) {
        if (state.posts.isEmpty()) state.loadMore()
    }
    LaunchedEffect(state.sub, state.sort) { gridState.scrollToItem(0) }

    // Rolagem infinita: carrega mais quando chega perto do fim.
    val nearEnd by remember {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            state.posts.isNotEmpty() && last >= state.posts.size - 6
        }
    }
    LaunchedEffect(nearEnd, state.posts.size) { if (nearEnd) state.loadMore() }

    val playingIds by remember {
        derivedStateOf {
            gridState.layoutInfo.visibleItemsInfo
                .mapNotNull { state.posts.getOrNull(it.index)?.takeIf { p -> p.isVideo } }
                .take(MAX_AUTOPLAY)
                .map { it.id }
                .toSet()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("Subreddit (ex.: EarthPorn)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { go() }) { Text("Ir") }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FeedSort.values().forEach { s ->
                FilterChip(
                    selected = state.sort == s,
                    onClick = { state.reset(state.sub, s) },
                    label = { Text(s.label) },
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { state.reset(state.sub, state.sort) }) { Text("Atualizar") }
        }

        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        state.error?.let { msg ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(msg, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = { scope.launch { state.loadMore() } }) { Text("Tentar de novo") }
            }
        }

        if (state.posts.isEmpty() && !state.loading && state.error == null && state.ended) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Nenhuma mídia encontrada nesse subreddit") }
        }

        LazyVerticalStaggeredGrid(
            state = gridState,
            columns = StaggeredGridCells.Fixed(2),
            contentPadding = PaddingValues(8.dp),
            verticalItemSpacing = 8.dp,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(state.posts, key = { it.id }) { post ->
                FeedCard(
                    post = post,
                    autoplay = post.id in playingIds,
                    onClick = {
                        selected = MediaEntry(Uri.parse(post.url), post.isVideo, post.isGif, 1, 1)
                    },
                )
            }
        }
    }

    selected?.let { Viewer(it) { selected = null } }
}

@Composable
private fun FeedCard(post: RedditPost, autoplay: Boolean, onClick: () -> Unit) {
    // O RSS não informa o tamanho: a proporção é descoberta ao carregar a mídia.
    var aspect by remember(post.id) { mutableFloatStateOf(if (post.isVideo) 0.75f else 1f) }

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(aspect.coerceIn(0.55f, 1.8f))
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF222222))
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = if (post.isVideo) post.thumb else post.url,
            contentDescription = post.title,
            contentScale = ContentScale.Crop,
            onSuccess = { s ->
                val sz = s.painter.intrinsicSize
                if (!post.isVideo && sz.width > 0f && sz.height > 0f && sz.width.isFinite() && sz.height.isFinite()) {
                    aspect = sz.width / sz.height
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (post.isVideo && autoplay) {
            AutoPlayVideo(
                uri = Uri.parse(post.url),
                modifier = Modifier.fillMaxSize(),
                thumb = post.thumb,
                onAspect = { aspect = it },
            )
        }
        if (post.isVideo) {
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
