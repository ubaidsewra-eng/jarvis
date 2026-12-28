package me.jarvis
import android.app.Activity
import android.content.ContentValues
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Base64
import android.widget.*
import org.json.*
import java.net.*
import kotlin.concurrent.thread

class Studio : Activity() {
  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    val prompt = EditText(this).apply { hint = "Describe the image"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
    val status = TextView(this).apply { setTextColor(Color.WHITE) }
    val picture = ImageView(this).apply { adjustViewBounds = true }
    val make = Button(this).apply { text = "Create image" }
    make.setOnClickListener {
      val key = getSharedPreferences("j", MODE_PRIVATE).getString("key", "")!!
      val text = prompt.text.toString().trim()
      if (key.isEmpty()) status.text = "Add your Gemini key in Setup first"
      else if (text.isNotEmpty()) {
        make.isEnabled = false; status.text = "Creating..."
        thread { generate(key, text, status, picture, make) }
      }
    }
    setContentView(ScrollView(this).apply {
      fitsSystemWindows = true; setBackgroundColor(Color.parseColor("#0B1020"))
      addView(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL; setPadding(40, 40, 40, 40)
        addView(prompt); addView(make); addView(status); addView(picture)
      })
    })
  }

  private fun generate(key: String, text: String, status: TextView, picture: ImageView, make: Button) {
    var code = 0
    try {
      val c = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-nano-banana-2.1:generateContent").openConnection() as HttpURLConnection
      c.connectTimeout = 15000; c.readTimeout = 120000; c.doOutput = true
      c.setRequestProperty("x-goog-api-key", key)
      c.setRequestProperty("Content-Type", "application/json")
      val body = JSONObject()
        .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))))
        .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE")))
      c.outputStream.use { it.write(body.toString().toByteArray()) }
      code = c.responseCode
      val parts = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("candidates")
        .getJSONObject(0).getJSONObject("content").getJSONArray("parts")
      var data: String? = null
      for (i in 0 until parts.length()) parts.getJSONObject(i).optJSONObject("inlineData")?.let { data = it.getString("data") }
      val bytes = Base64.decode(data!!, Base64.DEFAULT)
      val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
      var saved = false
      if (Build.VERSION.SDK_INT >= 29) {
        val v = ContentValues().apply {
          put(MediaStore.Images.Media.DISPLAY_NAME, "orion_${System.currentTimeMillis()}.png")
          put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        }
        contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)?.let { uri ->
          contentResolver.openOutputStream(uri)?.use { saved = bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
      }
      runOnUiThread { picture.setImageBitmap(bitmap); status.text = if (saved) "Saved to your gallery" else "Created"; make.isEnabled = true }
    } catch (e: Exception) {
      runOnUiThread {
        status.text = "No image (error $code). Image creation needs billing enabled on your Gemini key."
        make.isEnabled = true
      }
    }
  }
}
