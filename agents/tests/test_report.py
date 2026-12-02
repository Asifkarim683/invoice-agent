from fastapi.testclient import TestClient

from app.core.llm_client import LlmUnavailableError, get_llm_client
from app.main import app
from app.schemas.report import LlmReportOutput


class _FakeReportClient:
    model_name = "fake-gemini"

    def __init__(self, fail: bool = False) -> None:
        self.fail = fail
        self.calls: list[dict] = []

    def generate_structured(self, *, system_instruction: str, user_prompt: str, response_schema):
        if self.fail:
            raise LlmUnavailableError("API unavailable")
        self.calls.append({"system": system_instruction, "prompt": user_prompt})
        return LlmReportOutput(
            narrative="December spend totaled USD 1,450.00 across 4 approved invoices, led by Software and Subscriptions."
        )


def test_report_requires_internal_key_and_returns_narrative(monkeypatch):
    monkeypatch.setenv("AGENT_INTERNAL_KEY", "test-internal-key")
    from app.core.config import get_settings
    get_settings.cache_clear()

    fake = _FakeReportClient()
    app.dependency_overrides[get_llm_client] = lambda: fake
    try:
        client = TestClient(app)
        payload = {
            "period": "2026-12",
            "currency": "USD",
            "total_spend": 1450.0,
            "approved_count": 3,
            "auto_approved_count": 1,
            "needs_review_count": 1,
            "rejected_count": 0,
            "previous_month_spend": 1200.0,
            "by_category": [
                {"category": "Software and Subscriptions", "amount": 1100.0, "invoice_count": 2},
                {"category": "Travel", "amount": 350.0, "invoice_count": 2},
            ],
            "top_vendors": [
                {"vendor": "Northwind Cloud Inc.", "amount": 1100.0, "invoice_count": 2},
            ],
        }

        unauth = client.post("/v1/report", json=payload)
        assert unauth.status_code == 401

        res = client.post(
            "/v1/report",
            json=payload,
            headers={"X-Internal-Key": "test-internal-key"},
        )
        assert res.status_code == 200
        body = res.json()
        assert "1,450.00" in body["narrative"]
        assert body["model"] == "fake-gemini"
        assert "<aggregated_metrics>" in fake.calls[0]["prompt"]
    finally:
        app.dependency_overrides.clear()
        get_settings.cache_clear()


def test_report_maps_llm_error_to_503(monkeypatch):
    monkeypatch.setenv("AGENT_INTERNAL_KEY", "test-internal-key")
    from app.core.config import get_settings
    get_settings.cache_clear()

    fake = _FakeReportClient(fail=True)
    app.dependency_overrides[get_llm_client] = lambda: fake
    try:
        client = TestClient(app)
        res = client.post(
            "/v1/report",
            json={
                "period": "2026-12",
                "currency": "USD",
                "total_spend": 100.0,
                "approved_count": 1,
                "auto_approved_count": 0,
                "needs_review_count": 0,
                "rejected_count": 0,
                "by_category": [],
                "top_vendors": [],
            },
            headers={"X-Internal-Key": "test-internal-key"},
        )
        assert res.status_code == 503
    finally:
        app.dependency_overrides.clear()
        get_settings.cache_clear()
