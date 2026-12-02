package com.anfaal.albumartwallpaper

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

class ArtListenerService : NotificationListenerService() {

    private val spotify = "com.spotify.music"
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newCachedThreadPool()
    private val callbacks = mutableMapOf<MediaController, MediaController.Callback>()
    private val seq = AtomicInteger()
    private var lastKey = ""
    private var pending: Runnable? = null
    private var stopJob: Runnable? = null
    private lateinit var msm: MediaSessionManager
    private lateinit var me: ComponentName

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener {
        attach(it ?: emptyList())
    }

    override fun onListenerConnected() {
        msm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        me = ComponentName(this, ArtListenerService::class.java)
        msm.addOnActiveSessionsChangedListener(sessionsListener, me)
        attach(msm.getActiveSessions(me))
    }

    override fun onListenerDisconnected() {
        if (::msm.isInitialized) msm.removeOnActiveSessionsChangedListener(sessionsListener)
        callbacks.forEach { (c, cb) -> c.unregisterCallback(cb) }
        callbacks.clear()
        try {
            requestRebind(ComponentName(this, ArtListenerService::class.java))
        } catch (e: Exception) {
        }
    }

    private fun attach(list: List<MediaController>) {
        val spot = list.filter { it.packageName == spotify }
        callbacks.keys.filter { c -> spot.none { it.sessionToken == c.sessionToken } }.forEach {
            it.unregisterCallback(callbacks.remove(it)!!)
        }
        spot.forEach { c ->
            if (callbacks.keys.none { it.sessionToken == c.sessionToken }) {
                val cb = object : MediaController.Callback() {
                    override fun onMetadataChanged(m: MediaMetadata?) { evaluate() }
                    override fun onPlaybackStateChanged(s: PlaybackState?) { evaluate() }
                    override fun onSessionDestroyed() { evaluate() }
                }
                c.registerCallback(cb, main)
                callbacks[c] = cb
            }
        }
        evaluate()
    }

    private fun evaluate() {
        val playing = callbacks.keys.firstOrNull {
            val s = it.playbackState?.state
            s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING
        }
        if (playing == null) {
            // Nothing playing: go back to the default wallpaper after a short grace period
            if (stopJob == null && (ArtState.current != null || lastKey.isNotEmpty())) {
                val job = Runnable {
                    stopJob = null
                    seq.incrementAndGet()
                    lastKey = ""
                    ArtState.set(null)
                }
                stopJob = job
                main.postDelayed(job, 4000)
            }
            return
        }
        stopJob?.let {
            main.removeCallbacks(it)
            stopJob = null
        }
        val m = playing.metadata ?: return
        val title = m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return
        val artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val album = m.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val key = "$title|$artist|$album"
        if (key == lastKey) return
        lastKey = key
        val spotifyArt = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val my = seq.incrementAndGet()
        pending?.let { main.removeCallbacks(it) }
        val job = Runnable { pool.execute { load(my, title, artist, album, spotifyArt) } }
        pending = job
        main.postDelayed(job, 300)
    }

    private fun push(my: Int, b: Bitmap) {
        if (my != seq.get()) return
        ArtState.set(b)
    }

    private fun load(my: Int, title: String, artist: String, album: String, fallback: Bitmap?) {
        try {
            val f = pool.submit(Callable<Bitmap?> { fetchItunes(title, artist, album) })
            var shownSomething = false
            val art = try {
                f.get(1200, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                null
            }
            if (art != null) {
                push(my, art)
                shownSomething = true
            } else {
                // iTunes is slow: show Spotify's art now, upgrade when the hi-res one arrives
                if (fallback != null) {
                    push(my, fallback)
                    shownSomething = true
                }
                val late = try {
                    f.get(6, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    null
                }
                if (late != null) {
                    push(my, late)
                    shownSomething = true
                }
            }
            if (!shownSomething) main.post { if (my == seq.get()) lastKey = "" }
        } catch (t: Throwable) {
            t.printStackTrace()
        }
    }

    private fun like(x: String, y: String) =
        x.isNotEmpty() && y.isNotEmpty() && (x.contains(y) || y.contains(x))

    private fun fetchItunes(title: String, artist: String, album: String): Bitmap? {
        try {
            val firstArtist = artist.split(",", "&", ";")[0].trim()
            val term = URLEncoder.encode("$title $firstArtist", "UTF-8")
            val json = httpGet("https://itunes.apple.com/search?term=$term&media=music&entity=song&limit=10")
            val results = JSONObject(json).getJSONArray("results")
            val tl = title.lowercase()
            val fa = firstArtist.lowercase()
            val al = album.lowercase()
            var bestUrl: String? = null
            var bestScore = 0
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                val a = r.optString("artistName").lowercase()
                val t = r.optString("trackName").lowercase()
                val c = r.optString("collectionName").lowercase()
                if (!like(a, fa) || !like(t, tl)) continue
                val score = 2 + (if (like(c, al)) 1 else 0)
                if (score > bestScore) {
                    bestScore = score
                    bestUrl = r.optString("artworkUrl100")
                }
            }
            val base = bestUrl ?: return null
            return download(base.replace("100x100bb", "1500x1500bb"))
                ?: download(base.replace("100x100bb", "1000x1000bb"))
        } catch (e: Exception) {
            return null
        }
    }

    private fun httpGet(u: String): String {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 3000
        c.readTimeout = 3000
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    private fun download(u: String): Bitmap? = try {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 3000
        c.readTimeout = 6000
        c.inputStream.use { BitmapFactory.decodeStream(it) }
    } catch (t: Throwable) {
        null
    }
}
