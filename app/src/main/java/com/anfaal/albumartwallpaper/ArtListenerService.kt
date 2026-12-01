package com.anfaal.albumartwallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.graphics.*
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class ArtListenerService : NotificationListenerService() {

    private val spotify = "com.spotify.music"
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val callbacks = mutableMapOf<MediaController, MediaController.Callback>()
    private val seq = AtomicInteger()
    private var lastKey = ""
    private var pending: Runnable? = null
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
    }

    private fun attach(list: List<MediaController>) {
        callbacks.keys.filter { c -> list.none { it.sessionToken == c.sessionToken } }.forEach {
            it.unregisterCallback(callbacks.remove(it)!!)
        }
        list.filter { it.packageName == spotify }.forEach { c ->
            if (callbacks.keys.none { it.sessionToken == c.sessionToken }) {
                val cb = object : MediaController.Callback() {
                    override fun onMetadataChanged(m: MediaMetadata?) { onMeta(m) }
                }
                c.registerCallback(cb, main)
                callbacks[c] = cb
            }
            onMeta(c.metadata)
        }
    }

    private fun onMeta(m: MediaMetadata?) {
        m ?: return
        val title = m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return
        val artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val album = m.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val spotifyArt = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val key = "$title|$artist|$album"
        if (key == lastKey) return
        lastKey = key
        val my = seq.incrementAndGet()
        // Debounce: if the song is skipped quickly, only the last one is applied
        pending?.let { main.removeCallbacks(it) }
        pending = Runnable {
            worker.execute { update(my, title, artist, album, spotifyArt) }
        }.also { main.postDelayed(it, 1500) }
    }

    private fun update(my: Int, title: String, artist: String, album: String, fallback: Bitmap?) {
        try {
            val art = fetchItunes(title, artist, album) ?: fallback ?: return
            if (my != seq.get()) return // a newer song arrived meanwhile
            val dm = resources.displayMetrics
            val out = cropFill(art, dm.widthPixels, dm.heightPixels)
            val flags = when (getSharedPreferences("p", MODE_PRIVATE).getString("target", "both")) {
                "home" -> WallpaperManager.FLAG_SYSTEM
                "lock" -> WallpaperManager.FLAG_LOCK
                else -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
            }
            WallpaperManager.getInstance(this).setBitmap(out, null, true, flags)
        } catch (t: Throwable) {
            t.printStackTrace()
        }
    }

    private fun like(x: String, y: String) =
        x.isNotEmpty() && y.isNotEmpty() && (x.contains(y) || y.contains(x))

    // Looks the song up on iTunes and downloads the high-res cover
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
            return download(base.replace("100x100bb", "3000x3000bb"))
                ?: download(base.replace("100x100bb", "1200x1200bb"))
        } catch (e: Exception) {
            return null
        }
    }

    private fun httpGet(u: String): String {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    private fun download(u: String): Bitmap? = try {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.inputStream.use { BitmapFactory.decodeStream(it) }
    } catch (t: Throwable) {
        null
    }

    // Fills the whole screen with the art (center-crop)
    private fun cropFill(art: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val scale = maxOf(w / art.width.toFloat(), h / art.height.toFloat())
        val sw = (w / scale).toInt().coerceAtMost(art.width)
        val sh = (h / scale).toInt().coerceAtMost(art.height)
        val sx = (art.width - sw) / 2
        val sy = (art.height - sh) / 2
        c.drawBitmap(art, Rect(sx, sy, sx + sw, sy + sh), Rect(0, 0, w, h), p)
        return out
    }
}
