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
import kotlinx.coroutines.runBlocking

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
  private var recognitionRetries = 0
  private var lastPartialText = ""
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

  private fun listen() {
    recognitionRetries = 0
    lastPartialText = ""
    buzz(60)
    show("listening")
    ui.postDelayed({ command() }, 150)
  }

  private fun say(t: String) { note("Orion: $t"); lastAnswer = t; show("speaking"); tts.speak(t, TextToSpeech.QUEUE_FLUSH, null, "done") }

  private fun command() {
    if (!SpeechRecognizer.isRecognitionAvailable(this)) return say("Speech recognition is missing. Install or enable the Google app.")
    words = 0
    stt?.destroy()
    stt = SpeechRecognizer.createSpeechRecognizer(this).apply {
      setRecognitionListener(object : android.speech.RecognitionListener {
        override fun onResults(b: Bundle) {
          level = 0f
          recognitionRetries = 0
          val t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            ?: lastPartialText.takeIf { it.isNotBlank() }
          if (t == null) say("I couldn't hear a clear command. Tap the orb and try again.")
          else handle(t)
        }
        override fun onPartialResults(b: Bundle?) {
          val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
          lastPartialText = t
          val n = t.split(" ").count { it.isNotBlank() }
          if (n > words) buzz(25)
          words = n
          show("listening", t)
        }
        override fun onRmsChanged(v: Float) { level = ((v + 2f) / 12f).coerceIn(0f, 1f) }
        override fun onError(e: Int) {
          level = 0f
          if (!dead && (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) && recognitionRetries < 1) {
            recognitionRetries++
            note("No clear speech detected. Listening once more…")
            ui.postDelayed({ if (!dead && busy) command() }, 650)
          } else if (lastPartialText.isNotBlank()) {
            val recovered = lastPartialText
            lastPartialText = ""
            handle(recovered)
          } else {
            val message = when (e) {
              SpeechRecognizer.ERROR_NO_MATCH -> "I couldn't recognise those words. Please speak a little closer to the microphone."
              SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't hear anything. Tap the orb and try again."
              SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is missing. Allow it in Android settings."
              SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition needs a working internet connection."
              SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognition is busy. Please try again."
              else -> "Voice recognition failed (error $e). Please tap the orb and try again."
            }
            note(message)
            say(message)
          }
        }
        override fun onReadyForSpeech(b: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(t: Int, b: Bundle?) {}
      })
      startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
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
    val prefs = getSharedPreferences("j", MODE_PRIVATE)
    val baseUrl = prefs.getString("model_base_url", "")!!.trim()
    val route = OrionModelEngine.route(q, prefs)
    val mode = OrionModelEngine.mode(prefs)
    val remoteAvailable = OrionModelEngine.configured(baseUrl)
    val systemPrompt = when (route.task) {
      OrionModelEngine.Task.CODING -> "You are Orion, a careful software engineer. Produce correct, complete code. Explain assumptions and how to test it. Never claim code was tested unless it was."
      OrionModelEngine.Task.REASONING -> "You are Orion, a rigorous reasoning assistant. Think carefully, state uncertainty, and give a clear structured answer."
      else -> "You are Orion, a fast and friendly personal assistant. Be accurate, concise, and use simple language."
    }
    val localModelId = when (route.task) {
      OrionModelEngine.Task.CODING -> "coding"
      OrionModelEngine.Task.REASONING -> "reasoning"
      OrionModelEngine.Task.CHAT -> "chat"
    }
    val localModel = OrionModelLibrary.models.first { it.id == localModelId }
    val localFile = OrionModelLibrary.modelFile(this, localModel)
    val localAvailable = localFile.exists() && localFile.length() >= 1_000_000_000L

    if (mode == OrionModelEngine.Mode.LOCAL && !localAvailable) {
      return say("Download the ${localModel.title} model in Setup, then try again.")
    }
    if (mode == OrionModelEngine.Mode.ONLINE && !remoteAvailable) {
      return say("Online mode needs an OpenAI-compatible model server. Add its URL in Orion Settings.")
    }
    if (mode == OrionModelEngine.Mode.HYBRID && !localAvailable && !remoteAvailable) {
      return say("Hybrid mode needs a downloaded local model or an online model server. Download a model or add a server URL in Settings.")
    }

    val mine = turn
    val routeDescription = when (mode) {
      OrionModelEngine.Mode.LOCAL -> "Local · ${localModel.title}"
      OrionModelEngine.Mode.ONLINE -> "Online · ${route.model}"
      OrionModelEngine.Mode.HYBRID -> if (localAvailable) "Hybrid · local first" else "Hybrid · online fallback"
    }
    show("thinking", route.label + " · " + routeDescription)
    thread {
      val answer = try {
        when (mode) {
          OrionModelEngine.Mode.ONLINE -> OrionModelEngine.complete(baseUrl, route.model, systemPrompt, q)
          OrionModelEngine.Mode.LOCAL -> runBlocking {
            OrionLocalModelRuntime.generate(this@Wake, localFile.absolutePath, systemPrompt, q,
              onPartial = { partialAnswer ->
                ui.post { if (turn == mine && !dead) show("thinking", partialAnswer.takeLast(140)) }
              },
              onStatus = { status ->
                ui.post { if (turn == mine && !dead) show("thinking", status) }
              })
          }
          OrionModelEngine.Mode.HYBRID -> {
            if (localAvailable) {
              try {
                runBlocking {
                  OrionLocalModelRuntime.generate(this@Wake, localFile.absolutePath, systemPrompt, q,
                    onPartial = { partialAnswer ->
                      ui.post { if (turn == mine && !dead) show("thinking", partialAnswer.takeLast(140)) }
                    },
                    onStatus = { status ->
                      ui.post { if (turn == mine && !dead) show("thinking", status) }
                    })
                }
              } catch (localError: Throwable) {
                if (!remoteAvailable) throw localError
                ui.post { if (turn == mine && !dead) show("thinking", "Local model unavailable. Trying online fallback…") }
                OrionModelEngine.complete(baseUrl, route.model, systemPrompt, q)
              }
            } else {
              ui.post { if (turn == mine && !dead) show("thinking", "Local model not downloaded. Using online fallback…") }
              OrionModelEngine.complete(baseUrl, route.model, systemPrompt, q)
            }
          }
        }
      } catch (e: Throwable) {
        "I could not run the selected AI model. " + (e.message ?: e.javaClass.simpleName + ". Check the model server, model file and available memory.")
      }
      ui.post {
        if (turn == mine && !dead) {
          lastAnswer = answer
          note("Orion (" + route.label + "): " + answer)
          show("speaking")
          tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "done")
        }
      }
    }
  }
  override fun onDestroy() { dead = true; turn++; stopWake(); stt?.destroy(); tts.shutdown(); level = 0f; note("Stopped."); show("idle"); super.onDestroy() }
}
