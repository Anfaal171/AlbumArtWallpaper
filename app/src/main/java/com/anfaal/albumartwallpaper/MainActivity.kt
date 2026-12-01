package com.anfaal.albumartwallpaper

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.widget.*

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        root.addView(TextView(this).apply { text = "Album Art Wallpaper"; textSize = 24f })
        status = TextView(this).apply { textSize = 16f; setPadding(0, pad, 0, pad) }
        root.addView(status)

        root.addView(Button(this).apply {
            text = "1. Grant Notification Access"
            setOnClickListener { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) }
        })
        root.addView(Button(this).apply {
            text = "2. Disable battery optimization"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")))
            }
        })

        root.addView(TextView(this).apply { text = "Apply wallpaper to:"; setPadding(0, pad, 0, 0) })
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        val group = RadioGroup(this)
        listOf("both" to "Home + Lock", "home" to "Home only", "lock" to "Lock only").forEach { (k, label) ->
            group.addView(RadioButton(this).apply {
                text = label; tag = k; id = android.view.View.generateViewId()
                isChecked = prefs.getString("target", "both") == k
            })
        }
        group.setOnCheckedChangeListener { g, id ->
            prefs.edit().putString("target", g.findViewById<RadioButton>(id).tag as String).apply()
        }
        root.addView(group)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        val on = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true
        status.text = if (on) "Notification access: ON.\nPlay a song on Spotify and the wallpaper will follow."
        else "Notification access: OFF. Tap step 1."
        if (on) NotificationListenerService.requestRebind(
            ComponentName(this, ArtListenerService::class.java))
    }
}
