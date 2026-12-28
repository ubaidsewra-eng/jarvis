package me.jarvis
import android.animation.ObjectAnimator
import android.app.*
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.*
import android.widget.*

class Main : Activity() {
  private fun box(color: String, r: Float) = GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = r }
  private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
  private lateinit var chat: TextView
  private lateinit var scroll: ScrollView

  private fun button(t: String, f: () -> Unit) = Button(this).apply {
    text = t; isAllCaps = false; setTextColor(Color.WHITE); background = box("#1C2440", 40f); setOnClickListener { f() }
  }

  private fun send(cmd: String?) {
    if (checkSelfPermission("android.permission.RECORD_AUDIO") != 0) return setup()
    startForegroundService(Intent(this, Wake::class.java).putExtra("cmd", cmd))
  }

  private fun setup() {
    val p = getSharedPreferences("j", MODE_PRIVATE)
    val key = EditText(this).apply { hint = "Gemini API key"; setText(p.getString("key", "")); inputType = 129 }
    val l = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), dp(10)); addView(key)
      addView(button("Allow mic, contacts and calls") {
        requestPermissions(arrayOf("android.permission.RECORD_AUDIO", "android.permission.READ_CONTACTS",
          "android.permission.CALL_PHONE", "android.permission.POST_NOTIFICATIONS"), 1)
      })
      addView(button("Allow display over other apps") {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
      })
    }
    AlertDialog.Builder(this).setTitle("Setup").setView(l)
      .setPositiveButton("Save") { _, _ -> p.edit().putString("key", key.text.toString().trim()).apply() }.show()
  }

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    val logo = ImageView(this).apply { setImageDrawable(applicationInfo.loadIcon(packageManager)) }
    val title = TextView(this).apply { text = "O R I O N"; textSize = 26f; setTextColor(Color.parseColor("#5EE7FF")); gravity = Gravity.CENTER }
    val orb = TextView(this).apply {
      text = "TAP TO TALK"; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
      background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.parseColor("#5EE7FF"), Color.parseColor("#5B3DF5"))).apply { shape = GradientDrawable.OVAL }
      setOnClickListener { send("listen") }
    }
    for (prop in listOf("scaleX", "scaleY")) ObjectAnimator.ofFloat(orb, prop, 0.94f, 1.04f).apply {
      duration = 1400; repeatCount = -1; repeatMode = 2; start()
    }
    chat = TextView(this).apply { textSize = 16f; setTextColor(Color.WHITE); setTextIsSelectable(true); setPadding(dp(14), dp(14), dp(14), dp(14)) }
    scroll = ScrollView(this).apply { background = box("#131A30", 40f); addView(chat) }
    val input = EditText(this).apply { hint = "Type a command"; setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
    fun row(vararg v: View) = LinearLayout(this).apply { for (x in v) addView(x, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(4), dp(4), 0) }) }
    setContentView(LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; fitsSystemWindows = true
      setBackgroundColor(Color.parseColor("#0B1020")); setPadding(dp(16), dp(12), dp(16), dp(12))
      addView(logo, LinearLayout.LayoutParams(dp(56), dp(56)))
      addView(title)
      addView(orb, LinearLayout.LayoutParams(dp(130), dp(130)).apply { setMargins(0, dp(14), 0, dp(14)) })
      addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
      addView(row(input, button("Send") { val t = input.text.toString().trim(); if (t.isNotEmpty()) send(t); input.setText("") }))
      addView(row(button("Create image") { startActivity(Intent(this@Main, Studio::class.java)) }, button("Setup") { setup() }))
      addView(row(button("Start") { send(null) }, button("Stop") { stopService(Intent(this@Main, Wake::class.java)) }))
    })
  }

  private fun refresh() {
    chat.text = if (Wake.log.isEmpty()) "1. Tap Setup\n2. Tap Start\n3. Say \"Orion\"\n\nTry: open YouTube, torch on, what time is it" else Wake.log.toString()
    scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
  }
  override fun onResume() { super.onResume(); Wake.visible = true; Wake.changed = { refresh() }; refresh() }
  override fun onPause() { super.onPause(); Wake.visible = false; Wake.changed = null }
}
