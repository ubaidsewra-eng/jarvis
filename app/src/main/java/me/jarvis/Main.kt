package me.jarvis
import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.*
import android.widget.*
import kotlin.math.*

class Orb(c: Context) : View(c) {
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
  private var level = 0f
  override fun onDraw(canvas: Canvas) {
    if (width == 0) return
    level += (Wake.level - level) * 0.25f
    val speed = when (Wake.state) { "thinking" -> 4f; "listening", "speaking" -> 2f; else -> 0.6f }
    val t = (System.currentTimeMillis() % 1000000) / 1000f * speed
    val base = min(width, height) * 0.27f
    val boost = when (Wake.state) { "speaking" -> 0.15f + 0.12f * abs(sin(t * 3)); "listening" -> level * 0.5f; else -> 0f }
    paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    listOf("#FF22D3EE", "#FF3B5BFF", "#FFA855F7", "#FFEC4899").forEachIndexed { i, color ->
      val x = width / 2f + cos(t + i * 1.57f) * base * 0.35f
      val y = height / 2f + sin(t * 1.3f + i * 1.57f) * base * 0.35f
      val r = base * (1f + boost + 0.08f * sin(t * 2 + i))
      paint.shader = RadialGradient(x, y, r, Color.parseColor(color), Color.TRANSPARENT, Shader.TileMode.CLAMP)
      canvas.drawCircle(x, y, r, paint)
    }
    postInvalidateOnAnimation()
  }
}

class Main : Activity() {
  private fun box(color: String) = GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = 50f }
  private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
  private lateinit var chat: TextView
  private lateinit var live: TextView
  private lateinit var scroll: ScrollView

  private fun button(t: String, f: () -> Unit) = Button(this).apply {
    text = t; isAllCaps = false; setTextColor(Color.WHITE); background = box("#1A2038"); setOnClickListener { f() }
  }
  private fun label(size: Float, color: String) = TextView(this).apply { textSize = size; setTextColor(Color.parseColor(color)) }

  private fun send(cmd: String?) {
    if (checkSelfPermission("android.permission.RECORD_AUDIO") != 0) return setup()
    startForegroundService(Intent(this, Wake::class.java).putExtra("cmd", cmd))
  }

  private fun setup() {
    val p = getSharedPreferences("j", MODE_PRIVATE)
    val endpoint = EditText(this).apply { hint = "Ollama URL, e.g. http://192.168.1.5:11434/v1"; setText(p.getString("model_base_url", "")); inputType = Uri.parse("http://x").let { android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI } }
    val chatModel = EditText(this).apply { hint = "Fast chat model"; setText(p.getString("model_chat", "qwen2.5:3b")) }
    val reasoningModel = EditText(this).apply { hint = "Reasoning model"; setText(p.getString("model_reasoning", "deepseek-r1:8b")) }
    val codingModel = EditText(this).apply { hint = "Coding model"; setText(p.getString("model_coding", "qwen2.5-coder:7b")) }
    val l = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), dp(10))
      addView(label(13f, "#AAB4D0").apply { text = "FREE LOCAL MODEL SERVER (Ollama)" })
      addView(endpoint); addView(chatModel); addView(reasoningModel); addView(codingModel)
      addView(button("Manage on-device AI models") { OrionModelLibrary.show(this@Main) })
      addView(button("Allow mic, contacts and calls") {
        requestPermissions(arrayOf("android.permission.RECORD_AUDIO", "android.permission.READ_CONTACTS",
          "android.permission.CALL_PHONE", "android.permission.POST_NOTIFICATIONS"), 1)
      })
      addView(button("Allow display over other apps") {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
      })
      addView(button("Enable Orion automation") {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
      })
    }
    AlertDialog.Builder(this).setTitle("Setup").setView(l)
      .setPositiveButton("Save") { _, _ ->
        p.edit()
          .putString("model_base_url", endpoint.text.toString().trim())
          .putString("model_chat", chatModel.text.toString().trim())
          .putString("model_reasoning", reasoningModel.text.toString().trim())
          .putString("model_coding", codingModel.text.toString().trim())
          .apply()
      }.show()
  }

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    val orb = Orb(this).apply { setOnClickListener { send("listen") } }
    live = label(20f, "#FFFFFF").apply { gravity = Gravity.CENTER; maxLines = 3 }
    chat = label(15f, "#C9D4F0").apply { setTextIsSelectable(true); setPadding(dp(14), dp(14), dp(14), dp(14)) }
    scroll = ScrollView(this).apply { background = box("#0E1326"); addView(chat) }
    val input = EditText(this).apply { hint = "Ask or type a command"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
    fun row(vararg v: View) = LinearLayout(this).apply { for (x in v) addView(x, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), 0) }) }
    setContentView(LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL; fitsSystemWindows = true
      setBackgroundColor(Color.parseColor("#03050D")); setPadding(dp(14), dp(10), dp(14), dp(10))
      addView(orb, LinearLayout.LayoutParams(-1, dp(230)))
      addView(live)
      addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
      addView(row(input, button("Send") { val t = input.text.toString().trim(); if (t.isNotEmpty()) send(t); input.setText("") }))
      addView(row(button("Start") { send(null) }, button("Stop") { stopService(Intent(this@Main, Wake::class.java)) }))
      addView(row(button("Copy reply") {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Orion", Wake.lastAnswer))
      }, button("Image") { startActivity(Intent(this@Main, Studio::class.java)) }, button("Setup") { setup() }))
    })
  }

  private fun refresh() {
    live.text = Wake.partial.takeLast(140).ifEmpty { if (Wake.state == "idle") "Say \"Orion\" or tap the orb" else Wake.state }
    val text = Wake.log.toString()
    if (chat.text.toString() != text) { chat.text = text; scroll.post { scroll.fullScroll(View.FOCUS_DOWN) } }
  }
  override fun onResume() { super.onResume(); Wake.visible = true; Wake.changed = { refresh() }; refresh() }
  override fun onPause() { super.onPause(); Wake.visible = false; Wake.changed = null }
}
