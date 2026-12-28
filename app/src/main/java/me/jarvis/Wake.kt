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
  }
  private val ui = Handler(Looper.getMainLooper())
  private var model: Model? = null
  private var wake: SpeechService? = null
  private var stt: SpeechRecognizer? = null
  private lateinit var tts: TextToSpeech
  private var dead = false
  private var busy = false

  override fun onBind(i: Intent?): IBinder? = null
  private fun note(t: String) { log.append(t).append("\n\n"); changed?.invoke() }

  override fun onCreate() {
    super.onCreate()
    getSystemService(NotificationManager::class.java)
      .createNotificationChannel(NotificationChannel("j", "Orion", NotificationManager.IMPORTANCE_LOW))
    startForeground(1, Notification.Builder(this, "j").setContentTitle("Say \"Orion\"")
      .setSmallIcon(android.R.drawable.ic_btn_speak_now).build())
    tts = TextToSpeech(this) { tts.language = Locale.US }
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
      busy = true; stopWake(); stt?.destroy(); tts.stop()
      if (cmd == "listen") ui.postDelayed({ command() }, 300) else handle(cmd)
    }
    return START_NOT_STICKY
  }

  private fun next(id: String) { if (id == "ask") command() else { busy = false; sleep() } }

  private fun sleep() {
    if (dead || busy || wake != null) return
    val m = model ?: return
    try {
      wake = SpeechService(Recognizer(m, 16000f, "[\"orion\", \"[unk]\"]"), 16000f).also { it.startListening(this) }
    } catch (e: Exception) { note("Microphone error: ${e.message}") }
  }

  private fun stopWake() { wake?.stop(); wake?.shutdown(); wake = null }

  private fun heard(json: String?) {
    if (wake != null && json?.contains("orion") == true) { busy = true; stopWake(); say("Yes?", "ask") }
  }
  override fun onPartialResult(h: String?) = heard(h)
  override fun onResult(h: String?) = heard(h)
  override fun onFinalResult(h: String?) {}
  override fun onError(e: Exception?) { note("Microphone error: ${e?.message}"); stopWake(); ui.postDelayed({ sleep() }, 2000) }
  override fun onTimeout() {}

  private fun say(t: String, id: String = "done") { note("Orion: $t"); tts.speak(t, TextToSpeech.QUEUE_FLUSH, null, id) }

  private fun command() {
    if (!SpeechRecognizer.isRecognitionAvailable(this)) return say("Speech recognition is missing. Install or enable the Google app.")
    note("Listening...")
    stt?.destroy()
    stt = SpeechRecognizer.createSpeechRecognizer(this).apply {
      setRecognitionListener(object : android.speech.RecognitionListener {
        override fun onResults(b: Bundle) {
          val t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
          if (t == null) next("done") else handle(t)
        }
        override fun onError(e: Int) { note("I didn't catch that (error $e)"); next("done") }
        override fun onReadyForSpeech(b: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(b: Bundle?) {}
        override fun onEvent(t: Int, b: Bundle?) {}
      })
      startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
    }
  }

  private fun handle(t: String) {
    note("You: $t")
    try { run(t.lowercase().trim()) } catch (e: Exception) { say("I couldn't do that") }
  }

  private fun go(i: Intent, reply: String) {
    if (!visible && !Settings.canDrawOverlays(this)) return say("Allow display over other apps in setup first")
    startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); say(reply)
  }

  private fun web(url: String, q: String, reply: String) = go(Intent(Intent.ACTION_VIEW, Uri.parse(url + Uri.encode(q))), reply)

  private fun run(c: String) {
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
      c.startsWith("call ") -> call(c.removePrefix("call "))
      c.startsWith("play ") -> web("https://www.youtube.com/results?search_query=", c.removePrefix("play "), "Here it is on YouTube")
      c.startsWith("search ") -> web("https://www.google.com/search?q=", c.removePrefix("search "), "Searching")
      c.contains("torch") || c.contains("flashlight") -> {
        val cam = getSystemService(CameraManager::class.java)
        val on = !c.contains("off")
        cam.setTorchMode(cam.cameraIdList[0], on); say(if (on) "Torch on" else "Torch off")
      }
      c.contains("volume up") || c.contains("volume down") -> {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (c.contains("up")) 1 else -1, AudioManager.FLAG_SHOW_UI); say("Done")
      }
      c.contains("battery") -> say("Battery is at ${getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)} percent")
      c.contains("what time") || c.contains("the time") -> say(java.text.SimpleDateFormat("h:mm a", Locale.US).format(Date()))
      c.contains("timer") -> {
        val n = Regex("\\d+").find(c)?.value?.toInt()
        if (n == null) say("Say the number of minutes") else go(Intent(AlarmClock.ACTION_SET_TIMER)
          .putExtra(AlarmClock.EXTRA_LENGTH, if (c.contains("second")) n else n * 60)
          .putExtra(AlarmClock.EXTRA_SKIP_UI, true), "Timer set")
      }
      else -> ask(c)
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
    thread {
      var code = 0
      val answer = try {
        val u = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-lite-latest:generateContent")
        val c = u.openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000; c.doOutput = true
        c.setRequestProperty("x-goog-api-key", key)
        c.setRequestProperty("Content-Type", "application/json")
        val part = JSONObject().put("text", "You are Orion, a voice assistant. Answer in plain English in at most three short sentences: $q")
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(part))))
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        code = c.responseCode
        JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("candidates").getJSONObject(0)
          .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
      } catch (e: Exception) { "I couldn't reach the AI. Error $code. Check your key and internet." }
      ui.post { if (!dead) say(answer) }
    }
  }

  override fun onDestroy() { dead = true; stopWake(); stt?.destroy(); tts.shutdown(); note("Stopped."); super.onDestroy() }
}
