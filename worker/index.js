const JSON_HEADERS = {
  "content-type": "application/json; charset=utf-8",
  "cache-control": "no-store"
};

function json(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { ...JSON_HEADERS, ...extraHeaders }
  });
}

function corsHeaders(origin) {
  return {
    "access-control-allow-origin": "*",
    "access-control-allow-methods": "GET, POST, OPTIONS",
    "access-control-allow-headers": "Content-Type, Authorization",
    "access-control-max-age": "86400",
    "vary": "Origin"
  };
}

function extractOutputText(payload) {
  if (typeof payload.output_text === "string") return payload.output_text;
  const chunks = [];
  for (const item of payload.output || []) {
    for (const part of item.content || []) {
      if (part.type === "output_text" && typeof part.text === "string") chunks.push(part.text);
    }
  }
  return chunks.join("\n");
}

function parseModelJson(text) {
  const trimmed = String(text || "").trim();
  try {
    return JSON.parse(trimmed);
  } catch (_) {
    const start = trimmed.indexOf("{");
    const end = trimmed.lastIndexOf("}");
    if (start >= 0 && end > start) return JSON.parse(trimmed.slice(start, end + 1));
    throw new Error("تعذّر تفسير نتيجة التحليل.");
  }
}

export default {
  async fetch(request, env) {
    const cors = corsHeaders(request.headers.get("Origin"));
    const url = new URL(request.url);

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: cors });
    }

    if (request.method === "GET" && (url.pathname === "/" || url.pathname === "/health")) {
      return json({
        service: "Discover-Learn-AI",
        status: "online",
        ok: true,
        version: "1.0.0"
      }, 200, cors);
    }

    if (request.method !== "POST" || url.pathname !== "/api/v1/identify") {
      return json({ detail: "المسار غير موجود." }, 404, cors);
    }

    if (!env.GEMINI_API_KEY) {
      return json({ detail: "لم يتم إعداد GEMINI_API_KEY في أسرار Cloudflare." }, 503, cors);
    }

    let body;
    try {
      const rawBody = await request.text();
      if (rawBody.length > 12_500_000) {
        return json({ detail: "حجم الطلب أكبر من الحد المسموح." }, 413, cors);
      }
      body = JSON.parse(rawBody);
    } catch (_) {
      return json({ detail: "بيانات الطلب غير صالحة." }, 400, cors);
    }

    const imageBase64 = body.image_base64;
    const mimeType = body.mime_type || "image/jpeg";
    const question = typeof body.question === "string" ? body.question.slice(0, 1200) : "";

    if (typeof imageBase64 !== "string" || imageBase64.length < 100) {
      return json({ detail: "لم يتم إرسال صورة صالحة." }, 400, cors);
    }
    if (!["image/jpeg", "image/png", "image/webp"].includes(mimeType)) {
      return json({ detail: "نوع الصورة غير مدعوم." }, 400, cors);
    }

    let imageBytes;
    try {
      const binary = atob(imageBase64);
      if (binary.length > 8 * 1024 * 1024) {
        return json({ detail: "حجم الصورة أكبر من 8 ميغابايت." }, 413, cors);
      }
      imageBytes = binary.length;
    } catch (_) {
      return json({ detail: "ترميز الصورة غير صالح." }, 400, cors);
    }
    if (imageBytes === 0) {
      return json({ detail: "الصورة فارغة." }, 400, cors);
    }

    const prompt = [
      "حلّل الصورة لتحديد الشيء الرئيسي الظاهر فيها. أجب باللغة العربية الفصحى.",
      "لا تخترع هوية أو تفاصيل غير واضحة؛ إذا لم تكن متأكداً فقل ذلك بوضوح، واذكر البدائل المحتملة.",
      "لا تستنتج معلومات شخصية عن الأشخاص.",
      "أعد JSON صالحاً فقط بالمفاتيح: name, category, confidence, summary, description, facts, uses, caution.",
      "اجعل facts وuses مصفوفتين من النصوص. confidence وصف نوعي (مرتفع أو متوسط أو منخفض)، وليس نسبة مختلقة.",
      "اشرح المظهر والوظيفة والسياق المحتمل، وأضف تنبيهاً إذا كان الشيء قد يكون خطراً.",
      "إذا طرح المستخدم سؤالاً إضافياً فأجب عنه داخل الوصف.",
      "سؤال المستخدم الإضافي: " + (question || "لا يوجد")
    ].join("\n");

    try {
      const model = env.GEMINI_MODEL || "gemini-2.5-flash";
      const upstream = await fetch("https://generativelanguage.googleapis.com/v1beta/models/" + encodeURIComponent(model) + ":generateContent?key=" + encodeURIComponent(env.GEMINI_API_KEY), {
        method: "POST",
        headers: {
          "content-type": "application/json"
        },
        body: JSON.stringify({
          contents: [{
            role: "user",
            parts: [
              { text: "أنت مساعد علمي دقيق للتعرّف البصري والتعليم. لا تدّع يقيناً غير متوفر. أعد كائن JSON فقط.\\n" + prompt },
              { inline_data: { mime_type: mimeType, data: imageBase64 } }
            ]
          }],
          generationConfig: { maxOutputTokens: 1300, responseMimeType: "application/json" }
        }),
        signal: AbortSignal.timeout(75000)
      });

      const upstreamText = await upstream.text();
      let payload;
      try { payload = JSON.parse(upstreamText); }
      catch (_) { throw new Error("استجابة غير مفهومة من مزود الذكاء الاصطناعي."); }

      if (!upstream.ok) {
        const message = payload?.error?.message || "تعذّر تحليل الصورة.";
        const status = upstream.status === 429 ? 429 : 502;
        return json({ detail: message.slice(0, 500) }, status, cors);
      }

      const responseText = (payload?.candidates?.[0]?.content?.parts || []).map(part => part.text || "").join("\\n");
      const data = parseModelJson(responseText);
      const result = {
        name: String(data.name || "غير محدد"),
        category: String(data.category || "عام"),
        confidence: String(data.confidence || "غير محدد"),
        summary: String(data.summary || ""),
        description: String(data.description || ""),
        facts: Array.isArray(data.facts) ? data.facts.slice(0, 10).map(String) : [],
        uses: Array.isArray(data.uses) ? data.uses.slice(0, 10).map(String) : [],
        caution: String(data.caution || "")
      };
      return json(result, 200, cors);
    } catch (error) {
      const message = error?.name === "TimeoutError"
        ? "انتهت مهلة تحليل الصورة. حاول مرة أخرى."
        : (error?.message || "حدث خطأ أثناء تحليل الصورة.");
      return json({ detail: message.slice(0, 500) }, 502, cors);
    }
  }
};
