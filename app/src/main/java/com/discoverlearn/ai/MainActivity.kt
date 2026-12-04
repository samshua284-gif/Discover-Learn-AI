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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

private val Ink = Color(0xFF100D2B)
private val Violet = Color(0xFF762BDA)
private val Aqua = Color(0xFF67D9FF)
private val CardBg = Color(0xFF211A49)
private val worker = Executors.newSingleThreadExecutor()
private val ui = Handler(Looper.getMainLooper())

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DiscoverLearnApp() }
    }
}

@Composable
private fun DiscoverLearnApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("discover_learn", 0) }
    var token by remember { mutableStateOf(prefs.getString("hf_token", "") ?: "") }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var imagePath by remember { mutableStateOf<String?>(null) }
    var answer by remember { mutableStateOf("") }
    var question by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var progressText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var engineReady by remember { mutableStateOf(false) }
    var engineStatus by remember { mutableStateOf("النموذج موجود - يحتاج تشغيل") }
    var showSettings by remember { mutableStateOf(false) }
    val modelExists = remember { mutableStateOf(LocalModel.file(context).exists()) }
    var imageQuery by remember { mutableStateOf("") }
    val relatedImages = remember { mutableStateListOf<RelatedImage>() }
    var imageSearchBusy by remember { mutableStateOf(false) }
    var imageSaveStatus by remember { mutableStateOf("") }

    // Reduce image dimensions before inference to limit RAM use and vision latency.
    fun saveImage(source: Bitmap) {
        val maxSide = 512
        val scale = minOf(1f, maxSide.toFloat() / maxOf(source.width, source.height))
        val bitmap = if (scale < 1f) Bitmap.createScaledBitmap(
            source,
            (source.width * scale).toInt().coerceAtLeast(1),
            (source.height * scale).toInt().coerceAtLeast(1),
            true
        ) else source
        val file = File(context.cacheDir, "current_discovery.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        image = bitmap
        imagePath = file.absolutePath
        answer = ""
        relatedImages.clear()
        imageQuery = ""
        imageSaveStatus = ""
        error = ""
    }

    fun chooseUri(uri: Uri) {
        try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri).use { stream -> BitmapFactory.decodeStream(stream, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("تعذر قراءة أبعاد الصورة")
            val largest = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (largest / (sample * 2) >= 768) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = resolver.openInputStream(uri).use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            } ?: error("تعذر فك ترميز الصورة")
            saveImage(bitmap)
        } catch (t: Throwable) { error = t.message ?: "تعذّر فتح الصورة" }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) chooseUri(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) saveImage(bitmap)
    }

    fun downloadModel() {
        if (downloading) return
        downloading = true
        busy = true
        error = ""
        prefs.edit().putString("hf_token", token.trim()).apply()
        worker.execute {
            try {
                LocalModel.download(context, token.trim()) { done, total ->
                    ui.post {
                        progress = (done.toDouble() / total.coerceAtLeast(1L)).toFloat().coerceIn(0f, 1f)
                        progressText = "%,.0f / %,.0f MB".format(done / 1048576.0, total / 1048576.0)
                    }
                }
                ui.post {
                    modelExists.value = true
                    progress = 1f
                    progressText = "اكتمل تنزيل النموذج"
                    downloading = false
                    busy = false
                }
            } catch (t: Throwable) {
                ui.post { downloading = false; busy = false; error = t.message ?: "فشل تنزيل النموذج" }
            }
        }
    }

    fun initializeModel() {
        if (!modelExists.value) { error = "نزّل النموذج أولاً."; return }
        if (busy || engineReady) return
        busy = true
        error = ""
        engineStatus = "جارٍ تهيئة المحرك المحلي... قد تستغرق العملية بعض الوقت."
        worker.execute {
            try {
                val local = LocalVisionEngine(context)
                local.initialize()
                LocalEngineHolder.replace(local)
                ui.post { engineReady = true; busy = false; engineStatus = "المحرك المحلي جاهز. يمكنك فصل الإنترنت."; error = "" }
            } catch (t: Throwable) {
                ui.post { busy = false; engineStatus = "فشل تشغيل المحرك المحلي"; error = (t.message ?: t.javaClass.simpleName) + " [" + t.javaClass.simpleName + "]" }
            }
        }
    }

    fun analyze(followUp: Boolean = false) {
        if (!engineReady) { error = "شغّل المحرك المحلي أولاً."; return }
        if (busy) return
        val path = imagePath
        if (!followUp && path == null) { error = "التقط صورة أو اختر صورة أولاً."; return }
        val prompt = if (followUp) question.trim() else
            "أنت محلل صور تعليمي دقيق. حلّل الصورة بالعربية بإجابة منظمة لا تتجاوز 180 كلمة. ابدأ بتحديد العنصر أو المشهد الأبرز واسمه ونوعه. ثم اذكر السمات المرئية التي تدعم التعرف عليه، مثل الشكل واللون والمواد والعلامات والنقوش والأجزاء الظاهرة، واشرح وظيفته أو دلالته فقط إذا كان ذلك مدعوماً بما يظهر. إذا أمكن تحديد الشركة أو الفصيلة فاذكرها مع درجة الثقة والقرينة المرئية؛ وإلا فقل إنها غير قابلة للتأكيد من الصورة. لا تخمّن الطراز أو سنة الصنع أو المواصفات غير الظاهرة، ولا تضف معلومات غير مؤكدة. افصل بوضوح بين ما تراه وما تستنتجه، واذكر ما لا يمكن الجزم به."
        if (followUp && question.isBlank()) { error = "اكتب سؤالك أولاً."; return }
        busy = true
        engineStatus = if (followUp) "جارٍ تجهيز الإجابة عن سؤالك..." else "جارٍ تحليل الصورة محلياً بحجم مصغّر لتقليل زمن المعالجة."
        error = ""
        worker.execute {
            try {
                val text = if (followUp) LocalEngineHolder.engine()?.askFollowUp(prompt)
                    ?: throw IllegalStateException("المحرك المحلي غير متاح")
                else LocalEngineHolder.engine()?.ask(path!!, prompt) ?: error("المحرك المحلي غير متاح")
                ui.post { answer = text; question = ""; busy = false; engineStatus = "اكتمل التحليل المحلي." }
            } catch (t: Throwable) {
                ui.post { busy = false; engineStatus = "تعذّر إكمال التحليل."; error = t.message ?: "حدث خطأ أثناء التحليل المحلي." }
            }
        }
    }

    fun searchRelatedImages() {
        val query = imageQuery.trim()
        if (query.isBlank()) { imageSaveStatus = "اكتب اسم الشيء أو المعلومة أولاً."; return }
        if (imageSearchBusy) return
        imageSearchBusy = true
        imageSaveStatus = ""
        relatedImages.clear()
        worker.execute {
            try {
                val found = RelatedImageService.search(query)
                ui.post {
                    relatedImages.clear()
                    relatedImages.addAll(found)
                    imageSearchBusy = false
                    imageSaveStatus = if (found.isEmpty()) "لم نعثر على صور مناسبة. جرّب عبارة بحث أخرى." else "عُثر على " + found.size + " صور. تحقق من ملاءمتها قبل استخدامها."
                }
            } catch (t: Throwable) {
                ui.post { imageSearchBusy = false; imageSaveStatus = t.message ?: "تعذّر البحث عن الصور." }
            }
        }
    }

    fun saveRelatedImage(item: RelatedImage) {
        worker.execute {
            try {
                val message = RelatedImageService.save(context, item)
                ui.post { imageSaveStatus = message }
            } catch (t: Throwable) {
                ui.post { imageSaveStatus = t.message ?: "تعذّر حفظ الصورة." }
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = CardBg, primary = Color(0xFFB78AFF))) {
        Scaffold(containerColor = Ink, bottomBar = {
            NavigationBar(containerColor = Color(0xFF171333)) {
                NavigationBarItem(selected = true, onClick = {}, icon = { Icon(Icons.Default.Home, null) }, label = { Text("الرئيسية") })
                NavigationBarItem(selected = false, onClick = { showSettings = true }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("الإعدادات") })
            }
        }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding)
                    .background(Brush.verticalGradient(listOf(Color(0xFF24104B), Ink, Color(0xFF0B1027))))
                    .verticalScroll(rememberScrollState()).padding(18.dp),
                horizontalAlignment = Alignment.End
            ) {
                Text("اكتشف وتعلّم", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("ذكاء اصطناعي محلي على هاتفك", color = Color(0xFFD6C8F6))
                Spacer(Modifier.height(18.dp))
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.End) {
                        Text("حالة الذكاء الاصطناعي", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(if (engineReady) "المحرك المحلي جاهز" else if (busy && !downloading) engineStatus else if (modelExists.value) engineStatus else "النموذج غير مثبت", color = Aqua)
                        if (busy && !downloading) { Spacer(Modifier.height(8.dp)); LinearProgressIndicator(modifier = Modifier.fillMaxWidth()); Text(engineStatus, color = Color.White, fontSize = 13.sp, textAlign = TextAlign.End) }
                        if (error.isNotBlank()) Text(error, color = Color(0xFFFFA0A0), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), textAlign = TextAlign.End)
                        if (!modelExists.value) {
                            Text("حجم النموذج نحو 3.66 GB. يلزم اتصال إنترنت ومساحة تخزين كافية للتنزيل الأول فقط.", color = Color.LightGray, textAlign = TextAlign.End)
                            OutlinedTextField(value = token, onValueChange = { token = it }, modifier = Modifier.fillMaxWidth(),
                                label = { Text("Hugging Face Access Token (عند طلبه)") },
                                placeholder = { Text("hf_...") }, singleLine = true)
                            Text("قبل التنزيل: سجّل الدخول إلى Hugging Face واقبل شروط ترخيص Gemma. يمكن إنشاء رمز قراءة من إعدادات حسابك.", color = Color(0xFFFFD58A), fontSize = 12.sp)
                            Button(onClick = { downloadModel() }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Violet)) {
                                Icon(Icons.Default.Download, null); Spacer(Modifier.width(8.dp)); Text("تنزيل نموذج الذكاء الاصطناعي")
                            }
                        } else if (!engineReady) {
                            Button(onClick = { initializeModel() }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Violet, disabledContainerColor = Color(0xFF49316F))) { Text(if (busy) "جارٍ تشغيل المحرك..." else "تشغيل المحرك المحلي", color = Color.White) }
                        } else {
                            Text("يمكنك الآن تحليل الصور دون إرسالها إلى أي خادم.", color = Aqua)
                        }
                        if (downloading) {
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                            Text(progressText, color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Card(shape = RoundedCornerShape(25.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
                    Box(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xFF4B1A94), Color(0xFF9B25BD), Color(0xFF37206D)))).padding(20.dp)) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                            Text("كل ما حولك يحمل حكاية", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text("التقط صورة، وسنساعدك على فهم ما تراه", color = Color(0xFFF1E7FF))
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = { gallery.launch("image/*") }, colors = ButtonDefaults.buttonColors(containerColor = Color.White)) {
                                    Icon(Icons.Default.PhotoLibrary, null, tint = Violet); Text("المعرض", color = Violet)
                                }
                                Button(onClick = { camera.launch(null) }, colors = ButtonDefaults.buttonColors(containerColor = Aqua)) {
                                    Icon(Icons.Default.CameraAlt, null, tint = Ink); Text("التقط صورة", color = Ink)
                                }
                            }
                        }
                    }
                }
                image?.let { selected ->
                    Spacer(Modifier.height(16.dp))
                    Image(bitmap = selected.asImageBitmap(), contentDescription = "الصورة المختارة",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 270.dp))
                    Button(onClick = { analyze(false) }, enabled = engineReady && !busy, modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Violet)) {
                        Icon(Icons.Default.AutoAwesome, null); Text("حلّل الصورة محلياً")
                    }
                }
                if (busy) { Spacer(Modifier.height(10.dp)); CircularProgressIndicator(color = Aqua) }
                if (error.isNotBlank()) Text(error, color = Color(0xFFFFA0A0), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), textAlign = TextAlign.End)
                if (answer.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.End) {
                            Text("نتيجة التحليل", color = Aqua, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                            Text(answer, color = Color.White, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End)
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(value = question, onValueChange = { question = it }, modifier = Modifier.fillMaxWidth(),
                                label = { Text("اسأل سؤالاً إضافياً عن الصورة") })
                            Button(onClick = { analyze(true) }, enabled = engineReady && !busy, modifier = Modifier.fillMaxWidth()) {
                                Text("إرسال السؤال")
                            }
                            Spacer(Modifier.height(18.dp))
                            Divider(color = Color(0xFF514477))
                            Spacer(Modifier.height(12.dp))
                            Text("صور توضيحية للمعلومة", color = Aqua, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text("ابحث في Wikimedia Commons عن صور مرتبطة بالموضوع. البحث يحتاج اتصال إنترنت.", color = Color.LightGray, fontSize = 12.sp, textAlign = TextAlign.End)
                            OutlinedTextField(value = imageQuery, onValueChange = { imageQuery = it }, modifier = Modifier.fillMaxWidth(), label = { Text("اسم الشيء أو المعلومة") }, placeholder = { Text("مثال: ناقلة نفط، نبات السدر، كاميرا...") }, singleLine = true)
                            Button(onClick = { searchRelatedImages() }, enabled = !imageSearchBusy, modifier = Modifier.fillMaxWidth()) { Text(if (imageSearchBusy) "جارٍ البحث..." else "اعرض صوراً للمعلومة") }
                            if (imageSearchBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            if (imageSaveStatus.isNotBlank()) Text(imageSaveStatus, color = Aqua, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                            relatedImages.forEach { item ->
                                Spacer(Modifier.height(10.dp))
                                Image(bitmap = item.bitmap.asImageBitmap(), contentDescription = item.title, modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp))
                                Text(item.title, color = Color.White, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                                TextButton(onClick = { saveRelatedImage(item) }, modifier = Modifier.align(Alignment.End)) { Text("حفظ الصورة في المعرض") }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
        if (showSettings) AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("الإعدادات") },
            text = { Text("يعمل التحليل عبر محرك LiteRT-LM على الجهاز. لا يوجد حقل لخادم خارجي ولا يتم رفع الصور.") },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("إغلاق") } }
        )
    }
}

private object LocalEngineHolder {
    @Volatile private var current: LocalVisionEngine? = null
    fun replace(value: LocalVisionEngine) { current?.close(); current = value }
    fun engine(): LocalVisionEngine? = current
}
