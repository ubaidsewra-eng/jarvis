package me.jarvis

import android.app.DownloadManager
import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * Small, phone-oriented GGUF catalogue. These are pretrained third-party models;
 * Orion downloads them on demand and does not bundle multi-gigabyte weights in its APK.
 */
object OrionModelLibrary {
    data class Model(
        val id: String,
        val title: String,
        val purpose: String,
        val filename: String,
        val url: String,
        val size: String
    )

    val models = listOf(
        Model(
            "chat",
            "Qwen 2.5 1.5B Instruct",
            "General chat and everyday assistance",
            "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            "about 1.12 GB"
        ),
        Model(
            "reasoning",
            "DeepSeek R1 Distill Qwen 1.5B",
            "Reasoning and step-by-step problem solving",
            "DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf",
            "https://huggingface.co/bartowski/DeepSeek-R1-Distill-Qwen-1.5B-GGUF/resolve/main/DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf",
            "about 1.12 GB"
        ),
        Model(
            "coding",
            "Qwen 2.5 Coder 1.5B Instruct",
            "Code generation, debugging and programming help",
            "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            "https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            "about 1.12 GB"
        )
    )

    private fun directory(context: Context): File =
        File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "orion-models").apply { mkdirs() }

    fun modelFile(context: Context, model: Model): File = File(directory(context), model.filename)

    private fun downloadState(context: Context, model: Model): String {
        if (modelFile(context, model).let { it.exists() && it.length() > 1_000_000_000L }) return "Downloaded"
        val id = context.getSharedPreferences("orion_models", Context.MODE_PRIVATE).getLong("download_${model.id}", -1L)
        if (id >= 0L) {
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val cursor = manager.query(DownloadManager.Query().setFilterById(id))
            cursor?.use {
                if (it.moveToFirst()) {
                    return when (it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                        DownloadManager.STATUS_RUNNING -> "Downloading"
                        DownloadManager.STATUS_PAUSED -> "Paused"
                        DownloadManager.STATUS_PENDING -> "Waiting"
                        DownloadManager.STATUS_SUCCESSFUL -> "Checking file"
                        DownloadManager.STATUS_FAILED -> "Download failed"
                        else -> "Not downloaded"
                    }
                }
            }
        }
        return "Not downloaded"
    }

    private fun startDownload(context: Context, model: Model, refresh: () -> Unit) {
        val target = modelFile(context, model)
        if (target.exists() && target.length() > 1_000_000_000L) {
            Toast.makeText(context, "This model is already downloaded.", Toast.LENGTH_SHORT).show()
            refresh()
            return
        }
        val request = DownloadManager.Request(Uri.parse(model.url))
            .setTitle("Orion: ${model.title}")
            .setDescription("Downloading ${model.size}. Wi-Fi is recommended.")
            .setMimeType("application/octet-stream")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "orion-models/${model.filename}")
        val id = (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
        context.getSharedPreferences("orion_models", Context.MODE_PRIVATE).edit()
            .putLong("download_${model.id}", id).apply()
        Toast.makeText(context, "Download started. Check Android notifications for progress.", Toast.LENGTH_LONG).show()
        refresh()
    }

    fun show(context: Context) {
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 12, 32, 12)
        }
        val scroll = ScrollView(context).apply { addView(content) }
        lateinit var dialog: AlertDialog

        fun refresh() {
            content.removeAllViews()
            val intro = TextView(context).apply {
                text = "ON-DEVICE MODEL LIBRARY\nDownload only the models you want. Each file is around 1.1 GB. Keep at least 4–5 GB free if you plan to download all three. Wi-Fi recommended.\n\nOrion includes a native llama.cpp CPU inference integration. It loads one model at a time with a conservative 2,048-token context. Build and real-device inference tests are still required before treating it as production-ready."
                textSize = 14f
                setPadding(0, 0, 0, 20)
            }
            content.addView(intro)
            models.forEach { model ->
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(18, 14, 18, 14)
                    setBackgroundColor(0xFF182039.toInt())
                }
                card.addView(TextView(context).apply {
                    text = model.title
                    textSize = 17f
                    setTextColor(0xFFFFFFFF.toInt())
                })
                card.addView(TextView(context).apply {
                    text = "${model.purpose}\nSize: ${model.size}\nStatus: ${downloadState(context, model)}"
                    textSize = 13f
                    setTextColor(0xFFCCD5EE.toInt())
                    setPadding(0, 6, 0, 10)
                })
                val action = TextView(context).apply {
                    text = if (downloadState(context, model) == "Downloaded") "DOWNLOADED" else "DOWNLOAD MODEL"
                    textSize = 14f
                    setTextColor(0xFF7DEBFF.toInt())
                    setPadding(0, 8, 0, 8)
                    isClickable = true
                    setOnClickListener { startDownload(context, model) { refresh() } }
                }
                card.addView(action)
                content.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 18
                })
            }
            content.addView(TextView(context).apply {
                text = "Downloaded files are kept in Orion's private app storage. Removing Orion will remove these files."
                textSize = 12f
                setTextColor(0xFF9BA8C8.toInt())
            })
        }
        refresh()
        dialog = AlertDialog.Builder(context)
            .setTitle("Orion Model Library")
            .setView(scroll)
            .setPositiveButton("Close", null)
            .setNeutralButton("Refresh", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { refresh() }
        }
        dialog.show()
    }
}
