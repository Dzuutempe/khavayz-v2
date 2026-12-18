package id.khavayz

import android.content.ComponentName
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.media3.common.*
import androidx.media3.session.*
import coil.compose.AsyncImage
import dev.chrisbanes.haze.*
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
  private var player by mutableStateOf<MediaController?>(null)

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    enableEdgeToEdge()
    if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    val f = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlayerService::class.java))).buildAsync()
    f.addListener({ player = f.get() }, ContextCompat.getMainExecutor(this))
    setContent { MaterialTheme(colorScheme = darkColorScheme()) { Screen() } }
  }

  override fun onDestroy() { player?.release(); super.onDestroy() }

  private fun play(list: List<Song>, i: Int) {
    val p = player ?: return
    p.setMediaItems(list.map { s ->
      val uri = if (s.file(this).exists()) Uri.fromFile(s.file(this)) else Uri.parse(s.url)
      MediaItem.Builder().setMediaId(s.url)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist).setArtworkUri(Uri.parse(s.art)).build())
        .build()
    }, i, 0)
    p.prepare(); p.play()
  }

  private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

  @Composable
  fun Screen() {
    val store = remember { Store(this) }
    var lists by remember { mutableStateOf(store.load()) }
    var tab by remember { mutableStateOf<String?>(null) } // null = cari
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(listOf<Song>()) }
    var now by remember { mutableStateOf<Song?>(null) }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableLongStateOf(0L) }
    var lyrics by remember { mutableStateOf<List<Pair<Long, String>>?>(null) }
    var showLyrics by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haze = remember { HazeState() }
    val glass = HazeStyle(backgroundColor = Color(0xFF12101F), tint = HazeTint(Color.White.copy(alpha = .10f)), blurRadius = 28.dp)
    val card = RoundedCornerShape(28.dp)
    fun Modifier.glass() = clip(card).hazeEffect(haze, glass).border(1.dp, Color.White.copy(.18f), card)

    fun io(block: suspend CoroutineScope.() -> Unit) = scope.launch {
      try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(e.message ?: "Gagal") }
    }
    fun put(name: String, songs: List<Song>) { lists = lists + (name to songs); store.save(lists) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) io {
        val names = withContext(Dispatchers.IO) { parseCsv(contentResolver.openInputStream(uri)!!.bufferedReader().readText()) }
        toast("Mencari ${names.size} lagu…")
        val found = withContext(Dispatchers.IO) { names.mapNotNull { runCatching { YT.search(it).firstOrNull() }.getOrNull() } }
        put("Spotify ${lists.size + 1}", found)
        toast("${found.size} dari ${names.size} lagu masuk")
      }
    }

    LaunchedEffect(player) {
      while (true) {
        player?.let { p ->
          playing = p.isPlaying; pos = p.currentPosition
          val m = p.currentMediaItem
          if (m != null && m.mediaId != now?.url)
            now = Song(m.mediaId, "${m.mediaMetadata.title}", "${m.mediaMetadata.artist}", "${m.mediaMetadata.artworkUri}")
        }
        delay(500)
      }
    }
    LaunchedEffect(now, showLyrics) {
      val s = now
      if (showLyrics && s != null) {
        lyrics = null
        lyrics = withContext(Dispatchers.IO) { runCatching { YT.lyrics(s) }.getOrDefault(emptyList()) }
      }
    }

    val songs = if (tab == null) results else lists[tab].orEmpty()
    Box(Modifier.fillMaxSize()) {
      Box(Modifier.fillMaxSize().hazeSource(haze).background(Brush.linearGradient(listOf(Color(0xFF3B1D72), Color(0xFF0B1026), Color(0xFF0E5A6B))))) {
        LazyColumn(contentPadding = PaddingValues(top = 170.dp, bottom = 180.dp)) {
          itemsIndexed(songs) { i, s ->
            Row(Modifier.fillMaxWidth().clickable { play(songs, i) }.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
              AsyncImage(s.art, null, Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)))
              Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(s.title, maxLines = 1, color = Color.White)
                Text(s.artist, maxLines = 1, color = Color.White.copy(.6f), fontSize = 13.sp)
              }
              IconButton({
                val old = lists["Favorit"].orEmpty()
                put("Favorit", if (s in old) old - s else old + s)
              }) { Icon(if (s in lists["Favorit"].orEmpty()) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorit", tint = Color.White) }
              IconButton({
                io { withContext(Dispatchers.IO) { if (!s.file(this@MainActivity).exists()) YT.download(this@MainActivity, s) }
                  put("Unduhan", (lists["Unduhan"].orEmpty() + s).distinct()); toast("Tersimpan offline") }
              }) { Icon(if (s.file(this@MainActivity).exists()) Icons.Default.DownloadDone else Icons.Default.Download, "Unduh", tint = Color.White) }
            }
          }
        }
      }

      Column(Modifier.statusBarsPadding().padding(12.dp).glass().padding(16.dp)) {
        BasicTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), singleLine = true,
          textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 18.sp),
          cursorBrush = SolidColor(Color.White),
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
          keyboardActions = KeyboardActions(onSearch = { tab = null; io { results = withContext(Dispatchers.IO) { YT.search(query) } } }),
          decorationBox = { inner -> Box { if (query.isEmpty()) Text("Cari lagu…", color = Color.White.copy(.5f)); inner() } })
        Row(Modifier.horizontalScroll(rememberScrollState())) {
          FilterChip(tab == null, { tab = null }, { Text("Cari") })
          (listOf("Favorit", "Unduhan") + lists.keys).distinct().forEach { k ->
            Spacer(Modifier.width(8.dp)); FilterChip(tab == k, { tab = k }, { Text(k) })
          }
          TextButton({ importer.launch(arrayOf("text/*")) }) { Text("+ CSV Spotify") }
        }
      }

      now?.let { s ->
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp).glass().padding(14.dp)) {
          if (showLyrics) {
            val l = lyrics
            val active = l?.indexOfLast { it.first in 0..pos } ?: -1
            val state = rememberLazyListState()
            LaunchedEffect(active) { if (active >= 0) state.animateScrollToItem(maxOf(active - 3, 0)) }
            LazyColumn(Modifier.fillMaxWidth().height(360.dp), state) {
              if (l == null) item { Text("Memuat lirik…", color = Color.White) }
              else if (l.isEmpty()) item { Text("Lirik tidak ditemukan", color = Color.White) }
              else itemsIndexed(l) { i, line ->
                Text(line.second, Modifier.padding(vertical = 6.dp), fontSize = 20.sp,
                  color = Color.White.copy(if (i == active || line.first < 0) 1f else .4f))
              }
            }
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { showLyrics = !showLyrics }) {
              Text(s.title, maxLines = 1, color = Color.White)
              Text("${s.artist} · ketuk untuk lirik", maxLines = 1, fontSize = 12.sp, color = Color.White.copy(.6f))
            }
            IconButton({ player?.seekToPrevious() }) { Icon(Icons.Default.SkipPrevious, "Sebelumnya", tint = Color.White) }
            IconButton({ player?.run { if (isPlaying) pause() else play() } }) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Putar", tint = Color.White) }
            IconButton({ player?.seekToNext() }) { Icon(Icons.Default.SkipNext, "Berikutnya", tint = Color.White) }
          }
        }
      }
    }
  }
}
