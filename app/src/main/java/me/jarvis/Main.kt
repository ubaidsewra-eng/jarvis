package me.jarvis

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import kotlin.math.*

private object OrionPalette {
  const val bg = "#070A14"
  const val panel = "#12182A"
  const val panel2 = "#19223A"
  const val text = "#F4F7FF"
  const val muted = "#9AA8C5"
  const val cyan = "#68E5FF"
  const val violet = "#A78BFA"
}

class Orb(c: Context) : View(c) {
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
  private var level = 0f
  private fun color(s: String) = Color.parseColor(s)

  override fun onDraw(canvas: Canvas) {
    if (width == 0 || height == 0) return
    level += (Wake.level - level) * 0.22f
    val state = Wake.state
    val speed = when (state) { "thinking" -> 2.8f; "listening", "speaking" -> 2.0f; else -> 0.55f }
    val t = System.currentTimeMillis() / 1000.0 * speed
    val cx = width / 2f
    val cy = height / 2f
    val unit = min(width, height).toFloat()
    val radius = unit * 0.255f
    val pulse = when (state) {
      "listening" -> 0.08f + level * 0.20f
      "speaking" -> 0.13f + abs(sin(t * 2.4)).toFloat() * 0.10f
      "thinking" -> 0.07f + abs(sin(t)).toFloat() * 0.06f
      else -> 0.025f + abs(sin(t * 0.7)).toFloat() * 0.025f
    }

    // Soft ambient halo.
    paint.shader = RadialGradient(cx, cy, radius * 2.1f,
      intArrayOf(0x333DCCFF, 0x182E54FF, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
    canvas.drawCircle(cx, cy, radius * 2.1f, paint)
    paint.shader = null

    // Slowly orbiting light ribbons.
    for (i in 0..2) {
      val angle = t.toFloat() * (if (i == 1) -0.24f else 0.18f) + i * 2.08f
      val x = cx + cos(angle) * radius * 0.12f
      val y = cy + sin(angle * 1.1f) * radius * 0.12f
      val r = radius * (0.92f + pulse + 0.035f * sin(t + i).toFloat())
      paint.shader = RadialGradient(x, y, r,
        intArrayOf(
          when (i) { 0 -> 0xE86AEAFF.toInt(); 1 -> 0xD99B7BFF.toInt(); else -> 0xD94FE3D0.toInt() },
          0x665B74FF, Color.TRANSPARENT
        ), floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
      canvas.drawCircle(x, y, r, paint)
    }
    paint.shader = null

    // Glass core with a bright centre.
    paint.style = Paint.Style.FILL
    paint.color = 0xAA101B39.toInt()
    canvas.drawCircle(cx, cy, radius * (0.69f + pulse * 0.12f), paint)
    paint.shader = RadialGradient(cx - radius * 0.23f, cy - radius * 0.28f, radius * 1.0f,
      intArrayOf(0xFFB9F6FF.toInt(), 0xFF6C9DFF.toInt(), 0xFF8D6CF2.toInt(), 0xFF17264D.toInt()),
      floatArrayOf(0f, 0.28f, 0.68f, 1f), Shader.TileMode.CLAMP)
    canvas.drawCircle(cx, cy, radius * (0.63f + pulse * 0.12f), paint)
    paint.shader = null

    // Fine luminous rim.
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = max(1.5f, unit * 0.004f)
    paint.color = 0xA9BCEFFF.toInt()
    canvas.drawCircle(cx, cy, radius * (0.72f + pulse * 0.12f), paint)
    paint.style = Paint.Style.FILL

    // Small star glint.
    paint.shader = RadialGradient(cx - radius * 0.24f, cy - radius * 0.30f, radius * 0.34f,
      intArrayOf(0xCCFFFFFF.toInt(), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
    canvas.drawCircle(cx - radius * 0.24f, cy - radius * 0.30f, radius * 0.34f, paint)
    paint.shader = null
    postInvalidateOnAnimation()
  }
}

class Main : Activity() {
  private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
  private fun rounded(fill: String, stroke: String? = null, radius: Int = 22) =
    GradientDrawable().apply {
      setColor(Color.parseColor(fill))
      cornerRadius = dp(radius).toFloat()
      if (stroke != null) setStroke(dp(1), Color.parseColor(stroke))
    }

  private lateinit var live: TextView
  private lateinit var transcript: TextView
  private lateinit var scroll: ScrollView
  private lateinit var orb: Orb
  private lateinit var micButton: TextView
  private lateinit var input: EditText
  private lateinit var root: LinearLayout

  private fun text(value: String, size: Float, color: String, bold: Boolean = false) =
    TextView(this).apply {
      text = value
      textSize = size
      setTextColor(Color.parseColor(color))
      if (bold) setTypeface(typeface, Typeface.BOLD)
      includeFontPadding = false
    }

  private fun action(title: String, primary: Boolean = false, onTap: () -> Unit) =
    TextView(this).apply {
      text = title
      textSize = 13f
      gravity = Gravity.CENTER
      setTextColor(Color.parseColor(if (primary) "#07111F" else OrionPalette.text))
      setPadding(dp(16), dp(12), dp(16), dp(12))
      background = rounded(if (primary) "#8DEBFF" else "#1A2238", if (primary) null else "#34415F", 18)
      isClickable = true
      isFocusable = true
      setOnClickListener { onTap() }
    }

  private fun send(cmd: String?) {
    if (checkSelfPermission("android.permission.RECORD_AUDIO") != 0) return setup()
    startForegroundService(Intent(this, Wake::class.java).putExtra("cmd", cmd))
  }

  private fun setup() {
    val p = getSharedPreferences("j", MODE_PRIVATE)
    val endpoint = EditText(this).apply {
      hint = "Ollama URL, e.g. http://192.168.1.5:11434/v1"
      setText(p.getString("model_base_url", ""))
      inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
    }
    val modeNames = arrayOf("Hybrid (local first, online fallback)", "Local only (offline)", "Online only")
    val modeValues = arrayOf("hybrid", "local", "online")
    lateinit var modeButton: TextView
    modeButton = action("AI mode: " + when (p.getString("ai_mode", "hybrid")) {
      "local" -> "Local only"
      "online" -> "Online only"
      else -> "Hybrid"
    }) {
      val selected = modeValues.indexOf(p.getString("ai_mode", "hybrid")).coerceAtLeast(0)
      AlertDialog.Builder(this@Main)
        .setTitle("Choose Orion AI mode")
        .setSingleChoiceItems(modeNames, selected) { dialog, which ->
          p.edit().putString("ai_mode", modeValues[which]).apply()
          modeButton.text = "AI mode: " + when (modeValues[which]) {
            "local" -> "Local only"
            "online" -> "Online only"
            else -> "Hybrid"
          }
          dialog.dismiss()
        }
        .setNegativeButton("Cancel", null)
        .show()
    }
    val chatModel = EditText(this).apply { hint = "Fast chat model"; setText(p.getString("model_chat", "qwen2.5:3b")) }
    val reasoningModel = EditText(this).apply { hint = "Reasoning model"; setText(p.getString("model_reasoning", "deepseek-r1:8b")) }
    val codingModel = EditText(this).apply { hint = "Coding model"; setText(p.getString("model_coding", "qwen2.5-coder:7b")) }
    val l = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(20), dp(10), dp(20), dp(10))
      addView(text("LOCAL AI & PERMISSIONS", 12f, OrionPalette.muted, true))
      addView(modeButton); addView(endpoint); addView(chatModel); addView(reasoningModel); addView(codingModel)
      addView(action("Manage on-device AI models") { OrionModelLibrary.show(this@Main) })
      addView(action("Allow microphone, contacts and calls") {
        requestPermissions(arrayOf("android.permission.RECORD_AUDIO", "android.permission.READ_CONTACTS",
          "android.permission.CALL_PHONE", "android.permission.POST_NOTIFICATIONS"), 1)
      })
      addView(action("Allow Siri-style wake screen") {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
      })
      addView(action("Enable Orion automation") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
    }
    AlertDialog.Builder(this).setTitle("Orion settings").setView(l)
      .setPositiveButton("Save") { _, _ ->
        p.edit()
          .putString("model_base_url", endpoint.text.toString().trim())
          .putString("model_chat", chatModel.text.toString().trim())
          .putString("model_reasoning", reasoningModel.text.toString().trim())
          .putString("model_coding", codingModel.text.toString().trim())
          .apply()
      }.show()
  }

  private fun addQuickActions(target: LinearLayout) {
    val row = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
    listOf("Battery", "Time", "YouTube").forEach { name ->
      val chip = action(name) {
        when (name) {
          "Battery" -> send("battery")
          "Time" -> send("what time is it")
          else -> send("open YouTube")
        }
      }
      row.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply {
        setMargins(dp(4), 0, dp(4), 0)
      })
    }
    target.addView(row)
  }

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    window.statusBarColor = Color.parseColor("#070A14")
    window.navigationBarColor = Color.parseColor("#070A14")
    window.decorView.systemUiVisibility = 0

    val bg = GradientDrawable(GradientDrawable.Orientation.TL_BR,
      intArrayOf(Color.parseColor("#070A14"), Color.parseColor("#0B1022"), Color.parseColor("#10132A")))
    root = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      background = bg
      setPadding(dp(22), dp(16), dp(22), dp(16))
      fitsSystemWindows = true
    }

    val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
    val mark = ImageView(this).apply {
      setImageResource(R.drawable.orion_logo)
      scaleType = ImageView.ScaleType.FIT_CENTER
      contentDescription = "Orion logo"
    }
    header.addView(mark, LinearLayout.LayoutParams(dp(46), dp(46)))
    val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
    brand.addView(text("ORION", 18f, OrionPalette.text, true))
    brand.addView(text("YOUR PERSONAL AI", 9f, OrionPalette.muted, true))
    header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
    header.addView(action("⚙  Settings") { setup() })
    root.addView(header)

    val center = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      gravity = Gravity.CENTER
      setPadding(0, dp(10), 0, dp(8))
    }
    center.addView(text("INTELLIGENCE, AT YOUR VOICE", 10f, OrionPalette.muted, true).apply {
      letterSpacing = 0.22f
    })
    orb = Orb(this).apply {
      contentDescription = "Orion voice assistant. Tap to speak."
      setOnClickListener { send("listen") }
    }
    center.addView(orb, LinearLayout.LayoutParams(-1, dp(245)))
    live = text("Say “Orion” or tap the orb", 17f, OrionPalette.text, true).apply {
      gravity = Gravity.CENTER
      maxLines = 2
      setPadding(dp(12), dp(4), dp(12), dp(4))
    }
    center.addView(live)
    center.addView(text("A calmer, smarter way to get things done", 12f, OrionPalette.muted).apply {
      gravity = Gravity.CENTER
      setPadding(0, dp(7), 0, dp(8))
    })
    root.addView(center)

    val panel = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      background = rounded("#B5121A30", "#303C5C", 24)
      setPadding(dp(14), dp(12), dp(14), dp(12))
    }
    val panelHead = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    panelHead.addView(text("CONVERSATION", 10f, OrionPalette.muted, true), LinearLayout.LayoutParams(0, -2, 1f))
    panelHead.addView(text("LIVE", 10f, "#79E7C3", true))
    panel.addView(panelHead)
    scroll = ScrollView(this).apply {
      isFillViewport = true
      overScrollMode = View.OVER_SCROLL_NEVER
    }
    transcript = text("Welcome back. I'm Orion.\n\nTap the glowing orb and ask me anything.", 14f, "#D6DDF0")
    transcript.setLineSpacing(dp(4).toFloat(), 1f)
    scroll.addView(transcript)
    panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12) })
    root.addView(panel, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(4) })

    root.addView(text("QUICK COMMANDS", 10f, OrionPalette.muted, true).apply {
      letterSpacing = 0.18f
      setPadding(dp(2), dp(14), 0, dp(8))
    })
    addQuickActions(root)

    val composer = LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER_VERTICAL
      background = rounded("#182039", "#394765", 22)
      setPadding(dp(8), dp(5), dp(7), dp(5))
    }
    input = EditText(this).apply {
      hint = "Message Orion..."
      setHintTextColor(Color.parseColor("#7E8AA8"))
      setTextColor(Color.parseColor(OrionPalette.text))
      textSize = 14f
      setSingleLine(true)
      imeOptions = EditorInfo.IME_ACTION_SEND
      setBackgroundColor(Color.TRANSPARENT)
      setPadding(dp(10), dp(10), dp(4), dp(10))
      setOnEditorActionListener { _, id, _ ->
        if (id == EditorInfo.IME_ACTION_SEND) {
          val value = text.toString().trim()
          if (value.isNotEmpty()) send(value)
          setText("")
          true
        } else false
      }
    }
    composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
    composer.addView(action("Send", true) {
      val value = input.text.toString().trim()
      if (value.isNotEmpty()) send(value)
      input.setText("")
    })
    root.addView(composer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

    val footer = LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER
      setPadding(0, dp(10), 0, 0)
    }
    footer.addView(action("●  Talk") { send("listen") }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
    footer.addView(action("Models") { OrionModelLibrary.show(this@Main) }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
    footer.addView(action("Stop") { stopService(Intent(this@Main, Wake::class.java)) }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
    root.addView(footer)

    setContentView(root)

    // Start the always-listening foreground service while Orion is open.
    if (checkSelfPermission("android.permission.RECORD_AUDIO") == android.content.pm.PackageManager.PERMISSION_GRANTED) {
      startForegroundService(Intent(this, Wake::class.java))
    } else {
      requestPermissions(arrayOf("android.permission.RECORD_AUDIO", "android.permission.POST_NOTIFICATIONS"), 21)
    }
  }

  override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    if (requestCode == 21 && grantResults.isNotEmpty() &&
      grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
      startForegroundService(Intent(this, Wake::class.java))
    }
  }

  private fun refresh() {
    val state = Wake.state
    live.text = when (state) {
      "listening" -> Wake.partial.ifBlank { "I'm listening..." }
      "thinking" -> Wake.partial.ifBlank { "Thinking..." }
      "speaking" -> "Orion is speaking"
      else -> "Say “Orion” or tap the orb"
    }
    val value = Wake.log.toString().trim()
    transcript.text = if (value.isEmpty()) "Welcome back. I'm Orion.\n\nTap the glowing orb and ask me anything." else value
    scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    orb.invalidate()
  }

  override fun onResume() {
    super.onResume()
    Wake.visible = true
    Wake.changed = { runOnUiThread { refresh() } }
    refresh()
  }

  override fun onPause() {
    super.onPause()
    Wake.visible = false
    Wake.changed = null
  }
}
