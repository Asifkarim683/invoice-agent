from __future__ import annotations

import json
from types import SimpleNamespace

from fastapi.testclient import TestClient
import pytest

from app.core.config import Settings, get_settings
from app.core.llm_client import GeminiClient, get_llm_client
from app.main import app


class _FakeModels:
    def __init__(self, outcomes: list[str]) -> None:
        self._outcomes = list(outcomes)
        self.calls: list[dict] = []

    def generate_content(self, *, model: str, contents: list, config) -> object:
        self.calls.append({"model": model, "contents": contents, "config": config})
        return SimpleNamespace(text=self._outcomes.pop(0))


def _fake_client(outcomes: list[str]) -> tuple[GeminiClient, _FakeModels]:
    models = _FakeModels(outcomes)
    settings = Settings(
        agent_internal_key="secret-123",
        gemini_api_key="test-key",
        gemini_model="gemini-3.5-flash-lite",
    )
    client = GeminiClient(
        settings=settings,
        client_factory=lambda _k, _t: SimpleNamespace(models=models),
        sleep_fn=lambda _s: None,
    )
    return client, models


@pytest.fixture(autouse=True)
def _clear_overrides():
    yield
    app.dependency_overrides.clear()


def test_categorize_requires_internal_key_and_uses_correction_examples() -> None:
    payload = json.dumps({
        "items": [
            {"line_no": 1, "category_name": "Software and Subscriptions", "confidence": 0.94},
            {"line_no": 2, "category_name": "Invented Category", "confidence": 0.99},
        ]
    })
    fake_llm, models = _fake_client([payload])
    app.dependency_overrides[get_settings] = lambda: Settings(agent_internal_key="secret-123")
    app.dependency_overrides[get_llm_client] = lambda: fake_llm
    client = TestClient(app)

    req_body = {
        "vendor_name": "Northwind Cloud",
        "line_items": [
            {"line_no": 1, "description": "Cloud Hosting Plan", "line_total": 100.0},
            {"line_no": 2, "description": "Misc Item", "line_total": 20.0},
        ],
        "categories": [
            {"name": "Software and Subscriptions", "description": "Cloud and SaaS"},
            {"name": "Other", "description": "Fallback"},
        ],
        "recent_corrections": [
            {"vendor_name": "Northwind", "description": "Cloud Server", "category_name": "Software and Subscriptions"}
        ],
    }

    unauth = client.post("/v1/categorize", json=req_body)
    assert unauth.status_code == 401

    res = client.post("/v1/categorize", headers={"X-Internal-Key": "secret-123"}, json=req_body)
    assert res.status_code == 200
    body = res.json()
    assert body["items"][0]["category_name"] == "Software and Subscriptions"
    assert body["items"][0]["confidence"] == 0.94
    # Unknown category from LLM falls back safely to 'Other' with low confidence
    assert body["items"][1]["category_name"] == "Other"
    assert body["items"][1]["confidence"] == 0.5
    assert "Cloud Server" in models.calls[0]["contents"][0]


def test_validate_returns_semantic_findings() -> None:
    payload = json.dumps({
        "findings": [
            {
                "rule_code": "LLM_CONSISTENCY",
                "severity": "WARNING",
                "passed": False,
                "message": "Due date precedes invoice date.",
            }
        ]
    })
    fake_llm, _ = _fake_client([payload])
    app.dependency_overrides[get_settings] = lambda: Settings(agent_internal_key="secret-123")
    app.dependency_overrides[get_llm_client] = lambda: fake_llm
    client = TestClient(app)

    res = client.post(
        "/v1/validate",
        headers={"X-Internal-Key": "secret-123"},
        json={
            "vendor_name": "Northwind",
            "invoice_number": "INV-1",
            "invoice_date": "2026-03-10",
            "due_date": "2026-03-01",
            "currency": "USD",
            "subtotal": 100.0,
            "tax_amount": 0.0,
            "total_amount": 100.0,
            "line_items": [],
            "vendor_history": {"invoice_count": 2, "mean_total": 95.0, "currencies": ["USD"]},
        },
    )
    assert res.status_code == 200
    body = res.json()
    assert body["findings"][0]["rule_code"] == "LLM_CONSISTENCY"
    assert body["findings"][0]["severity"] == "WARNING"
    assert body["findings"][0]["passed"] is False
