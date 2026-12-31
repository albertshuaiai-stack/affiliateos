from __future__ import annotations

import asyncio
import json
import time
from typing import Any, Callable

from fastapi.testclient import TestClient

from app.clients.openai_client import ModelOutcome, ModelUsageSummary
from app.core.config import Settings
from app.main import create_app
from app.orchestration.callback import RecordingCallbackSink
from app.schemas.runs import RunStartRequest

from conftest import make_settings, signed_headers

RUN_PAYLOAD: dict[str, Any] = {
    "runId": "run-1",
    "taskId": "task-1",
    "workspaceId": "ws-1",
    "agentVersionId": "av-1",
    "input": {"brief": "hello"},
    "model": "gpt-test",
    "tools": [{"code": "analytics.get_overview", "operationClass": "READ"}],
    "timeoutSeconds": 600,
}

TERMINAL = {"SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT"}


class SlowGateway:
    def __init__(self) -> None:
        self.started = asyncio.Event()
        self.release = asyncio.Event()

    async def complete(self, request: RunStartRequest, *, observations: list[Any] | None = None) -> ModelOutcome:
        self.started.set()
        await self.release.wait()
        return ModelOutcome(
            output={"slow": True},
            usage=[ModelUsageSummary(provider="mock", model=request.model, prompt_tokens=1, completion_tokens=1, total_tokens=2)],
        )


def _start(client: TestClient, payload: dict[str, Any] | None = None, **header_kwargs: Any):
    body_payload = payload or RUN_PAYLOAD
    body = json.dumps(body_payload).encode()
    headers = signed_headers(
        "POST",
        "/internal/v1/runs",
        body,
        idempotency_key=body_payload["runId"],
        **header_kwargs,
    )
    return client.post("/internal/v1/runs", content=body, headers=headers)


def _get(client: TestClient, run_id: str):
    path = f"/internal/v1/runs/{run_id}"
    return client.get(path, headers=signed_headers("GET", path, b""))


def _control(client: TestClient, run_id: str, action: str):
    path = f"/internal/v1/runs/{run_id}/{action}"
    return client.post(path, content=b"{}", headers=signed_headers("POST", path, b"{}"))


def _wait_until(condition: Callable[[], bool], timeout: float = 3.0) -> None:
    deadline = time.time() + timeout
    while time.time() < deadline:
        if condition():
            return
        time.sleep(0.01)
    raise AssertionError("condition not met in time")


def _wait_terminal(client: TestClient, run_id: str, timeout: float = 3.0) -> dict[str, Any]:
    deadline = time.time() + timeout
    last: dict[str, Any] = {}
    while time.time() < deadline:
        response = _get(client, run_id)
        assert response.status_code == 200
        last = response.json()
        if last["status"] in TERMINAL:
            return last
        time.sleep(0.01)
    raise AssertionError(f"run did not finish: {last}")


def test_start_run_succeeds_and_emits_callback(client: TestClient, callback_sink: RecordingCallbackSink) -> None:
    response = _start(client)
    assert response.status_code == 202
    assert response.headers["cache-control"] == "no-store"
    assert response.json()["runId"] == "run-1"

    view = _wait_terminal(client, "run-1")
    assert view["status"] == "SUCCEEDED"
    assert view["result"]["mock"] is True
    assert view["steps"][0]["stepType"] == "MODEL_CALL"
    assert view["steps"][0]["status"] == "SUCCEEDED"
    assert view["usage"][0]["provider"] == "mock"
    assert view["usage"][0]["totalTokens"] == 0

    assert len(callback_sink.sent) == 1
    run_id, payload = callback_sink.sent[0]
    assert run_id == "run-1"
    assert payload.status == "SUCCEEDED"
    assert payload.result == {"mock": True}
    assert payload.usage[0].provider == "mock"


def test_start_requires_idempotency_key(client: TestClient) -> None:
    body = json.dumps(RUN_PAYLOAD).encode()
    headers = signed_headers("POST", "/internal/v1/runs", body)
    response = client.post("/internal/v1/runs", content=body, headers=headers)
    assert response.status_code == 400
    assert response.json()["code"] == "VALIDATION_FAILED"


def test_missing_signature_is_401(client: TestClient) -> None:
    body = json.dumps(RUN_PAYLOAD).encode()
    response = client.post("/internal/v1/runs", content=body, headers={"Content-Type": "application/json"})
    assert response.status_code == 401
    assert response.json()["code"] == "MISSING_SIGNATURE"
    assert response.headers["cache-control"] == "no-store"


def test_bad_signature_is_401(client: TestClient) -> None:
    body = json.dumps(RUN_PAYLOAD).encode()
    headers = signed_headers(
        "POST", "/internal/v1/runs", body, idempotency_key="run-1", secret="wrong-secret-0123456789"
    )
    response = client.post("/internal/v1/runs", content=body, headers=headers)
    assert response.status_code == 401
    assert response.json()["code"] == "BAD_SIGNATURE"


def test_stale_timestamp_is_401(client: TestClient) -> None:
    body = json.dumps(RUN_PAYLOAD).encode()
    headers = signed_headers(
        "POST",
        "/internal/v1/runs",
        body,
        idempotency_key="run-1",
        timestamp=int(time.time()) - 1000,
    )
    response = client.post("/internal/v1/runs", content=body, headers=headers)
    assert response.status_code == 401
    assert response.json()["code"] == "STALE_TIMESTAMP"


