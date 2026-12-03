from fastapi.testclient import TestClient
from main import app

client = TestClient(app)

def test_health():
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json()["ok"] is True

def test_identify_requires_api_key(monkeypatch):
    monkeypatch.delenv("OPENAI_API_KEY", raising=False)
    response = client.post("/api/v1/identify", json={
        "image_base64": "a" * 120,
        "mime_type": "image/jpeg",
        "language": "ar",
        "question": ""
    })
    assert response.status_code == 503
