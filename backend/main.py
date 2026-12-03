import base64
import binascii
import json
import os
from typing import Literal

from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from openai import OpenAI
from pydantic import BaseModel, Field

app = FastAPI(title="Discover Learn AI API", version="1.0.0")
app.add_middleware(
    CORSMiddleware,
    allow_origins=os.getenv("CORS_ORIGINS", "*").split(","),
    allow_credentials=False,
    allow_methods=["GET", "POST"],
    allow_headers=["Content-Type", "Authorization"],
)

class IdentifyRequest(BaseModel):
    image_base64: str = Field(min_length=100, max_length=12_000_000)
    mime_type: Literal["image/jpeg", "image/png", "image/webp"] = "image/jpeg"
    language: str = Field(default="ar", max_length=12)
    question: str = Field(default="", max_length=1200)

class IdentifyResponse(BaseModel):
    name: str
    category: str
    confidence: str
    summary: str
    description: str
    facts: list[str]
    uses: list[str]
    caution: str

@app.get("/")
def root():
    return {"service": "Discover-Learn-AI", "status": "online", "docs": "/docs"}

@app.get("/health")
def health():
    return {"ok": True}

@app.post("/api/v1/identify", response_model=IdentifyResponse)
def identify(request: IdentifyRequest):
    api_key = os.getenv("OPENAI_API_KEY")
    if not api_key:
        raise HTTPException(status_code=503, detail="لم يتم إعداد مفتاح الذكاء الاصطناعي على الخادم بعد.")
    try:
        raw = base64.b64decode(request.image_base64, validate=True)
    except (binascii.Error, ValueError):
        raise HTTPException(status_code=400, detail="بيانات الصورة غير صالحة.")
    if len(raw) > 8 * 1024 * 1024:
        raise HTTPException(status_code=413, detail="حجم الصورة أكبر من 8 ميغابايت.")

    prompt = (
        "حلّل الصورة لتحديد الشيء الرئيسي الظاهر فيها. أجب باللغة العربية الفصحى. "
        "لا تخترع هوية أو تفاصيل غير واضحة؛ إذا لم تكن متأكداً فقل ذلك بوضوح، "
        "واذكر البدائل المحتملة في الوصف. لا تستنتج معلومات شخصية عن الأشخاص. "
        "أعد JSON صالحاً فقط بالمفاتيح: name, category, confidence, summary, "
        "description, facts, uses, caution. اجعل facts وuses مصفوفتين من النصوص. "
        "confidence وصف نوعي مثل مرتفع أو متوسط أو منخفض، وليس نسبة مختلقة. "
        "اشرح المظهر والوظيفة والسياق المحتمل، وأضف تنبيهاً إذا كان الشيء قد يكون خطراً. "
        "إذا طرح المستخدم سؤالاً إضافياً فأجب عنه داخل الوصف. "
        f"سؤال المستخدم الإضافي: {request.question or 'لا يوجد'}"
    )
    try:
        client = OpenAI(api_key=api_key, timeout=75.0, max_retries=1)
        response = client.responses.create(
            model=os.getenv("OPENAI_MODEL", "gpt-4.1-mini"),
            instructions="أنت مساعد علمي دقيق للتعرّف البصري والتعليم. لا تدّع يقيناً غير متوفر.",
            input=[{
                "role": "user",
                "content": [
                    {"type": "input_text", "text": prompt},
                    {
                        "type": "input_image",
                        "image_url": f"data:{request.mime_type};base64,{request.image_base64}",
                        "detail": "high",
                    },
                ],
            }],
            max_output_tokens=1300,
        )
        data = json.loads(response.output_text.strip())
        return IdentifyResponse(
            name=str(data.get("name", "غير محدد")),
            category=str(data.get("category", "عام")),
            confidence=str(data.get("confidence", "غير محدد")),
            summary=str(data.get("summary", "")),
            description=str(data.get("description", "")),
            facts=[str(x) for x in data.get("facts", [])][:10],
            uses=[str(x) for x in data.get("uses", [])][:10],
            caution=str(data.get("caution", "")),
        )
    except json.JSONDecodeError:
        raise HTTPException(status_code=502, detail="تعذّر تفسير استجابة محرك الذكاء الاصطناعي. حاول بصورة أوضح.")
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"فشل تحليل الصورة: {type(exc).__name__}")
