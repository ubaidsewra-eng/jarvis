package me.jarvis
import android.app.*
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.*
import android.provider.AlarmClock
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.speech.*
import android.speech.tts.*
import org.json.*
import org.vosk.*
import org.vosk.android.*
import java.net.*
import java.util.*
import kotlin.concurrent.thread

class Wake : Service(), org.vosk.android.RecognitionListener {
  companion object {
    val log = StringBuilder()
    var changed: (() -> Unit)? = null
    var visible = false
    var state = "idle"
    var partial = ""
    var level = 0f
    var lastAnswer = ""
  }
  private val ui = Handler(Looper.getMainLooper())
  private var model: Model? = null
  private var wake: SpeechService? = null
  private var stt: SpeechRecognizer? = null
  private lateinit var tts: TextToSpeech
  private var dead = false
  private var busy = false
  private var words = 0
  @Volatile private var turn = 0

  override fun onBind(i: Intent?): IBinder? = null
  private fun show(s: String, p: String = "") { state = s; partial = p; changed?.invoke() }
  private fun note(t: String) { log.append(t).append("\n\n"); changed?.invoke() }
  private fun buzz(ms: Long) = getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))

  override fun onCreate() {
    super.onCreate()
    getSystemService(NotificationManager::class.java)
      .createNotificationChannel(NotificationChannel("j", "Orion", NotificationManager.IMPORTANCE_LOW))
    startForeground(1, Notification.Builder(this, "j").setContentTitle("Say \"Orion\"")
      .setSmallIcon(android.R.drawable.ic_btn_speak_now).build())
    tts = TextToSpeech(this) { tts.language = Locale.US; tts.setSpeechRate(1.15f) }
    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
      override fun onStart(id: String) {}
      @Deprecated("") override fun onError(id: String) { ui.post { next(id) } }
      override fun onDone(id: String) { ui.post { next(id) } }
    })
    note("Loading voice model...")
    StorageService.unpack(this, "model", "model", { model = it; note("Ready. Say Orion."); sleep() }, { note("Voice model failed: ${it.message}") })
  }

  override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
    val cmd = i?.getStringExtra("cmd")
    if (cmd != null) {
      turn++; busy = true; stopWake(); stt?.destroy(); tts.stop()
      if (cmd == "listen") listen() else handle(cmd)
    }
    return START_NOT_STICKY
  }

  private fun next(id: String) { if (id == "done") { busy = false; show("idle"); sleep() } }

  private fun sleep() {
    if (dead || busy || wake != null) return
    val m = model ?: return
    try {
      wake = SpeechService(Recognizer(m, 16000f, "[\"orion\", \"[unk]\"]"), 16000f).also { it.startListening(this) }
    } catch (e: Exception) { note("Microphone error: ${e.message}") }
  }

  private fun stopWake() { wake?.stop(); wake?.shutdown(); wake = null }

  private fun heard(json: String?) {
    if (wake == null || json?.contains("orion") != true) return
    turn++; busy = true; stopWake()
    if (!visible && Settings.canDrawOverlays(this))
      startActivity(Intent(this, Main::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    listen()
  }
  override fun onPartialResult(h: String?) = heard(h)
  override fun onResult(h: String?) = heard(h)
  override fun onFinalResult(h: String?) {}
  override fun onError(e: Exception?) { note("Microphone error: ${e?.message}"); stopWake(); ui.postDelayed({ sleep() }, 2000) }
  override fun onTimeout() {}

  private fun listen() { buzz(60); show("listening"); ui.postDelayed({ command() }, 150) }

  private fun say(t: String) { note("Orion: $t"); lastAnswer = t; show("speaking"); tts.speak(t, TextToSpeech.QUEUE_FLUSH, null, "done") }

  private fun command() {
    if (!SpeechRecognizer.isRecognitionAvailable(this)) return say("Speech recognition is missing. Install or enable the Google app.")
    words = 0
    stt?.destroy()
    stt = SpeechRecognizer.createSpeechRecognizer(this).apply {
      setRecognitionListener(object : android.speech.RecognitionListener {
        override fun onResults(b: Bundle) {
          level = 0f
          val t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
          if (t == null) next("done") else handle(t)
        }
        override fun onPartialResults(b: Bundle?) {
          val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
          val n = t.split(" ").count { it.isNotBlank() }
          if (n > words) buzz(25)
          words = n
          show("listening", t)
        }
        override fun onRmsChanged(v: Float) { level = ((v + 2f) / 12f).coerceIn(0f, 1f) }
        override fun onError(e: Int) { level = 0f; note("I didn't catch that (error $e)"); next("done") }
        override fun onReadyForSpeech(b: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(t: Int, b: Bundle?) {}
      })
      startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
    }
  }

  private fun handle(t: String) {
    note("You: $t")
    try { act(t.lowercase().trim(), t) } catch (e: Exception) { say("I couldn't do that") }
  }

  private fun go(i: Intent, reply: String) {
    if (!visible && !Settings.canDrawOverlays(this)) return say("Allow display over other apps in setup first")
    startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); say(reply)
  }

  private fun web(url: String, q: String, reply: String) = go(Intent(Intent.ACTION_VIEW, Uri.parse(url + Uri.encode(q))), reply)

  private fun act(c: String, original: String) {
    val audio = getSystemService(AudioManager::class.java)
    when {
      c.startsWith("open ") -> {
        val name = c.removePrefix("open ").replace(" ", "")
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val app = packageManager.queryIntentActivities(q, 0)
          .firstOrNull { it.loadLabel(packageManager).toString().lowercase().replace(" ", "").contains(name) }
        if (app == null) say("I couldn't find that app")
        else go(packageManager.getLaunchIntentForPackage(app.activityInfo.packageName)!!, "Opening it")
      }
      c == "go home" || c == "press home" -> {
        if (OrionUiControl.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)) say("Going home")
        else say("Enable Orion's Accessibility service first")
      }
      c == "go back" || c == "press back" -> {
        if (OrionUiControl.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)) say("Going back")
        else say("Enable Orion's Accessibility service first")
      }
      Regex("^tap\\\\s+(\\\\d+)\\\\s+(\\\\d+)$").matches(c) -> {
        val match = Regex("^tap\\\\s+(\\\\d+)\\\\s+(\\\\d+)$").find(c)!!
        val x = match.groupValues[1].toFloat()
        val y = match.groupValues[2].toFloat()
        if (OrionUiControl.tap(x, y)) say("Tap sent at $x, $y")
        else say("Enable Orion's Accessibility service first")
      }
      Regex("^swipe\\\\s+(\\\\d+)\\\\s+(\\\\d+)\\\\s+(\\\\d+)\\\\s+(\\\\d+)$").matches(c) -> {
        val match = Regex("^swipe\\\\s+(\\\\d+)\\\\s+(\\\\d+)\\\\s+(\\\\d+)\\\\s+(\\\\d+)$").find(c)!!
        val values = (1..4).map { match.groupValues[it].toFloat() }
        if (OrionUiControl.swipe(values[0], values[1], values[2], values[3])) say("Swipe sent")
        else say("Enable Orion's Accessibility service first")
      }
      c.startsWith("call ") -> call(c.removePrefix("call "))
      c.startsWith("play ") -> web("https://www.youtube.com/results?search_query=", c.removePrefix("play "), "Here it is on YouTube")
      c.startsWith("search ") -> web("https://www.google.com/search?q=", c.removePrefix("search "), "Searching")
      c.startsWith("torch") || c.startsWith("flashlight") || c.startsWith("turn on the flashlight") || c.startsWith("turn off the flashlight") -> {
        val cam = getSystemService(CameraManager::class.java)
        val on = !c.contains("off")
        cam.setTorchMode(cam.cameraIdList[0], on); say(if (on) "Torch on" else "Torch off")
      }
      c == "volume up" || c == "volume down" -> {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (c.endsWith("up")) 1 else -1, AudioManager.FLAG_SHOW_UI); say("Done")
      }
      c.contains("battery") && c.length < 30 -> say("Battery is at ${getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)} percent")
      c == "what time is it" || c == "what's the time" -> say(java.text.SimpleDateFormat("h:mm a", Locale.US).format(Date()))
      c.startsWith("set") && c.contains("timer") -> {
        val n = Regex("\\d+").find(c)?.value?.toInt()
        if (n == null) say("Say the number of minutes") else go(Intent(AlarmClock.ACTION_SET_TIMER)
          .putExtra(AlarmClock.EXTRA_LENGTH, if (c.contains("second")) n else n * 60)
          .putExtra(AlarmClock.EXTRA_SKIP_UI, true), "Timer set")
      }
      else -> ask(original)
    }
  }

  private fun call(name: String) {
    val uri = Uri.withAppendedPath(Phone.CONTENT_FILTER_URI, Uri.encode(name))
    val number = contentResolver.query(uri, arrayOf(Phone.NUMBER), null, null, null)
      ?.use { if (it.moveToFirst()) it.getString(0) else null }
    if (number == null) say("No contact called $name")
    else go(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number))), "Calling $name")
  }

  private fun ask(q: String) {
    val key = getSharedPreferences("j", MODE_PRIVATE).getString("key", "")!!
    if (key.isEmpty()) return say("Add your Gemini key in setup")
    val coding = Regex("\\b(code|coding|python|javascript|kotlin|java|html|css|sql|bug|function|script|program)\\b", RegexOption.IGNORE_CASE).containsMatchIn(q)
    val name = if (coding) "gemini-3.8-flash" else "gemini-3.5-flash-lite"
    val style = if (coding) "You are an expert programmer. Give complete, correct code with a short explanation." else "You are Orion, a voice assistant. Answer in plain English, no markdown, in at most three short sentences."
    val mine = turn
    show("thinking")
    thread {
      var code = 0
      val full = StringBuilder()
      val pending = StringBuilder()
      try {
        val u = URL("https://generativelanguage.googleapis.com/v1beta/models/$name:streamGenerateContent?alt=sse")
        val c = u.openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 90000; c.doOutput = true
        c.setRequestProperty("x-goog-api-key", key)
        c.setRequestProperty("Content-Type", "application/json")
        val part = JSONObject().put("text", "$style\n\n$q")
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(part))))
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        code = c.responseCode
        c.inputStream.bufferedReader().useLines { lines ->
          for (line in lines) {
            if (turn != mine || dead) break
            if (!line.startsWith("data:")) continue
            val parts = JSONObject(line.substring(5)).optJSONArray("candidates")?.optJSONObject(0)
              ?.optJSONObject("content")?.optJSONArray("parts") ?: continue
            for (i in 0 until parts.length()) {
              val p = parts.getJSONObject(i)
              if (p.optBoolean("thought")) continue
              val piece = p.optString("text")
              full.append(piece); pending.append(piece)
            }
            val soFar = full.toString()
            ui.post { if (turn == mine) show(if (coding) "thinking" else "speaking", soFar) }
            if (!coding) {
              var end = Regex("[.!?]\\s").find(pending)
              while (end != null) {
                val sentence = pending.substring(0, end.range.last)
                pending.delete(0, end.range.last + 1)
                ui.post { if (turn == mine) tts.speak(sentence, TextToSpeech.QUEUE_ADD, null, "part") }
                end = Regex("[.!?]\\s").find(pending)
              }
            }
          }
        }
      } catch (e: Exception) {
        if (full.isEmpty()) { full.append("I couldn't reach the AI. Error $code."); pending.setLength(0); pending.append(full) }
      }
      val answer = full.toString()
      val rest = if (coding) "The answer is on your screen." else pending.toString()
      ui.post {
        if (turn == mine && !dead) {
          lastAnswer = answer; note("Orion: $answer"); show("speaking")
          if (rest.isNotBlank()) tts.speak(rest, TextToSpeech.QUEUE_ADD, null, "done")
          else tts.playSilentUtterance(50, TextToSpeech.QUEUE_ADD, "done")
        }
      }
    }
  }

  override fun onDestroy() { dead = true; turn++; stopWake(); stt?.destroy(); tts.shutdown(); level = 0f; note("Stopped."); show("idle"); super.onDestroy() }
}
