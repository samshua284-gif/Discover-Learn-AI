# اكتشف وتعلّم AI — Discover-Learn-AI

تطبيق Android عربي يتيح تصوير الأشياء أو اختيار صورها من المعرض، ثم تحليلها بصرياً وشرحها بالعربية بواسطة الذكاء الاصطناعي.

## الوظائف
- تطبيق Android أصلي باستخدام Kotlin وJetpack Compose.
- التقاط صورة بالكاميرا أو اختيار صورة من المعرض.
- تحليل الصورة وإظهار الاسم والتصنيف ومستوى الثقة والشرح والحقائق والاستخدامات والتنبيهات.
- طرح سؤال إضافي عن الصورة نفسها.
- سجل محلي لآخر 30 اكتشافاً.
- خادم Cloudflare Worker يتصل بـ OpenAI Responses API. مفتاح OpenAI يبقى في Cloudflare Secret ولا يوضع داخل APK أو GitHub.
- GitHub Actions لبناء APK وتشغيل اختبارات خادم FastAPI المرجعي.

## النشر المجاني على Cloudflare Workers

المشروع يحتوي الآن على Worker جاهز في `worker/index.js` وملف إعداد `wrangler.toml`.

1. في Cloudflare افتح Workers & Pages ثم أنشئ Worker من Git repository واربط المستودع `samshua284-gif/Discover-Learn-AI`.
2. اجعل Production branch هو `main`، وRoot directory هو جذر المستودع `/`.
3. اترك Build command فارغاً، واجعل Deploy command:
   `npx wrangler deploy`
4. أكمل الربط والنشر. يجب أن يقرأ Wrangler ملف `wrangler.toml` تلقائياً.
5. افتح Worker بعد إنشائه ثم Settings ثم Variables and Secrets.
6. أضف متغيراً من النوع Secret بالاسم الدقيق `OPENAI_API_KEY`، والصق مفتاح OpenAI، ثم احفظ واضغط Deploy إذا ظهر زر النشر.
7. لا تضع المفتاح في GitHub أو داخل التطبيق أو في ملف wrangler.toml.
8. انسخ عنوان Worker الذي ينتهي عادةً بـ `.workers.dev`.
9. افتح تطبيق Android، ثم الإعدادات، والصق عنوان Worker واحفظه. لا تضف مسار `/api/v1/identify` إلى العنوان؛ التطبيق يضيفه تلقائياً.

### اختبار الخادم
افتح عنوان Worker في المتصفح أو أضف `/health`. يجب أن تظهر استجابة JSON تحتوي `"ok":true`.

## بناء APK
1. افتح تبويب Actions في GitHub.
2. اختر workflow باسم Android APK ثم Run workflow، أو انتظر تشغيله بعد أي تحديث على main.
3. افتح آخر تشغيل ناجح.
4. نزّل Artifact باسم `Discover-Learn-AI-debug-apk`.
5. فك ضغط ZIP وثبّت ملف APK على هاتف Android.

## الخادم المرجعي المحلي (اختياري)
يوجد خادم FastAPI في مجلد `backend` للاختبار المحلي أو الاستضافة على خدمة تدعم Python:
```bash
cd backend
pip install -r requirements.txt
export OPENAI_API_KEY=YOUR_SECRET_KEY
uvicorn main:app --host 0.0.0.0 --port 8000
```
اختبر المسار `/health`.

## تنبيهات
- تحليل الصور يحتاج اتصال إنترنت، ونشر Worker، ومفتاح OpenAI صالحاً مع فوترة API مفعّلة. اشتراك ChatGPT لا يتضمن تلقائياً رصيد API.
- خطة Cloudflare المجانية لها حدود استخدام قابلة للتغيير؛ راجع لوحة حسابك.
- لا تشارك مفتاح OpenAI مع أي شخص، وإذا ظهر في لقطة شاشة أو محادثة عامة فألغِه وأنشئ مفتاحاً جديداً.
- نتائج الرؤية احتمالية وقد تخطئ؛ لا تعتمد عليها وحدها لتحديد النباتات أو الفطريات أو المواد أو الكائنات الخطرة.
- لا يحتوي التطبيق على تعرّف Offline؛ التحليل الفعلي يتم عبر الإنترنت.
- نسخة APK التي ينشئها Workflow هي Debug للاختبار. إصدار توزيع موقّع يتطلب إعداد مفتاح توقيع خاص وحفظه كسِرّ في GitHub Actions.
