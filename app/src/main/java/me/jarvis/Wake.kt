package me.jarvis
import android.app.*
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.AlarmClock
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.speech.*
import android.speech.tts.*
import org.json.*
import org.vosk.*
import org.vosk.android.*
import java.net.*
import kotlin.concurrent.thread

class Wake : Service(), org.vosk.android.RecognitionListener {
  private val ui = Handler(Looper.getMainLooper())
  private var model: Model? = null
  private var wake: SpeechService? = null
  private var stt: SpeechRecognizer? = null
  private lateinit var tts: TextToSpeech
  private var dead = false

  override fun onBind(i: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    getSystemService(NotificationManager::class.java)
      .createNotificationChannel(NotificationChannel("j", "Jarvis", NotificationManager.IMPORTANCE_LOW))
    startForeground(1, Notification.Builder(this, "j").setContentTitle("Say \"Jarvis\"")
      .setSmallIcon(android.R.drawable.ic_btn_speak_now).build())
    tts = TextToSpeech(this) {}
    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
      override fun onStart(id: String) {}
      @Deprecated("") override fun onError(id: String) { ui.post { if (id == "ask") command() else sleep() } }
      override fun onDone(id: String) { ui.post { if (id == "ask") command() else sleep() } }
    })
    StorageService.unpack(this, "model", "model", { model = it; sleep() }, { say("Voice model failed to load") })
  }

  private fun sleep() {
    if (dead || wake != null) return
    val m = model ?: return
    wake = SpeechService(Recognizer(m, 16000f, "[\"jarvis\", \"[unk]\"]"), 16000f).also { it.startListening(this) }
  }

  private fun stopWake() { wake?.stop(); wake?.shutdown(); wake = null }

  private fun heard(json: String?) {
    if (wake != null && json?.contains("jarvis") == true) { stopWake(); say("Yes?", "ask") }
  }
  override fun onPartialResult(h: String?) {}
  override fun onResult(h: String?) = heard(h)
  override fun onFinalResult(h: String?) {}
  override fun onError(e: Exception?) { stopWake(); ui.postDelayed({ sleep() }, 2000) }
  override fun onTimeout() {}

  private fun say(t: String, id: String = "done") { tts.speak(t, TextToSpeech.QUEUE_FLUSH, null, id) }

  private fun command() {
    stt?.destroy()
    stt = SpeechRecognizer.createSpeechRecognizer(this).apply {
      setRecognitionListener(object : android.speech.RecognitionListener {
        override fun onResults(b: Bundle) {
          val t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
          if (t == null) sleep() else try { run(t.lowercase()) } catch (e: Exception) { say("I couldn't do that") }
        }
        override fun onError(e: Int) = sleep()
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

  private fun go(i: Intent, reply: String) { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); say(reply) }

  private fun run(c: String) {
    when {
      c.startsWith("open ") -> {
        val name = c.removePrefix("open ").trim()
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val app = packageManager.queryIntentActivities(q, 0)
          .firstOrNull { it.loadLabel(packageManager).toString().lowercase().contains(name) }
        if (app == null) say("I couldn't find $name")
        else go(packageManager.getLaunchIntentForPackage(app.activityInfo.packageName)!!, "Opening $name")
      }
      c.startsWith("call ") -> call(c.removePrefix("call ").trim())
      c.startsWith("play ") -> go(Intent(Intent.ACTION_VIEW, Uri.parse(
        "https://www.youtube.com/results?search_query=" + Uri.encode(c.removePrefix("play ")))), "Here it is on YouTube")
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
    if (key.isEmpty()) return say("Add your Gemini key in the app")
    thread {
      val answer = try {
        val u = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-lite-latest:generateContent")
        val c = u.openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000; c.doOutput = true
        c.setRequestProperty("x-goog-api-key", key)
        c.setRequestProperty("Content-Type", "application/json")
        val part = JSONObject().put("text", "You are Jarvis. Answer in at most two short spoken sentences: $q")
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(part))))
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("candidates").getJSONObject(0)
          .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
      } catch (e: Exception) { "I couldn't reach the AI. Check your key and internet." }
      ui.post { say(answer) }
    }
  }

  override fun onDestroy() { dead = true; stopWake(); stt?.destroy(); tts.shutdown(); super.onDestroy() }
}
