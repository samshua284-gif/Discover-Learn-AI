package com.discoverlearn.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

private val Ink = Color(0xFF100D2B)
private val Violet = Color(0xFF762BDA)
private val Aqua = Color(0xFF67D9FF)
private val CardBg = Color(0xFF211A49)
private val executor = Executors.newSingleThreadExecutor()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DiscoverLearnApp() }
    }
}

private data class Discovery(
    val name: String, val category: String, val confidence: String,
    val summary: String, val description: String, val facts: String,
    val uses: String, val caution: String
)

@Composable
fun DiscoverLearnApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("discover_learn", 0) }
    var endpoint by remember { mutableStateOf(prefs.getString("endpoint", "") ?: "") }
    var showSettings by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf<Discovery?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var question by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    var history by remember { mutableStateOf(prefs.getString("history", "[]") ?: "[]") }

    fun loadImage(uri: Uri) {
        try {
            context.contentResolver.openInputStream(uri).use { stream ->
                image = BitmapFactory.decodeStream(stream)
                result = null
                error = ""
            }
        } catch (_: Exception) { error = "تعذّر فتح الصورة. جرّب صورة أخرى." }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) loadImage(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) { image = bitmap; result = null; error = "" }
    }

    fun identify(userQuestion: String = "") {
        val selected = image
        if (selected == null) { error = "التقط صورة أو اختر صورة أولاً."; return }
        if (endpoint.isBlank()) { showSettings = true; error = "أضف رابط خادم الذكاء الاصطناعي أولاً."; return }
        busy = true
        error = ""
        val output = ByteArrayOutputStream()
        selected.compress(Bitmap.CompressFormat.JPEG, 82, output)
        val encoded = android.util.Base64.encodeToString(output.toByteArray(), android.util.Base64.NO_WRAP)
        val base = endpoint.trim().trimEnd('/')
        executor.execute {
            try {
                val connection = URL(base + "/api/v1/identify").openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.connectTimeout = 20000
                connection.readTimeout = 90000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                val payload = JSONObject().put("image_base64", encoded)
                    .put("mime_type", "image/jpeg").put("language", "ar").put("question", userQuestion)
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val body = stream.bufferedReader().use { it.readText() }
                connection.disconnect()
                if (status !in 200..299) throw Exception(JSONObject(body).optString("detail", "فشل تحليل الصورة ($status)"))
                val json = JSONObject(body)
                val data = Discovery(
                    json.optString("name", "غير محدد"), json.optString("category", "عام"),
                    json.optString("confidence", "غير متاح"), json.optString("summary", ""),
                    json.optString("description", ""),
                    json.optJSONArray("facts")?.let { a -> (0 until a.length()).joinToString("\\n") { "• " + a.optString(it) } } ?: "",
                    json.optJSONArray("uses")?.let { a -> (0 until a.length()).joinToString("\\n") { "• " + a.optString(it) } } ?: "",
                    json.optString("caution", "")
                )
                Handler(Looper.getMainLooper()).post {
                    result = data
                    busy = false
                    val array = try { org.json.JSONArray(history) } catch (_: Exception) { org.json.JSONArray() }
                    array.put(0, JSONObject().put("name", data.name).put("category", data.category).put("summary", data.summary))
                    while (array.length() > 30) array.remove(array.length() - 1)
                    history = array.toString()
                    prefs.edit().putString("history", history).apply()
                }
            } catch (e: Exception) {
                Handler(Looper.getMainLooper()).post {
                    busy = false
                    error = e.message ?: "تعذّر الاتصال بالخادم."
                }
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = CardBg, primary = Color(0xFFB78AFF))) {
        Scaffold(containerColor = Ink, bottomBar = {
            NavigationBar(containerColor = Color(0xFF171333)) {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0; showHistory = false },
                    icon = { Icon(Icons.Default.Home, null) }, label = { Text("الرئيسية") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1; showHistory = true },
                    icon = { Icon(Icons.Default.Bookmarks, null) }, label = { Text("مكتبتي") })
                NavigationBarItem(selected = false, onClick = { showSettings = true },
                    icon = { Icon(Icons.Default.Settings, null) }, label = { Text("الإعدادات") })
            }
        }) { padding ->
            if (showHistory) {
                HistoryScreen(history, onBack = { showHistory = false; tab = 0 }, onOpen = { item ->
                    result = Discovery(item.optString("name"), item.optString("category"), "غير متاح",
                        item.optString("summary"), "", "", "", "")
                    showHistory = false
                    tab = 0
                })
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding)
                        .background(Brush.verticalGradient(listOf(Color(0xFF24104B), Ink, Color(0xFF0B1027))))
                        .padding(horizontal = 18.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "الإعدادات", tint = Color.White) }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("اكتشف وتعلّم", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                                Text("معرفة أعمق .. لعالم أوسع", color = Color(0xFFD6C8F6), fontSize = 13.sp)
                            }
                            Icon(Icons.Default.AutoAwesome, null, tint = Color(0xFFB98AFF), modifier = Modifier.size(34.dp))
                        }
                        Spacer(Modifier.height(20.dp))
                        Card(shape = RoundedCornerShape(25.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
                            Box(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xFF4B1A94), Color(0xFF9B25BD), Color(0xFF37206D)))).padding(20.dp)) {
                                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                                    Text("كل ما حولك يحمل حكاية", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                    Text("التقط صورة، وسنساعدك على فهم ما تراه", color = Color(0xFFF1E7FF), fontSize = 13.sp)
                                    Spacer(Modifier.height(12.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(onClick = { gallery.launch("image/*") }, colors = ButtonDefaults.buttonColors(containerColor = Color.White)) {
                                            Icon(Icons.Default.PhotoLibrary, null, tint = Violet)
                                            Spacer(Modifier.width(6.dp))
                                            Text("المعرض", color = Violet)
                                        }
                                        Button(onClick = { camera.launch(null) }, colors = ButtonDefaults.buttonColors(containerColor = Aqua)) {
                                            Icon(Icons.Default.CameraAlt, null, tint = Ink)
                                            Spacer(Modifier.width(6.dp))
                                            Text("التقط صورة", color = Ink)
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text("اختر صورة واضحة لشيء واحد قدر الإمكان، ثم اضغط تحليل الصورة للحصول على تعريف وشرح تفصيلي.",
                            color = Color(0xFFCDC6E8), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End)
                        Spacer(Modifier.height(14.dp))
                        image?.let { selected ->
                            Image(bitmap = selected.asImageBitmap(), contentDescription = "الصورة المختارة",
                                modifier = Modifier.fillMaxWidth().heightIn(max = 250.dp))
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = { identify() }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Violet)) {
                                Icon(Icons.Default.AutoAwesome, null)
                                Spacer(Modifier.width(8.dp))
                                Text(if (busy) "جارٍ التحليل..." else "حلّل الصورة بالذكاء الاصطناعي")
                            }
                        }
                        if (busy) { Spacer(Modifier.height(12.dp)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        if (error.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(error, color = Color(0xFFFF9A9A), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End)
                        }
                        result?.let { data ->
                            Spacer(Modifier.height(20.dp))
                            ResultCard(data)
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(value = question, onValueChange = { question = it }, modifier = Modifier.fillMaxWidth(),
                                label = { Text("اسأل سؤالاً إضافياً عن هذا الشيء") }, shape = RoundedCornerShape(16.dp))
                            Button(onClick = { identify(question); question = "" }, enabled = !busy && question.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Violet)) {
                                Text("أرسل سؤالي")
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text("مجالات الاكتشاف", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End)
                    }
                    items(listOf("الحيوانات 🐾", "النباتات 🌿", "الحشرات 🦋", "الأجهزة والتقنيات 💡", "الأدوات اليومية 🧰", "المعالم والآثار 🏛️", "الأطعمة 🍎", "الصخور والمعادن 💎")) { label ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(15.dp)) {
                            Text(label, Modifier.fillMaxWidth().padding(14.dp), color = Color.White, textAlign = TextAlign.End)
                        }
                    }
                }
            }
        }
        if (showSettings) {
            AlertDialog(onDismissRequest = { showSettings = false },
                title = { Text("إعدادات محرك الذكاء الاصطناعي", textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth()) },
                text = {
                    Column {
                        Text("رابط الخادم (Backend URL). لا تضع مفتاح OpenAI هنا.", fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(value = endpoint, onValueChange = { endpoint = it },
                            label = { Text("https://your-service.example.com") }, singleLine = true)
                        Text("انشر خادم المشروع أولاً وأضف OPENAI_API_KEY كمتغير سري في الاستضافة.", fontSize = 12.sp, color = Color.Gray)
                    }
                },
                confirmButton = { TextButton(onClick = { prefs.edit().putString("endpoint", endpoint.trim()).apply(); showSettings = false }) { Text("حفظ") } },
                dismissButton = { TextButton(onClick = { showSettings = false }) { Text("إغلاق") } }
            )
        }
    }
}

