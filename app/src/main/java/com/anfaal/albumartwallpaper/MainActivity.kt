package com.anfaal.albumartwallpaper

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

// Petal, the flower mascot
class PetalView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val coral = Color.parseColor("#F66A50")
    private val ink = Color.parseColor("#1E1A1A")

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        paint.style = Paint.Style.FILL
        paint.color = coral
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            val px = cx + (s * 0.30 * Math.cos(a)).toFloat()
            val py = cy + (s * 0.30 * Math.sin(a)).toFloat()
            canvas.drawCircle(px, py, s * 0.17f, paint)
        }
        canvas.drawCircle(cx, cy, s * 0.30f, paint)

        val ex = s * 0.115f
        val ey = cy - s * 0.03f
        val er = s * 0.11f
        for (dx in floatArrayOf(-ex, ex)) {
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawCircle(cx + dx, ey, er, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = s * 0.018f
            paint.color = ink
            canvas.drawCircle(cx + dx, ey, er, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(cx + dx + s * 0.015f, ey + s * 0.02f, s * 0.055f, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = s * 0.022f
        canvas.drawArc(
            RectF(cx - s * 0.08f, cy + s * 0.02f, cx + s * 0.08f, cy + s * 0.14f),
            20f, 140f, false, paint
        )
    }
}

class Tile(val status: TextView, val done: () -> Boolean)

class MainActivity : Activity() {

    private val cream = Color.parseColor("#FEF4E4")
    private val coral = Color.parseColor("#F66A50")
    private val ink = Color.parseColor("#2A2323")
    private val dim = Color.parseColor("#8A7F78")
    private val green = Color.parseColor("#2FBF71")

    private lateinit var petal: PetalView
    private lateinit var dot: View
    private lateinit var statusTitle: TextView
    private lateinit var statusSub: TextView
    private val tiles = mutableListOf<Tile>()
    private var bob: ObjectAnimator? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Int, oval: Boolean = false): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        if (oval) d.setShape(GradientDrawable.OVAL) else d.cornerRadius = dp(radiusDp).toFloat()
        return d
    }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val tv = TextView(this)
        tv.text = t
        tv.textSize = size
        tv.setTextColor(color)
        tv.typeface = Typeface.create("sans-serif-rounded", if (bold) Typeface.BOLD else Typeface.NORMAL)
        return tv
    }

    private fun mw(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        p.topMargin = dp(top)
        p.bottomMargin = dp(bottom)
        return p
    }

    private fun notifOn() =
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true

    // Opens the Photos / Gallery picker
    private fun pickImage() {
        try {
            val i = if (Build.VERSION.SDK_INT >= 33)
                Intent(MediaStore.ACTION_PICK_IMAGES)
            else
                Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            startActivityForResult(i, 1)
        } catch (e: Exception) {
            val i = Intent(Intent.ACTION_GET_CONTENT)
            i.type = "image/*"
            startActivityForResult(Intent.createChooser(i, "Choose image"), 1)
        }
    }

    private fun tile(
        icon: String, title: String, sub: String,
        main: String, shadow: String, tilt: Float,
        done: () -> Boolean, action: () -> Unit
    ): View {
        val t = LinearLayout(this)
        t.orientation = LinearLayout.VERTICAL
        t.gravity = Gravity.CENTER
        t.setPadding(dp(10), dp(12), dp(10), dp(16))
        val m = rounded(Color.parseColor(main), 22)
        val s = rounded(Color.parseColor(shadow), 22)
        val ld = LayerDrawable(arrayOf<Drawable>(s, m))
        ld.setLayerInset(1, 0, 0, 0, dp(5))
        t.background = ld
        t.rotation = tilt
        t.isClickable = true
        t.setOnClickListener { action() }

        val i = label(icon, 30f, Color.WHITE)
        i.gravity = Gravity.CENTER
        t.addView(i)
        val tt = label(title, 16f, Color.WHITE, true)
        tt.gravity = Gravity.CENTER
        t.addView(tt)
        val ss = label(sub, 12f, Color.parseColor("#E6FFFFFF"))
        ss.gravity = Gravity.CENTER
        t.addView(ss)

        val st = label("", 13f, Color.WHITE, true)
        st.gravity = Gravity.CENTER
        st.setPadding(dp(12), dp(4), dp(12), dp(4))
        val sp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        sp.topMargin = dp(8)
        t.addView(st, sp)

        tiles.add(Tile(st, done))
        return t
    }

    private fun tileLp(): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(0, dp(158), 1f)
        p.setMargins(dp(7), dp(7), dp(7), dp(7))
        return p
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = cream
        window.navigationBarColor = cream
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.setPadding(dp(20), dp(28), dp(20), dp(28))

        root.addView(label("Coverwall", 26f, coral, true))

        petal = PetalView(this)
        val pl = LinearLayout.LayoutParams(dp(150), dp(150))
        pl.topMargin = dp(10)
        root.addView(petal, pl)

        val hi = label("Hi, I'm Petal!", 26f, ink, true)
        hi.gravity = Gravity.CENTER
        root.addView(hi)
        val sub = label("I paint your wallpaper with the cover of every song you play.", 15f, dim)
        sub.gravity = Gravity.CENTER
        sub.setPadding(dp(16), dp(6), dp(16), dp(18))
        root.addView(sub)

        // Status card
        val card = LinearLayout(this)
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        card.background = rounded(Color.WHITE, 22)
        card.setPadding(dp(18), dp(16), dp(18), dp(16))
        card.elevation = dp(2).toFloat()
        dot = View(this)
        val dl = LinearLayout.LayoutParams(dp(14), dp(14))
        dl.rightMargin = dp(14)
        card.addView(dot, dl)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        statusTitle = label("", 17f, ink, true)
        statusSub = label("", 13f, dim)
        col.addView(statusTitle)
        col.addView(statusSub)
        card.addView(col)
        root.addView(card, mw(0, 24))

        val pick = label("Pick your setup", 20f, ink, true)
        pick.gravity = Gravity.CENTER
        root.addView(pick, mw(0, 10))

        val row1 = LinearLayout(this)
        row1.orientation = LinearLayout.HORIZONTAL
        row1.addView(tile("🔔", "Notifications", "See what's playing",
            "#3F8CE4", "#2D6BB8", -2f, { notifOn() }) {
            startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        }, tileLp())
        row1.addView(tile("🔋", "Battery", "Stay awake in background",
            "#4CC9A0", "#34A07C", 2f,
            { (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName) }) {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")))
        }, tileLp())
        root.addView(row1, mw())

        val row2 = LinearLayout(this)
        row2.orientation = LinearLayout.HORIZONTAL
        row2.addView(tile("🖼️", "Default image", "Shown when music stops",
            "#8E7BE0", "#6C5BBE", 2f, { File(filesDir, "default.jpg").exists() }) {
            pickImage()
        }, tileLp())
        row2.addView(tile("✨", "Live wallpaper", "Home + lock screen",
            "#D94F86", "#B03A68", -2f,
            { WallpaperManager.getInstance(this).wallpaperInfo?.packageName == packageName }) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(this, ArtWallpaperService::class.java)))
            } catch (e: Exception) {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            }
        }, tileLp())
        root.addView(row2, mw())

        val open = label("Open Spotify", 18f, Color.WHITE, true)
        open.gravity = Gravity.CENTER
        open.background = rounded(coral, 28)
        open.setPadding(dp(20), dp(16), dp(20), dp(16))
        open.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("spotify:")))
            } catch (e: Exception) {
                Toast.makeText(this, "Spotify isn't installed", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(open, mw(20, 14))

        val tip = label("Tip: in the live wallpaper step, choose Home and lock screens. " +
                "Pause your music for a few seconds and your default image fades back.",
            13f, dim)
        tip.gravity = Gravity.CENTER
        tip.setPadding(dp(10), dp(4), dp(10), 0)
        root.addView(tip)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(cream)
        scroll.isFillViewport = true
        scroll.addView(root)
        setContentView(scroll)
    }

    private fun refresh() {
        val on = notifOn()
        dot.background = rounded(if (on) green else coral, 0, true)
        statusTitle.text = if (on) "Listening for music" else "Notification access is off"
        statusSub.text = if (on) "Play a song on Spotify and I'll do the rest"
        else "Tap the Notifications card to turn it on"
        for (t in tiles) {
            val d = t.done()
            t.status.text = if (d) "✓ Done" else "Tap to set up"
            t.status.background = rounded(Color.parseColor(if (d) "#40FFFFFF" else "#26000000"), 14)
        }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data
        if (req == 1 && res == RESULT_OK && uri != null) {
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    File(filesDir, "default.jpg").outputStream().use { input.copyTo(it) }
                }
                ArtState.set(ArtState.current)
                Toast.makeText(this, "Default wallpaper saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Could not read that image", Toast.LENGTH_SHORT).show()
            }
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        if (notifOn()) NotificationListenerService.requestRebind(
            ComponentName(this, ArtListenerService::class.java))
        val a = ObjectAnimator.ofFloat(petal, "translationY", 0f, -dp(8).toFloat(), 0f)
        a.duration = 1800
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = AccelerateDecelerateInterpolator()
        a.start()
        bob = a
    }

    override fun onPause() {
        super.onPause()
        bob?.cancel()
        petal.translationY = 0f
    }
}
