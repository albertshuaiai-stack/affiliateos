from __future__ import annotations

from fastapi.testclient import TestClient

from app.clients.openai_client import MockModelGateway
from app.main import create_app
from app.orchestration.callback import RecordingCallbackSink

from conftest import make_settings


def test_healthz_and_alias(client: TestClient) -> None:
    response = client.get("/healthz")
    assert response.status_code == 200
    assert response.json() == {"status": "ok", "service": "affiliateos-agent"}
    assert response.headers["cache-control"] == "no-store"

    alias = client.get("/health")
    assert alias.status_code == 200
    assert alias.json() == response.json()


def test_readyz_ready_for_mock(client: TestClient) -> None:
    response = client.get("/readyz")
    assert response.status_code == 200
    body = response.json()
    assert body == {"status": "ready", "llmProvider": "mock"}


def test_readyz_not_ready_when_openai_provider_is_not_wired() -> None:
    settings = make_settings(
        LLM_PROVIDER="openai",
        OPENAI_API_KEY="test-only-placeholder",
        OPENAI_MODEL="test-model",
    )
    app = create_app(settings, model_gateway=MockModelGateway(), callback_sink=RecordingCallbackSink())
    with TestClient(app) as test_client:
        response = test_client.get("/readyz")
    assert response.status_code == 503
    body = response.json()
    assert body["status"] == "not_ready"
    assert "llm_provider_not_wired" in body["problems"]
    assert "test-only-placeholder" not in response.text
