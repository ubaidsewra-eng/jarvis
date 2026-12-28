package me.jarvis
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.*

class Main : Activity() {
  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    val p = getSharedPreferences("j", MODE_PRIVATE)
    val key = EditText(this).apply { hint = "Gemini API key"; setText(p.getString("key", "")); inputType = 129 }
    fun button(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
    setContentView(LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(48, 160, 48, 48)
      addView(key)
      addView(button("1. Allow permissions") {
        requestPermissions(arrayOf("android.permission.RECORD_AUDIO", "android.permission.READ_CONTACTS",
          "android.permission.CALL_PHONE", "android.permission.POST_NOTIFICATIONS"), 1)
      })
      addView(button("2. Allow display over other apps") {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
      })
      addView(button("3. Start Jarvis") {
        p.edit().putString("key", key.text.toString().trim()).apply()
        if (checkSelfPermission("android.permission.RECORD_AUDIO") == 0)
          startForegroundService(Intent(this@Main, Wake::class.java))
        else Toast.makeText(this@Main, "Allow the microphone first", Toast.LENGTH_LONG).show()
      })
      addView(button("Stop") { stopService(Intent(this@Main, Wake::class.java)) })
    })
  }
}
