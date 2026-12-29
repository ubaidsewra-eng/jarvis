package me.jarvis

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Free-first task router for a user-owned OpenAI-compatible local model server. */
object OrionModelEngine {
    enum class Task { REASONING, CHAT, CODING }
    enum class Mode { HYBRID, LOCAL, ONLINE }
    data class Route(val task: Task, val model: String, val label: String)

    /** Hybrid is the default: prefer on-device inference and use the configured server as fallback. */
    fun mode(prefs: SharedPreferences): Mode = when (prefs.getString("ai_mode", "hybrid")?.lowercase()) {
        "local" -> Mode.LOCAL
        "online" -> Mode.ONLINE
        else -> Mode.HYBRID
    }

    fun route(prompt: String, prefs: SharedPreferences): Route {
        val coding = Regex("\\b(code|coding|debug|bug|compile|function|class|kotlin|java|python|javascript|typescript|html|css|sql|app|website|script|program|repo|github)\\b", RegexOption.IGNORE_CASE).containsMatchIn(prompt)
        val reasoning = Regex("\\b(analy[sz]e|compare|plan|architecture|reason|research|explain deeply|step by step|strategy)\\b", RegexOption.IGNORE_CASE).containsMatchIn(prompt)
        return when {
            coding -> Route(Task.CODING, prefs.getString("model_coding", "qwen2.5-coder:7b")!!.trim(), "Coding")
            reasoning -> Route(Task.REASONING, prefs.getString("model_reasoning", "deepseek-r1:8b")!!.trim(), "Reasoning")
            else -> Route(Task.CHAT, prefs.getString("model_chat", "qwen2.5:3b")!!.trim(), "Fast chat")
        }
    }

    fun configured(baseUrl: String) = baseUrl.trim().startsWith("http://") || baseUrl.trim().startsWith("https://")

    @Throws(Exception::class)
    fun complete(baseUrl: String, model: String, systemPrompt: String, userPrompt: String, timeoutMs: Int = 120000): String {
        require(configured(baseUrl)) { "Configure a local model server URL first." }
        require(model.isNotBlank()) { "Choose a model name first." }
        val root = baseUrl.trim().trimEnd('/')
        val endpoint = if (root.endsWith("/chat/completions")) root else "$root/chat/completions"
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 15000
        connection.readTimeout = timeoutMs
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))
            .put(JSONObject().put("role", "user").put("content", userPrompt))
        val body = JSONObject().put("model", model).put("messages", messages).put("stream", false)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val responseBody = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        connection.disconnect()
        if (status !in 200..299) throw IllegalStateException("Model server returned HTTP $status: " + responseBody.take(500))
        val answer = JSONObject(responseBody).optJSONArray("choices")?.optJSONObject(0)
            ?.optJSONObject("message")?.optString("content").orEmpty()
        if (answer.isBlank()) throw IllegalStateException("The selected model returned an empty answer.")
        return answer
    }
}
