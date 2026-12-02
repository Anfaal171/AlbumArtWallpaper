package com.anfaal.albumartwallpaper

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

// Shared between the music listener and the wallpaper
object ArtState {
    @Volatile
    var current: Bitmap? = null // null = show the default image
    val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun set(b: Bitmap?) {
        current = b
        for (l in listeners) l()
    }
}

class ArtWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = ArtEngine()

    inner class ArtEngine : Engine() {
        private val ui = Handler(Looper.getMainLooper())
        private val io = Executors.newSingleThreadExecutor()
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private var w = 0
        private var h = 0
        private var shown: Bitmap? = null
        private var next: Bitmap? = null
        private var start = 0L
        private var visible = false
        private var dead = false
        private var gen = 0
        private val fadeMs = 700f
        private val onChange: () -> Unit = { ui.post { prepare(true) } }
        private val tick = Runnable { draw() }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            ArtState.listeners.add(onChange)
        }

        override fun onDestroy() {
            dead = true
            ArtState.listeners.remove(onChange)
            ui.removeCallbacksAndMessages(null)
            io.shutdownNow()
            super.onDestroy()
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            if (v) {
                val n = next
                if (n != null) {
                    shown = n
                    next = null
                }
                drawFrame(1f)
            } else {
                ui.removeCallbacks(tick)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            w = width
            h = height
            prepare(false)
        }

        private fun prepare(animate: Boolean) {
            if (dead || w == 0 || h == 0) return
            val art = ArtState.current
            val my = ++gen
            val ww = w
            val hh = h
            try {
                io.execute {
                    val frame = render(art, ww, hh)
                    ui.post { if (my == gen) show(frame, animate) }
                }
            } catch (e: Exception) {
            }
        }

        private fun show(frame: Bitmap, animate: Boolean) {
            if (dead) return
            if (!animate || shown == null || !visible) {
                shown = frame
                next = null
                ui.removeCallbacks(tick)
                drawFrame(1f)
                return
            }
            val n = next
            if (n != null) {
                val snap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = Canvas(snap)
                shown?.let { c.drawBitmap(it, 0f, 0f, null) }
                paint.alpha = (255 * progress()).toInt()
                c.drawBitmap(n, 0f, 0f, paint)
                paint.alpha = 255
                shown = snap
            }
            next = frame
            start = SystemClock.uptimeMillis()
            ui.removeCallbacks(tick)
            ui.post(tick)
        }

        private fun progress(): Float {
            val t = ((SystemClock.uptimeMillis() - start) / fadeMs).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        private fun draw() {
            if (dead || !visible) return
            val n = next
            val p = if (n == null) 1f else progress()
            drawFrame(p)
            if (n != null) {
                if (p >= 1f) {
                    shown = n
                    next = null
                } else {
                    ui.postDelayed(tick, 16)
                }
            }
        }

        private fun drawFrame(p: Float) {
            val holder = surfaceHolder
            val canvas: Canvas? = try {
                holder.lockCanvas()
            } catch (e: Exception) {
                null
            }
            if (canvas == null) return
            try {
                val base = shown
                if (base != null) canvas.drawBitmap(base, 0f, 0f, null) else canvas.drawColor(Color.BLACK)
                val n = next
                if (n != null) {
                    paint.alpha = (255 * p).toInt()
                    canvas.drawBitmap(n, 0f, 0f, paint)
                    paint.alpha = 255
                }
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (e: Exception) {
                }
            }
        }

        // Builds a screen-sized frame (center-crop) from the art, or the default image
        private fun render(art: Bitmap?, sw: Int, sh: Int): Bitmap {
            val out = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val p = Paint(Paint.FILTER_BITMAP_FLAG)
            val src = art ?: loadDefault(sw, sh)
            if (src == null) {
                c.drawColor(Color.parseColor("#121212"))
                return out
            }
            val scale = maxOf(sw / src.width.toFloat(), sh / src.height.toFloat())
            val cw = minOf(src.width, (sw / scale).toInt())
            val ch = minOf(src.height, (sh / scale).toInt())
            val cx = (src.width - cw) / 2
            val cy = (src.height - ch) / 2
            c.drawBitmap(src, Rect(cx, cy, cx + cw, cy + ch), Rect(0, 0, sw, sh), p)
            return out
        }

        private fun loadDefault(pw: Int, ph: Int): Bitmap? {
            val f = File(filesDir, "default.jpg")
            if (!f.exists()) return null
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeFile(f.path, o)
            var s = 1
            while (o.outWidth / (s * 2) >= pw && o.outHeight / (s * 2) >= ph) s *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = s
            return BitmapFactory.decodeFile(f.path, o2)
        }
    }
}
