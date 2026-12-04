package com.discoverlearn.ai

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal data class RelatedImage(
    val title: String,
    val imageUrl: String,
    val bitmap: Bitmap
)

internal object RelatedImageService {
    fun search(query: String): List<RelatedImage> {
        require(query.isNotBlank()) { "اكتب اسم المعلومة للبحث عن صورها." }
        val encoded = URLEncoder.encode(query.take(120), "UTF-8")
        val endpoint = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=$encoded&gsrnamespace=6&gsrlimit=8&prop=imageinfo&iiprop=url&iiurlwidth=720&format=json&origin=*"
        val jsonText = getText(endpoint)
        val root = JSONObject(jsonText)
        val pages = root.optJSONObject("query")?.optJSONObject("pages")
            ?: return emptyList()
        val results = mutableListOf<RelatedImage>()
        val keys = pages.keys()
        while (keys.hasNext() && results.size < 6) {
            val page = pages.getJSONObject(keys.next())
            val title = page.optString("title", "صورة توضيحية")
            val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val thumb = info.optString("thumburl").ifBlank { info.optString("url") }
            if (thumb.isBlank()) continue
            try {
                val bytes = getBytes(thumb)
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
                results.add(RelatedImage(title.removePrefix("File:"), thumb, bitmap))
            } catch (_: Exception) { }
        }
        return results
    }

    fun save(context: Context, item: RelatedImage): String {
        val name = "DiscoverLearn_" + System.currentTimeMillis() + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DiscoverLearn")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("تعذّر إنشاء ملف في معرض الصور.")
        try {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                if (!item.bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)) {
                    throw IllegalStateException("تعذّر حفظ الصورة.")
                }
            } ?: throw IllegalStateException("تعذّر فتح ملف الصورة للحفظ.")
            if (Build.VERSION.SDK_INT >= 29) {
                val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                context.contentResolver.update(uri, ready, null, null)
            }
            return "تم حفظ الصورة في Pictures/DiscoverLearn داخل المعرض."
        } catch (t: Throwable) {
            context.contentResolver.delete(uri, null, null)
            throw t
        }
    }

    private fun getText(address: String): String = String(getBytes(address), Charsets.UTF_8)

    private fun getBytes(address: String): ByteArray {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("User-Agent", "DiscoverLearnAI/2.1 (Android educational app)")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("فشل الاتصال بمصدر الصور: HTTP $code")
            return connection.inputStream.use { it.readBytes() }
        } finally { connection.disconnect() }
    }
}
