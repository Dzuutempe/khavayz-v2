package id.khavayz

import android.content.ComponentName
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.palette.graphics.Palette
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
  private var player: MediaController? = null
  private lateinit var web: WebView
  private val ui = Handler(Looper.getMainLooper())
  private var accent = "70,20,20"
  private var accentD = "30,10,10"
  private var accentFor = ""
  private var sleep: Runnable? = null
  private var pickCb = ""
  private var inT = 0
  private var inB = 0
  private var kb = false
  private val audio by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }

  private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    val cb = pickCb
    if (uri == null) { fail(cb, "Dibatalkan"); return@registerForActivityResult }
    Thread {
      try {
        val names = parseCsv(contentResolver.openInputStream(uri)!!.bufferedReader().readText())
        toast("Mencari ${names.size} lagu…")
        val found = names.mapNotNull { runCatching { YT.search(it).firstOrNull() }.getOrNull() }
        done(cb, JSONArray(found.map { it.json() }).toString())
      } catch (e: Exception) { fail(cb, e.message ?: "Gagal") }
    }.start()
  }

  private val tick = object : Runnable { override fun run() { push(); ui.postDelayed(this, 500) } }

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    enableEdgeToEdge()
    if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    web = WebView(this).apply {
      setBackgroundColor(0xFF0C0D11.toInt())
      settings.javaScriptEnabled = true
      settings.domStorageEnabled = true
      settings.mediaPlaybackRequiresUserGesture = false
      addJavascriptInterface(Bridge(), "A")
      webViewClient = object : WebViewClient() { override fun onPageFinished(v: WebView?, u: String?) = pushInsets() }
      loadUrl("file:///android_asset/index.html")
    }
    setContentView(web)
    ViewCompat.setOnApplyWindowInsetsListener(web) { _, ins ->
      val bars = ins.getInsets(WindowInsetsCompat.Type.systemBars())
      val ime = ins.getInsets(WindowInsetsCompat.Type.ime())
      val d = resources.displayMetrics.density
      inT = (bars.top / d).toInt(); inB = (maxOf(bars.bottom, ime.bottom) / d).toInt(); kb = ime.bottom > 0
      pushInsets(); ins
    }
    onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() {
        web.evaluateJavascript("window.onBack?onBack():false") { if (it != "true") moveTaskToBack(true) }
      }
    })
    val f = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlayerService::class.java))).buildAsync()
    f.addListener({ player = f.get(); ui.post(tick) }, ContextCompat.getMainExecutor(this))
  }

  override fun onDestroy() { ui.removeCallbacks(tick); player?.release(); web.destroy(); super.onDestroy() }

  private fun js(s: String) = runOnUiThread { web.evaluateJavascript(s, null) }
  private fun done(cb: String, data: String) = js("__cb($cb,true,${JSONObject.quote(data)})")
  private fun fail(cb: String, msg: String) = js("__cb($cb,false,${JSONObject.quote(msg)})")
  private fun toast(t: String) = runOnUiThread { Toast.makeText(this, t, Toast.LENGTH_SHORT).show() }
  private fun pushInsets() = js("window.setInsets&&setInsets($inT,$inB,$kb)")
  private fun bg(cb: String, f: () -> String) { Thread { try { done(cb, f()) } catch (e: Exception) { fail(cb, e.message ?: "Gagal") } }.start() }
  private fun song(s: String) = JSONObject(s).run { Song(getString("u"), getString("t"), getString("a"), optString("i")) }
  private fun rgb(c: Int, k: Float) = "${(Color.red(c) * k).toInt()},${(Color.green(c) * k).toInt()},${(Color.blue(c) * k).toInt()}"

  private fun loadAccent(art: String, id: String) = Thread {
    runCatching {
      val bm = http.newCall(okhttp3.Request.Builder().url(art).build()).execute().use { BitmapFactory.decodeStream(it.body!!.byteStream()) }
      val p = Palette.from(bm).generate()
      val c = p.getDarkVibrantColor(p.getDarkMutedColor(p.getDominantColor(0xFF462222.toInt())))
      if (accentFor == id) { accent = rgb(c, 1f); accentD = rgb(c, .42f) }
    }
  }.start()

  private fun push() {
    val p = player ?: return
    val m = p.currentMediaItem ?: return
    val art = "${m.mediaMetadata.artworkUri}"
    if (accentFor != m.mediaId) { accentFor = m.mediaId; loadAccent(art, m.mediaId) }
    val f = p.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }?.getTrackFormat(0)
    val label = f?.let {
      val mt = it.sampleMimeType.orEmpty()
      val c = if ("opus" in mt) "Opus" else if ("mp4a" in mt) "AAC" else mt.substringAfter('/')
      if (it.bitrate > 0) "$c · ${it.bitrate / 1000} kbps" else c
    } ?: ""
    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val o = JSONObject().put("u", m.mediaId).put("t", "${m.mediaMetadata.title}").put("a", "${m.mediaMetadata.artist}").put("i", art)
      .put("playing", p.isPlaying).put("pos", p.currentPosition).put("dur", p.duration.coerceAtLeast(0))
      .put("shuf", p.shuffleModeEnabled).put("rep", p.repeatMode).put("fmt", label)
      .put("vol", audio.getStreamVolume(AudioManager.STREAM_MUSIC).toDouble() / max)
      .put("ac", accent).put("acd", accentD).put("idx", p.currentMediaItemIndex).put("prev", p.hasPreviousMediaItem())
    js("window.onState&&onState($o)")
  }

  inner class Bridge {
    @JavascriptInterface fun load(): String = getSharedPreferences("khavayz", 0).getString("lists", "{}")!!
    @JavascriptInterface fun save(s: String) { getSharedPreferences("khavayz", 0).edit().putString("lists", s).apply() }
    @JavascriptInterface fun dls(): String =
      JSONArray(filesDir.list()?.filter { it.endsWith(".audio") }?.map { it.removeSuffix(".audio") }.orEmpty()).toString()
    @JavascriptInterface fun search(cb: String, q: String) = bg(cb) { JSONArray(YT.search(q).map { it.json() }).toString() }
    @JavascriptInterface fun lyrics(cb: String, s: String) = bg(cb) {
      JSONArray(YT.lyrics(song(s)).map { JSONArray().put(it.first).put(it.second) }).toString()
    }
    @JavascriptInterface fun download(cb: String, s: String) = bg(cb) {
      val x = song(s); if (!x.file(this@MainActivity).exists()) YT.download(this@MainActivity, x); "true"
    }
    @JavascriptInterface fun importCsv(cb: String) { ui.post { pickCb = cb; picker.launch(arrayOf("text/*")) } }
    @JavascriptInterface fun play(list: String, i: Int) = ui.post {
      val p = player ?: return@post
      val a = JSONArray(list)
      p.setMediaItems((0 until a.length()).map { k ->
        val s = a.getJSONObject(k).let { Song(it.getString("u"), it.getString("t"), it.getString("a"), it.optString("i")) }
        val uri = if (s.file(this@MainActivity).exists()) Uri.fromFile(s.file(this@MainActivity)) else Uri.parse(s.url)
        MediaItem.Builder().setMediaId(s.url)
          .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
          .setMediaMetadata(MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist).setArtworkUri(Uri.parse(s.art)).build())
          .build()
      }, i, 0)
      p.prepare(); p.play()
    }
    @JavascriptInterface fun toggle() { ui.post { player?.run { if (isPlaying) pause() else play() } } }
    @JavascriptInterface fun next() { ui.post { player?.seekToNext() } }
    @JavascriptInterface fun prev() { ui.post { player?.seekToPrevious() } }
    @JavascriptInterface fun seek(ms: Double) { ui.post { player?.seekTo(ms.toLong()) } }
    @JavascriptInterface fun skipTo(i: Int) { ui.post { player?.seekTo(i, 0) } }
    @JavascriptInterface fun shuffle(on: Boolean) { ui.post { player?.shuffleModeEnabled = on } }
    @JavascriptInterface fun repeat(mode: Int) { ui.post { player?.repeatMode = mode } }
    @JavascriptInterface fun setVol(f: Double) {
      val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
      audio.setStreamVolume(AudioManager.STREAM_MUSIC, (f * max).toInt().coerceIn(0, max), 0)
    }
    @JavascriptInterface fun sleep(min: Int) {
      ui.post {
        sleep?.let { ui.removeCallbacks(it) }; sleep = null
        if (min > 0) { sleep = Runnable { player?.pause() }; ui.postDelayed(sleep!!, min * 60_000L) }
      }
    }
    @JavascriptInterface fun share(text: String) {
      startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }
    @JavascriptInterface fun clearDls() { filesDir.listFiles()?.filter { it.name.endsWith(".audio") }?.forEach { it.delete() } }
    @JavascriptInterface fun bt() { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
    @JavascriptInterface fun toast(m: String) = this@MainActivity.toast(m)
  }
}
