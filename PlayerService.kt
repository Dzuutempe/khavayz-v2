package id.khavayz

import android.net.Uri
import androidx.media3.common.*
import androidx.media3.datasource.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.*
import com.google.common.util.concurrent.Futures

class PlayerService : MediaSessionService() {
  private var session: MediaSession? = null
  override fun onCreate() {
    super.onCreate()
    val source = ResolvingDataSource.Factory(DefaultDataSource.Factory(this)) { spec ->
      if (spec.uri.host?.contains("youtube") == true) spec.withUri(Uri.parse(YT.stream(spec.uri.toString()))) else spec
    }
    val player = ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(source))
      .setAudioAttributes(AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build()
    session = MediaSession.Builder(this, player).setCallback(object : MediaSession.Callback {
      override fun onAddMediaItems(s: MediaSession, c: MediaSession.ControllerInfo, items: MutableList<MediaItem>) =
        Futures.immediateFuture(items.map { it.buildUpon().setUri(it.requestMetadata.mediaUri).build() }.toMutableList())
    }).build()
  }
  override fun onGetSession(c: MediaSession.ControllerInfo) = session
  override fun onDestroy() { session?.run { player.release(); release() }; session = null; super.onDestroy() }
}
