package bike.phone

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import bike.shared.Pumps
import bike.shared.Spot
import bike.shared.metresBetween

/** What the home cards need: the nearest petrol pump and the song. Main thread only. */
object Cards {
    // ---- the pump, from the offline map

    var pump: Place? = null; private set
    var noMap = false; private set
    private var pumpFrom: Spot? = null
    private var pumpAt = 0L
    private var looking = false

    /** Looks again once we have moved. [done] is called only when something new was found out. */
    fun lookForPump(from: Spot, done: () -> Unit) {
        val old = pumpFrom
        if (looking || old != null && metresBetween(old, from) < 200 && (pump != null || SystemClock.elapsedRealtime() - pumpAt < 10_000)) return
        looking = true
        Maps.pump(from) { p, map ->
            looking = false; pumpFrom = from; pumpAt = SystemClock.elapsedRealtime(); noMap = !map
            pump = p?.let { Place(Pumps.short(it.second), spot = it.first) }
            done()
        }
    }
    fun forget() { pumpFrom = null }

    // ---- the song. Android shares it with apps that may read notifications. It is never logged.

    class Song(val title: String, val artist: String, val playing: Boolean)

    private fun player(c: Context): MediaController? = try {
        val all = c.getSystemService(MediaSessionManager::class.java).getActiveSessions(ComponentName(c, MapsListener::class.java))
        all.firstOrNull { playing(it) && title(it) != null } ?: all.firstOrNull { it.packageName == SPOTIFY && title(it) != null }
    } catch (e: SecurityException) { null }

    private fun playing(m: MediaController) = m.playbackState?.state.let { it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING }
    private fun title(m: MediaController) = m.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }

    fun song(c: Context): Song? = player(c)?.let { Song(title(it)!!, it.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(), playing(it)) }

    /** The next song, or play when it is paused. False when there is no player. */
    fun next(c: Context): Boolean {
        val p = player(c) ?: return false
        if (playing(p)) p.transportControls.skipToNext() else p.transportControls.play()
        return true
    }

    private const val SPOTIFY = "com.spotify.music"
}
