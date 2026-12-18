package id.khavayz

import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.media3.common.*
import androidx.media3.session.*
import androidx.palette.graphics.Palette
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.chrisbanes.haze.*
import kotlinx.coroutines.*
import java.util.Calendar

fun fmt(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

@Composable
fun Cover(url: String, size: Dp, r: Dp) =
  AsyncImage(url, null, Modifier.size(size).clip(RoundedCornerShape(r)), contentScale = ContentScale.Crop)

@Composable
fun Ic(icon: ImageVector, desc: String, size: Dp = 28.dp, tint: Color = Color.White, onClick: () -> Unit) =
  IconButton(onClick, Modifier.size(size + 16.dp)) { Icon(icon, desc, Modifier.size(size), tint = tint) }

@Composable
fun Circle(icon: ImageVector, desc: String, onClick: () -> Unit) =
  Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(.16f)).clickable(onClick = onClick), Alignment.Center) {
    Icon(icon, desc, tint = Color.White)
  }

@Composable
fun SongRow(s: Song, fav: Boolean, dl: Boolean, onPlay: () -> Unit, onFav: () -> Unit, onDl: () -> Unit) =
  Row(Modifier.fillMaxWidth().clickable(onClick = onPlay).padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Cover(s.art, 52.dp, 12.dp)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
      Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White)
      Text(s.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White.copy(.6f), fontSize = 13.sp)
    }
    Ic(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorit", 22.dp, onClick = onFav)
    Ic(if (dl) Icons.Default.DownloadDone else Icons.Default.Download, "Unduh", 22.dp, onClick = onDl)
  }

