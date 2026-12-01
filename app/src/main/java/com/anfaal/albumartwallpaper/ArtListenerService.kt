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
import java.util.concurrent.Executors

class ArtListenerService : NotificationListenerService() {

    private val spotify = "com.spotify.music"
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val callbacks = mutableMapOf<MediaController, MediaController.Callback>()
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
        val art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: return
        val key = "${m.getString(MediaMetadata.METADATA_KEY_TITLE)}|" +
                "${m.getString(MediaMetadata.METADATA_KEY_ALBUM)}|" +
                "${m.getString(MediaMetadata.METADATA_KEY_ARTIST)}"
        if (key == lastKey) return
        lastKey = key
        // Debounce: if the song is skipped quickly, only the last one is applied
        pending?.let { main.removeCallbacks(it) }
        pending = Runnable { worker.execute { apply(art) } }.also { main.postDelayed(it, 1500) }
    }

    private fun apply(art: Bitmap) {
        try {
            val dm = resources.displayMetrics
            val w = dm.widthPixels
            val h = dm.heightPixels
            val out = compose(art, w, h)
            val flags = when (getSharedPreferences("p", MODE_PRIVATE).getString("target", "both")) {
                "home" -> WallpaperManager.FLAG_SYSTEM
                "lock" -> WallpaperManager.FLAG_LOCK
                else -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
            }
            WallpaperManager.getInstance(this).setBitmap(out, null, true, flags)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // Blurred, dimmed full-screen background + sharp rounded album art in the middle
    private fun compose(art: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        val small = Bitmap.createScaledBitmap(art, 24, 24, true)
        val s = maxOf(w, h) / 24f
        val dw = 24 * s
        val left = (w - dw) / 2f
        val top = (h - dw) / 2f
        c.drawBitmap(small, Rect(0, 0, 24, 24), RectF(left, top, left + dw, top + dw), p)
        c.drawColor(Color.argb(90, 0, 0, 0))

        val side = (w * 0.86f)
        val x = (w - side) / 2f
        val y = h * 0.40f - side / 2f
        val r = RectF(x, y, x + side, y + side)
        val path = Path().apply { addRoundRect(r, 36f, 36f, Path.Direction.CW) }
        c.save()
        c.clipPath(path)
        c.drawBitmap(art, Rect(0, 0, art.width, art.height), r, p)
        c.restore()
        return out
    }
}