@Composable
private fun ResultCard(data: Discovery) {
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxWidth().padding(17.dp), horizontalAlignment = Alignment.End) {
            Text(data.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(data.category + " • مستوى الثقة: " + data.confidence, color = Aqua, fontSize = 12.sp)
            if (data.summary.isNotBlank()) Section("نبذة مختصرة", data.summary)
            if (data.description.isNotBlank()) Section("الشرح التفصيلي", data.description)
            if (data.facts.isNotBlank()) Section("معلومات وحقائق", data.facts)
            if (data.uses.isNotBlank()) Section("الاستخدامات أو الأهمية", data.uses)
            if (data.caution.isNotBlank()) Section("تنبيه مهم", data.caution)
        }
    }
}

@Composable
private fun Section(title: String, body: String) {
    Spacer(Modifier.height(12.dp))
    Text(title, color = Color(0xFFB98AFF), fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End)
    Text(body, color = Color(0xFFE5E0F4), modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.End, lineHeight = 22.sp)
}

@Composable
private fun HistoryScreen(history: String, onBack: () -> Unit, onOpen: (JSONObject) -> Unit) {
    val saved = remember(history) {
        val array = try { org.json.JSONArray(history) } catch (_: Exception) { org.json.JSONArray() }
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }
    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack) { Text("عودة") }
            Text("مكتبتي", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        }
        if (saved.isEmpty()) Text("لم تحفظ أي اكتشاف بعد.", color = Color.LightGray,
            modifier = Modifier.fillMaxWidth().padding(top = 40.dp), textAlign = TextAlign.Center)
        LazyColumn {
            items(saved) { item ->
                Card(Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable { onOpen(item) },
                    colors = CardDefaults.cardColors(containerColor = CardBg)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.End) {
                        Text(item.optString("name"), color = Color.White, fontWeight = FontWeight.Bold)
                        Text(item.optString("category"), color = Aqua, fontSize = 12.sp)
                        Text(item.optString("summary"), color = Color.LightGray, maxLines = 2)
                    }
                }
            }
        }
    }
}