def test_nonce_replay_is_401(client: TestClient) -> None:
    nonce = "fedcba9876543210fedcba9876543210"
    first_body = json.dumps(RUN_PAYLOAD).encode()
    first = client.post(
        "/internal/v1/runs",
        content=first_body,
        headers=signed_headers(
            "POST", "/internal/v1/runs", first_body, idempotency_key="run-1", nonce=nonce
        ),
    )
    assert first.status_code == 202

    second_payload = dict(RUN_PAYLOAD, runId="run-2")
    second_body = json.dumps(second_payload).encode()
    second = client.post(
        "/internal/v1/runs",
        content=second_body,
        headers=signed_headers(
            "POST", "/internal/v1/runs", second_body, idempotency_key="run-2", nonce=nonce
        ),
    )
    assert second.status_code == 401
    assert second.json()["code"] == "NONCE_REPLAY"


def test_duplicate_start_is_idempotent(client: TestClient, callback_sink: RecordingCallbackSink) -> None:
    assert _start(client).status_code == 202
    assert _start(client).status_code == 202
    view = _wait_terminal(client, "run-1")
    assert view["status"] == "SUCCEEDED"
    time.sleep(0.05)
    assert len(callback_sink.sent) == 1


def test_unknown_run_is_404(client: TestClient) -> None:
    response = _get(client, "missing-run")
    assert response.status_code == 404
    assert response.json()["code"] == "RUN_NOT_FOUND"


def test_high_risk_tool_spec_is_rejected_at_run_boundary(client: TestClient) -> None:
    payload = dict(
        RUN_PAYLOAD,
        runId="run-high",
        tools=[{"code": "campaign.update_budget", "operationClass": "HIGH_RISK_WRITE"}],
    )
    response = _start(client, payload)
    assert response.status_code == 400
    assert response.json()["code"] == "VALIDATION_FAILED"
    assert "HIGH_RISK_WRITE" not in response.text


def test_unknown_payload_field_rejected(client: TestClient) -> None:
    payload = dict(RUN_PAYLOAD, runId="run-unknown", approvalStatus="APPROVED")
    response = _start(client, payload)
    assert response.status_code == 400
    assert response.json()["code"] == "VALIDATION_FAILED"


def test_control_after_terminal_is_409(client: TestClient) -> None:
    _start(client)
    _wait_terminal(client, "run-1")
    for action in ("pause", "resume", "cancel"):
        response = _control(client, "run-1", action)
        assert response.status_code == 409
        assert response.json()["code"] == "INVALID_RUN_STATE"


def _slow_client(settings: Settings):
    gateway = SlowGateway()
    sink = RecordingCallbackSink()
    app = create_app(settings, model_gateway=gateway, callback_sink=sink)
    return gateway, sink, app


def test_cancel_interrupts_inflight_model_call(settings: Settings) -> None:
    gateway, sink, app = _slow_client(settings)
    with TestClient(app) as client:
        assert _start(client).status_code == 202
        _wait_until(gateway.started.is_set)
        response = _control(client, "run-1", "cancel")
        assert response.status_code == 200
        assert response.json()["cancelRequested"] is True
        view = _wait_terminal(client, "run-1")
        assert view["status"] == "CANCELLED"
        assert view["errorCode"] is None
        assert sink.sent[-1][1].status == "CANCELLED"


def test_java_dispatch_payload_shape_is_accepted(client: TestClient, callback_sink: RecordingCallbackSink) -> None:
    """Concatenation test with the Java 4.8.3 worker payload (camelCase, promptText, tools, limits)."""
    payload = {
        "runId": "run-java-shape",
        "taskId": "task-1",
        "workspaceId": "ws-1",
        "agentVersionId": "av-1",
        "input": {"brief": "java"},
        "context": {"campaignId": "c1"},
        "promptText": "Summarize java",
        "model": "gpt-test",
        "modelParams": {"temperature": 0},
        "tools": [{"code": "analytics.get_overview", "operationClass": "READ"}],
        "timeoutSeconds": 300,
        "maxTokens": 1000,
        "maxCost": 0.5,
    }
    response = _start(client, payload)
    assert response.status_code == 202
    view = _wait_terminal(client, "run-java-shape")
    assert view["status"] == "SUCCEEDED"
    assert callback_sink.sent[-1][0] == "run-java-shape"


def test_pause_is_a_safe_point_before_completion(settings: Settings) -> None:
    gateway, sink, app = _slow_client(settings)
    with TestClient(app) as client:
        assert _start(client).status_code == 202
        _wait_until(gateway.started.is_set)
        assert _control(client, "run-1", "pause").status_code == 200
        gateway.release.set()
        # The model call finished, but the run must not complete while paused.
        time.sleep(0.1)
        assert _get(client, "run-1").json()["status"] == "RUNNING"
        assert _get(client, "run-1").json()["paused"] is True
        assert sink.sent == []
        assert _control(client, "run-1", "resume").status_code == 200
        view = _wait_terminal(client, "run-1")
        assert view["status"] == "SUCCEEDED"
        assert view["paused"] is False
        assert len(sink.sent) == 1
