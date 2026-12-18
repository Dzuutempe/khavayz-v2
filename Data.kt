package id.khavayz

import android.app.Application
import android.content.Context
import org.json.*
import okhttp3.*
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.*
import org.schabi.newpipe.extractor.downloader.*
import org.schabi.newpipe.extractor.stream.*
import java.io.File

val http = OkHttpClient()

class App : Application() {
  override fun onCreate() {
    super.onCreate()
    NewPipe.init(object : Downloader() {
      override fun execute(r: org.schabi.newpipe.extractor.downloader.Request): org.schabi.newpipe.extractor.downloader.Response {
        val b = okhttp3.Request.Builder().url(r.url()).method(r.httpMethod(), r.dataToSend()?.toRequestBody())
          .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0")
        r.headers().forEach { (k, v) -> b.removeHeader(k); v.forEach { b.addHeader(k, it) } }
        http.newCall(b.build()).execute().use {
          return org.schabi.newpipe.extractor.downloader.Response(it.code, it.message, it.headers.toMultimap(), it.body?.string(), it.request.url.toString())
        }
      }
    })
  }
}

data class Song(val url: String, val title: String, val artist: String, val art: String) {
  val id get() = url.substringAfter("v=").substringBefore("&")
  fun file(c: Context) = File(c.filesDir, "$id.audio")
  fun json() = JSONObject().put("u", url).put("t", title).put("a", artist).put("i", art)
}

object YT {
  fun search(q: String): List<Song> {
    val ex = ServiceList.YouTube.getSearchExtractor(q, listOf("music_songs"), "")
    ex.fetchPage()
    return ex.initialPage.items.filterIsInstance<StreamInfoItem>().map {
      Song(it.url, it.name, it.uploaderName ?: "", it.thumbnails.lastOrNull()?.url ?: "")
    }
  }
  fun stream(url: String): String = StreamInfo.getInfo(ServiceList.YouTube, url).audioStreams
    .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
    .maxByOrNull { it.averageBitrate }?.content ?: error("Audio tidak tersedia")

  fun download(c: Context, s: Song) {
    val req = okhttp3.Request.Builder().url(stream(s.url)).header("Range", "bytes=0-").build()
    val tmp = File(c.filesDir, "${s.id}.part")
    http.newCall(req).execute().use { r ->
      check(r.isSuccessful) { "HTTP ${r.code}" }
      tmp.outputStream().use { r.body!!.byteStream().copyTo(it) }
    }
    check(tmp.renameTo(s.file(c))) { "Gagal menyimpan" }
  }

  /** Daftar (detik ms, baris); waktu -1 bila lirik tidak sinkron. */
  fun lyrics(s: Song): List<Pair<Long, String>> {
    val u = HttpUrl.Builder().scheme("https").host("lrclib.net").addPathSegments("api/search")
      .addQueryParameter("track_name", s.title).addQueryParameter("artist_name", s.artist.removeSuffix(" - Topic")).build()
    val a = http.newCall(okhttp3.Request.Builder().url(u).build()).execute().use { JSONArray(it.body!!.string()) }
    val all = (0 until a.length()).map { a.getJSONObject(it) }
    val hit = all.firstOrNull { !it.isNull("syncedLyrics") } ?: all.firstOrNull() ?: return emptyList()
    if (hit.isNull("syncedLyrics")) return hit.optString("plainLyrics").lines().map { -1L to it }
    val re = Regex("""\[(\d+):(\d+(?:\.\d+)?)]\s*(.*)""")
    return hit.getString("syncedLyrics").lines().mapNotNull { l ->
      re.find(l)?.destructured?.let { (m, sec, t) -> (m.toLong() * 60000 + (sec.toDouble() * 1000).toLong()) to t }
    }
  }
}

class Store(c: Context) {
  private val p = c.getSharedPreferences("khavayz", 0)
  fun load(): Map<String, List<Song>> {
    val o = JSONObject(p.getString("lists", "{}")!!)
    return o.keys().asSequence().associateWith { k ->
      val a = o.getJSONArray(k)
      (0 until a.length()).map { a.getJSONObject(it).run { Song(getString("u"), getString("t"), getString("a"), getString("i")) } }
    }
  }
  fun save(m: Map<String, List<Song>>) =
    p.edit().putString("lists", JSONObject().apply { m.forEach { (k, v) -> put(k, JSONArray(v.map { it.json() })) } }.toString()).apply()
}

/** CSV hasil ekspor Exportify -> daftar "judul artis". */
fun parseCsv(text: String): List<String> {
  val rows = text.lines().filter { it.isNotBlank() }.map { line ->
    Regex("""("(?:[^"]|"")*"|[^,]*)(?:,|$)""").findAll(line).map { it.groupValues[1].removeSurrounding("\"").replace("\"\"", "\"") }.toList()
  }
  val head = rows.firstOrNull() ?: return emptyList()
  val t = head.indexOfFirst { it.contains("Track Name") }
  val a = head.indexOfFirst { it.contains("Artist Name") }
  require(t >= 0 && a >= 0) { "Kolom Track Name / Artist Name tidak ada" }
  return rows.drop(1).mapNotNull { r -> r.getOrNull(t)?.let { "$it ${r.getOrNull(a).orEmpty()}" } }
}