class MainActivity : ComponentActivity() {
  private var player by mutableStateOf<MediaController?>(null)

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    enableEdgeToEdge()
    if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    val f = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlayerService::class.java))).buildAsync()
    f.addListener({ player = f.get() }, ContextCompat.getMainExecutor(this))
    setContent { MaterialTheme(colorScheme = darkColorScheme()) { Root() } }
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
  fun Root() {
    val ctx = LocalContext.current
    val store = remember { Store(this) }
    val audio = remember { getSystemService(AUDIO_SERVICE) as AudioManager }
    var lists by remember { mutableStateOf(store.load()) }
    var tab by remember { mutableIntStateOf(0) }
    var libOpen by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(listOf<Song>()) }
    var recs by remember { mutableStateOf(listOf<Song>()) }
    var now by remember { mutableStateOf<Song?>(null) }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var shuffle by remember { mutableStateOf(false) }
    var repeat by remember { mutableIntStateOf(0) }
    var format by remember { mutableStateOf("") }
    var vol by remember { mutableFloatStateOf(.5f) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var accent by remember { mutableStateOf(Color(0xFF3A1212)) }
    var showPlayer by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var lyrics by remember { mutableStateOf<List<Pair<Long, String>>?>(null) }
    var sleepJob by remember { mutableStateOf<Job?>(null) }
    var sleepAsk by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haze = remember { HazeState() }
    val style = HazeStyle(backgroundColor = Color(0xFF14151A), tint = HazeTint(accent.copy(alpha = .55f)), blurRadius = 24.dp)
    fun Modifier.glass(shape: Shape) = clip(shape).hazeEffect(haze, style).border(1.dp, Color.White.copy(.15f), shape)

    fun io(block: suspend CoroutineScope.() -> Unit) = scope.launch {
      try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(e.message ?: "Gagal") }
    }
    fun put(name: String, songs: List<Song>) { lists = lists + (name to songs); store.save(lists) }
    fun isFav(s: Song) = lists["Favorit"].orEmpty().any { it.url == s.url }
    fun toggleFav(s: Song) { val o = lists["Favorit"].orEmpty(); put("Favorit", if (isFav(s)) o.filter { it.url != s.url } else o + s) }
    fun download(s: Song) = io {
      toast("Mengunduh…")
      withContext(Dispatchers.IO) { if (!s.file(this@MainActivity).exists()) YT.download(this@MainActivity, s) }
      put("Unduhan", (lists["Unduhan"].orEmpty() + s).distinctBy { it.url }); toast("Tersimpan offline")
    }
    fun search(q: String) = io { tab = 1; results = withContext(Dispatchers.IO) { YT.search(q) } }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) io {
        val names = withContext(Dispatchers.IO) { parseCsv(contentResolver.openInputStream(uri)!!.bufferedReader().readText()) }
        toast("Mencari ${names.size} lagu…")
        val found = withContext(Dispatchers.IO) { names.mapNotNull { runCatching { YT.search(it).firstOrNull() }.getOrNull() } }
        put("Spotify ${lists.size + 1}", found); toast("${found.size} dari ${names.size} lagu masuk")
      }
    }

    LaunchedEffect(Unit) { if (lists["Riwayat"].isNullOrEmpty()) recs = withContext(Dispatchers.IO) { runCatching { YT.search("lagu populer indonesia") }.getOrDefault(emptyList()) } }
    LaunchedEffect(player) {
      while (true) {
        player?.let { p ->
          playing = p.isPlaying; pos = p.currentPosition; dur = p.duration.coerceAtLeast(0)
          shuffle = p.shuffleModeEnabled; repeat = p.repeatMode
          vol = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
          val m = p.currentMediaItem
          if (m != null && m.mediaId != now?.url) {
            val s = Song(m.mediaId, "${m.mediaMetadata.title}", "${m.mediaMetadata.artist}", "${m.mediaMetadata.artworkUri}")
            now = s; put("Riwayat", (listOf(s) + lists["Riwayat"].orEmpty()).distinctBy { it.url }.take(30))
          }
          val f = p.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }?.getTrackFormat(0)
          format = f?.let {
            val c = it.sampleMimeType.orEmpty().let { m2 -> if ("opus" in m2) "Opus" else if ("mp4a" in m2) "AAC" else m2.substringAfter('/') }
            if (it.bitrate > 0) "$c · ${it.bitrate / 1000} kbps" else c
          } ?: ""
        }
        delay(500)
      }
    }
    LaunchedEffect(now?.art) {
      val a = now?.art ?: return@LaunchedEffect
      val c = withContext(Dispatchers.Default) {
        runCatching {
          val d = ImageLoader(ctx).execute(ImageRequest.Builder(ctx).data(a).allowHardware(false).build()).drawable
          Palette.from((d as BitmapDrawable).bitmap).generate().let { it.getDarkMutedColor(it.getDarkVibrantColor(0xFF3A1212.toInt())) }
        }.getOrNull()
      }
      if (c != null) accent = Color(c)
    }
    LaunchedEffect(now?.url, panel) {
      val s = now
      if (panel == "lyrics" && s != null) { lyrics = null; lyrics = withContext(Dispatchers.IO) { runCatching { YT.lyrics(s) }.getOrDefault(emptyList()) } }
    }
    BackHandler(showPlayer || libOpen != null) { if (panel != null) panel = null else if (showPlayer) showPlayer = false else libOpen = null }

    val history = lists["Riwayat"].orEmpty().ifEmpty { recs }
    fun playList(l: List<Song>, i: Int) = play(l, i)
    @Composable fun Rows(l: List<Song>) = LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 230.dp)) {
      itemsIndexed(l) { i, s -> SongRow(s, isFav(s), s.file(this@MainActivity).exists(), { playList(l, i) }, { toggleFav(s) }, { download(s) }) }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF0C0D11))) {
      Box(Modifier.fillMaxSize().hazeSource(haze).background(Brush.verticalGradient(listOf(Color(0xFF2A2C32), Color(0xFF0C0D11)))).statusBarsPadding()) {
        when {
          tab == 0 -> LazyColumn(contentPadding = PaddingValues(top = 72.dp, bottom = 230.dp)) {
            item {
              val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
              Text(if (h < 11) "Selamat pagi" else if (h < 15) "Selamat siang" else if (h < 18) "Selamat sore" else "Selamat malam",
                Modifier.padding(24.dp, 40.dp, 24.dp, 24.dp), color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
            }
            items(history.take(6).chunked(2)) { row ->
              Row(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { s ->
                  Row(Modifier.weight(1f).height(68.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(.07f))
                    .clickable { playList(history, history.indexOf(s)) }, verticalAlignment = Alignment.CenterVertically) {
                    Cover(s.art, 68.dp, 0.dp)
                    Text(s.title, Modifier.padding(horizontal = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color.White, fontWeight = FontWeight.SemiBold)
                  }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
              }
            }
            item {
              Row(Modifier.horizontalScroll(rememberScrollState()).padding(24.dp, 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("Senang", "Bersantai", "Olahraga", "Perjalanan", "Fokus", "Galau").forEach { m ->
                  Text(m, Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(.09f)).clickable { query = "lagu $m"; search(query) }.padding(22.dp, 14.dp), color = Color.White.copy(.85f))
                }
              }
              Text("Lanjutkan", Modifier.padding(24.dp, 28.dp, 24.dp, 16.dp), color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
              LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                itemsIndexed(history) { i, s ->
                  Column(Modifier.width(250.dp).clickable { playList(history, i) }) {
                    Cover(s.art, 250.dp, 28.dp)
                    Text(s.title, Modifier.padding(top = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(s.artist, maxLines = 1, color = Color.White.copy(.6f), fontSize = 13.sp)
                  }
                }
              }
            }
          }
          tab == 1 -> Column {
            BasicTextField(query, { query = it }, Modifier.fillMaxWidth().padding(20.dp, 24.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(.1f)).padding(20.dp, 16.dp),
              singleLine = true, textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 18.sp), cursorBrush = SolidColor(Color.White),
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search(query) }),
              decorationBox = { inner -> Box { if (query.isEmpty()) Text("Cari lagu, artis…", color = Color.White.copy(.5f)); inner() } })
            Rows(results)
          }
          libOpen != null -> Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
              Ic(Icons.Default.KeyboardArrowDown, "Kembali", 28.dp) { libOpen = null }
              Text(libOpen!!, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            Rows(lists[libOpen!!].orEmpty())
          }
          else -> LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 230.dp)) {
            item {
              Text("Pustaka", Modifier.padding(24.dp, 40.dp, 24.dp, 12.dp), color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
              Text("+ Impor playlist Spotify (CSV)", Modifier.padding(24.dp, 8.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(.1f))
                .clickable { importer.launch(arrayOf("text/*")) }.padding(20.dp, 12.dp), color = Color.White)
            }
            items((listOf("Favorit", "Unduhan", "Riwayat") + lists.keys).distinct()) { k ->
              Row(Modifier.fillMaxWidth().clickable { libOpen = k }.padding(24.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.LibraryMusic, null, tint = Color.White)
                Text(k, Modifier.weight(1f).padding(start = 16.dp), color = Color.White, fontSize = 17.sp)
                Text("${lists[k].orEmpty().size}", color = Color.White.copy(.5f))
              }
            }
          }
        }
      }

      Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.padding(bottom = 10.dp).glass(RoundedCornerShape(36.dp)).padding(8.dp)) {
          listOf(Icons.Default.Home to "Beranda", Icons.Default.Search to "Cari", Icons.Default.LibraryMusic to "Pustaka").forEachIndexed { i, (ic, label) ->
            Column(Modifier.width(88.dp).clip(RoundedCornerShape(28.dp)).background(if (tab == i) Color.White.copy(.16f) else Color.Transparent)
              .clickable { tab = i; libOpen = null }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
              Icon(ic, label, tint = Color.White, modifier = Modifier.size(28.dp))
              Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
          }
        }
        now?.let { s ->
          Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp, 24.dp, 0.dp, 0.dp)).clickable { showPlayer = true }) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(.2f))) {
              Box(Modifier.fillMaxWidth(if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f).fillMaxHeight().background(Color.White))
            }
            Row(Modifier.padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
              Cover(s.art, 52.dp, 12.dp)
              Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(s.artist, maxLines = 1, color = Color.White.copy(.7f), fontSize = 13.sp)
              }
              Ic(if (isFav(s)) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorit", 26.dp) { toggleFav(s) }
              Ic(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Putar", 32.dp) { player?.run { if (isPlaying) pause() else play() } }
              Ic(Icons.Default.FastForward, "Berikutnya", 28.dp) { player?.seekToNext() }
            }
          }
        }
      }

      AnimatedVisibility(showPlayer && now != null, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
        val s = now ?: return@AnimatedVisibility
        val bg = lerp(accent, Color.Black, .55f)
        Box(Modifier.fillMaxSize().background(bg)) {
          AsyncImage(s.art, null, Modifier.fillMaxWidth().fillMaxHeight(.64f), contentScale = ContentScale.Crop)
          Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, .38f to Color.Transparent, .62f to bg, 1f to bg)))
          Box(Modifier.statusBarsPadding().padding(8.dp)) { Ic(Icons.Default.KeyboardArrowDown, "Tutup", 32.dp) { showPlayer = false } }
          Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(24.dp, 0.dp, 24.dp, 12.dp)) {
            Row(Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(50)).background(Color.Black.copy(.3f)).padding(4.dp)) {
              Text("Audio", Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(.2f)).padding(28.dp, 12.dp), color = Color.White)
              Text("Video", Modifier.clickable { toast("Video belum tersedia") }.padding(28.dp, 12.dp), color = Color.White.copy(.7f))
            }
            Row(Modifier.padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
              Column(Modifier.weight(1f)) {
                Text(s.title, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(s.artist.removeSuffix(" - Topic"), maxLines = 1, color = Color.White.copy(.75f), fontSize = 18.sp)
              }
              Circle(if (isFav(s)) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorit") { toggleFav(s) }
              Spacer(Modifier.width(8.dp))
              Box {
                Circle(Icons.Default.MoreVert, "Menu") { menu = true }
                DropdownMenu(menu, { menu = false }) {
                  DropdownMenuItem({ Text("Unduh") }, { menu = false; download(s) })
                  lists.keys.filter { it !in setOf("Riwayat", "Unduhan", "Favorit") }.forEach { k ->
                    DropdownMenuItem({ Text("Tambah ke $k") }, { menu = false; put(k, (lists[k].orEmpty() + s).distinctBy { it.url }) })
                  }
                }
              }
            }
            val sc = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(.3f))
            Slider(drag ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f, { drag = it },
              Modifier.padding(top = 24.dp), colors = sc, onValueChangeFinished = { drag?.let { player?.seekTo((it * dur).toLong()) }; drag = null })
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(fmt(pos), Modifier.weight(1f), color = Color.White.copy(.8f))
              if (format.isNotEmpty()) Text(format, Modifier.border(1.dp, Color.White.copy(.4f), RoundedCornerShape(50)).padding(12.dp, 4.dp), color = Color.White.copy(.8f), fontSize = 13.sp)
              Text("-" + fmt((dur - pos).coerceAtLeast(0)), Modifier.weight(1f), color = Color.White.copy(.8f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Ic(Icons.Default.Shuffle, "Acak", 28.dp, if (shuffle) Color.White else Color.White.copy(.5f)) { player?.shuffleModeEnabled = !shuffle }
              Ic(Icons.Default.FastRewind, "Sebelumnya", 48.dp) { player?.seekToPrevious() }
              Ic(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Putar", 72.dp) { player?.run { if (isPlaying) pause() else play() } }
              Ic(Icons.Default.FastForward, "Berikutnya", 48.dp) { player?.seekToNext() }
              Ic(if (repeat == 1) Icons.Default.RepeatOne else Icons.Default.Repeat, "Ulang", 28.dp, if (repeat == 0) Color.White.copy(.5f) else Color.White) {
                player?.repeatMode = when (repeat) { 0 -> 2; 2 -> 1; else -> 0 }
              }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Default.VolumeDown, null, tint = Color.White.copy(.7f))
              Slider(vol, { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (it * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).toInt(), 0) }, Modifier.weight(1f), colors = sc)
              Icon(Icons.Default.VolumeUp, null, tint = Color.White.copy(.7f))
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
              Ic(Icons.Default.ChatBubbleOutline, "Lirik", 28.dp) { panel = "lyrics" }
              Ic(Icons.Default.QueueMusic, "Antrean", 28.dp) { panel = "queue" }
              Ic(Icons.Default.Share, "Bagikan", 28.dp) {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${s.title} - ${s.artist}\n${s.url}"), null))
              }
              Ic(Icons.Default.Bedtime, "Timer tidur", 28.dp, if (sleepJob != null) Color(0xFF8AB4FF) else Color.White) { sleepAsk = true }
            }
          }
          if (panel != null) Column(Modifier.fillMaxSize().background(bg.copy(.97f)).statusBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
              Ic(Icons.Default.KeyboardArrowDown, "Tutup", 32.dp) { panel = null }
              Text(if (panel == "lyrics") "Lirik" else "Antrean", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            if (panel == "lyrics") {
              val l = lyrics
              val active = l?.indexOfLast { it.first in 0..pos } ?: -1
              val st = rememberLazyListState()
              LaunchedEffect(active) { if (active >= 0) st.animateScrollToItem(maxOf(active - 2, 0)) }
              LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp), st, PaddingValues(bottom = 120.dp)) {
                if (l == null) item { Text("Memuat lirik…", color = Color.White) }
                else if (l.isEmpty()) item { Text("Lirik tidak ditemukan", color = Color.White) }
                else itemsIndexed(l) { i, line ->
                  Text(line.second, Modifier.padding(vertical = 8.dp), fontSize = 26.sp, fontWeight = FontWeight.Bold,
                    color = Color.White.copy(if (i == active || line.first < 0) 1f else .35f))
                }
              }
            } else {
              val q = player?.let { p -> (0 until p.mediaItemCount).map { p.getMediaItemAt(it) } }.orEmpty()
              LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 60.dp)) {
                itemsIndexed(q) { i, m ->
                  Row(Modifier.fillMaxWidth().clickable { player?.seekTo(i, 0) }.padding(20.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover("${m.mediaMetadata.artworkUri}", 48.dp, 10.dp)
                    Column(Modifier.padding(start = 12.dp)) {
                      Text("${m.mediaMetadata.title}", maxLines = 1, color = if (m.mediaId == s.url) Color(0xFF8AB4FF) else Color.White)
                      Text("${m.mediaMetadata.artist}", maxLines = 1, color = Color.White.copy(.6f), fontSize = 13.sp)
                    }
                  }
                }
              }
            }
          }
        }
      }
    }

    if (sleepAsk) AlertDialog(onDismissRequest = { sleepAsk = false }, confirmButton = {}, title = { Text("Timer tidur") }, text = {
      Column {
        listOf(15, 30, 60).forEach { m ->
          TextButton({ sleepAsk = false; sleepJob?.cancel(); sleepJob = scope.launch { delay(m * 60_000L); player?.pause(); sleepJob = null }; toast("Berhenti dalam $m menit") }) { Text("$m menit") }
        }
        TextButton({ sleepAsk = false; sleepJob?.cancel(); sleepJob = null }) { Text("Matikan timer") }
      }
    })
  }
}
