from __future__ import annotations

import secrets
import sys
import time
from pathlib import Path
from typing import Any

import pytest
from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.clients.openai_client import MockModelGateway  # noqa: E402
from app.core.config import Settings  # noqa: E402
from app.core.signing import (  # noqa: E402
    HEADER_IDEMPOTENCY,
    HEADER_NONCE,
    HEADER_SERVICE,
    HEADER_SIGNATURE,
    HEADER_TIMESTAMP,
    compute_signature,
)
from app.main import create_app  # noqa: E402
from app.orchestration.callback import RecordingCallbackSink  # noqa: E402

SERVICE_ID = "affiliateos-java"
SECRET = "test-secret-value-0123456789"

BASE_ENV = {
    "AO_SERVICE_ID": "affiliateos-agent-test",
    "AO_JAVA_SERVICE_ID": SERVICE_ID,
    "AO_HMAC_SECRET": SECRET,
    "LLM_PROVIDER": "mock",
    "AGENT_BASE": "http://127.0.0.1:8081",
    "AO_INTERNAL_BASE": "http://127.0.0.1:8080",
}


def make_settings(**overrides: str) -> Settings:
    env = dict(BASE_ENV)
    env.update(overrides)
    return Settings.from_env(env)


def signed_headers(
    method: str,
    path: str,
    body: bytes,
    *,
    service_id: str = SERVICE_ID,
    secret: str = SECRET,
    timestamp: int | None = None,
    nonce: str | None = None,
    idempotency_key: str | None = None,
) -> dict[str, str]:
    ts = str(int(time.time()) if timestamp is None else timestamp)
    nonce_value = nonce or secrets.token_hex(16)
    signature = compute_signature(
        secret,
        service_id=service_id,
        timestamp=ts,
        nonce=nonce_value,
        method=method,
        path=path,
        body=body,
    )
    headers = {
        "Content-Type": "application/json",
        HEADER_SERVICE: service_id,
        HEADER_TIMESTAMP: ts,
        HEADER_NONCE: nonce_value,
        HEADER_SIGNATURE: signature,
    }
    if idempotency_key:
        headers[HEADER_IDEMPOTENCY] = idempotency_key
    return headers


@pytest.fixture
def settings() -> Settings:
    return make_settings()


@pytest.fixture
def callback_sink() -> RecordingCallbackSink:
    return RecordingCallbackSink()


@pytest.fixture
def client(settings: Settings, callback_sink: RecordingCallbackSink):
    app = create_app(settings, model_gateway=MockModelGateway(), callback_sink=callback_sink)
    with TestClient(app) as test_client:
        yield test_client


@pytest.fixture
def app_factory(settings: Settings):
    def _factory(model_gateway: Any = None, sink: Any = None, settings_override: Settings | None = None):
        return create_app(
            settings_override or settings,
            model_gateway=model_gateway or MockModelGateway(),
            callback_sink=sink or RecordingCallbackSink(),
        )

    return _factory
