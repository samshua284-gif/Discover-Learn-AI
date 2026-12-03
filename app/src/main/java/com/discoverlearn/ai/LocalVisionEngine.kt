package com.discoverlearn.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

internal object LocalModel {
    const val FILE_NAME = "gemma-3n-E2B-it-int4.litertlm"
    const val MODEL_BYTES = 3660000000L
    const val MODEL_URL = "https://huggingface.co/google/gemma-3n-E2B-it-litert-lm/resolve/main/gemma-3n-E2B-it-int4.litertlm?download=true"
    fun file(context: Context) = File(context.filesDir, FILE_NAME)

    fun download(context: Context, token: String, progress: (Long, Long) -> Unit) {
        val target = file(context)
        val partial = File(context.filesDir, "$FILE_NAME.part")
        val existing = if (partial.exists()) partial.length() else 0L
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30000
            readTimeout = 60000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "DiscoverLearnAI-Android")
            if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            connection.connect()
            val code = connection.responseCode
            if (code == 401 || code == 403) {
                throw IllegalStateException("رفض Hugging Face التنزيل. وافق على ترخيص Gemma وسجّل الدخول، ثم أدخل Access Token بصلاحية قراءة.")
            }
            if (existing > 0 && code != HttpURLConnection.HTTP_PARTIAL) {
                partial.delete()
                throw IllegalStateException("تعذّر استئناف التنزيل؛ أعد المحاولة لبدء تنزيل جديد.")
            }
            if (code !in 200..299) throw IllegalStateException("فشل تنزيل النموذج: HTTP $code")
            val total = connection.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
                ?: connection.contentLengthLong.takeIf { it > 0 } ?: MODEL_BYTES
            connection.inputStream.use { input ->
                java.io.FileOutputStream(partial, true).buffered().use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    var count: Int
                    var done = existing
                    while (input.read(buffer).also { count = it } != -1) {
                        output.write(buffer, 0, count)
                        done += count
                        progress(done, total)
                    }
                    output.flush()
                }
            }
            if (partial.length() < 1000000000L) throw IllegalStateException("حجم الملف الذي تم تنزيله غير مكتمل (${partial.length()} بايت).")
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) throw IllegalStateException("تعذّر تثبيت ملف النموذج.")
        } finally { connection.disconnect() }
    }
}

internal class LocalVisionEngine(private val context: Context) : AutoCloseable {
    private var engine: Engine? = null
    private var conversation: com.google.ai.edge.litertlm.Conversation? = null

    fun initialize() {
        val model = LocalModel.file(context)
        check(model.exists() && model.length() > 1000000000L) { "نزّل النموذج أولاً." }
        val instance = Engine(EngineConfig(
            modelPath = model.absolutePath,
            backend = Backend.CPU(),
            visionBackend = Backend.GPU(),
            cacheDir = context.cacheDir.absolutePath
        ))
        try {
            instance.initialize()
            engine = instance
            conversation = instance.createConversation()
        } catch (t: Throwable) {
            runCatching { instance.close() }
            throw t
        }
    }

    fun ask(imagePath: String, prompt: String): String {
        val chat = checkNotNull(conversation) { "المحرك المحلي غير مهيأ." }
        val image = File(imagePath)
        check(image.exists() && image.length() > 0L) { "ملف الصورة غير موجود أو فارغ." }
        val response = chat.sendMessage(Contents.of(
            Content.ImageFile(image.absolutePath),
            Content.Text(prompt)
        ))
        return response.contents.toString().trim().also {
            check(it.isNotBlank()) { "أعاد النموذج استجابة فارغة. تحقق من توافق ملف النموذج ومحرك الرؤية، ثم أعد المحاولة." }
        }
    }

    fun askFollowUp(prompt: String): String {
        val chat = checkNotNull(conversation) { "ابدأ بتحليل صورة أولاً." }
        return chat.sendMessage(prompt).contents.toString().trim().also {
            check(it.isNotBlank()) { "أعاد النموذج استجابة فارغة." }
        }
    }

    override fun close() {
        runCatching { conversation?.close() }
        conversation = null
        runCatching { engine?.close() }
        engine = null
    }
}
