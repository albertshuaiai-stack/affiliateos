from __future__ import annotations

import json

import httpx

from app.clients.affiliateos_client import AffiliateOSClient
from app.core.signing import (
    HEADER_NONCE,
    HEADER_SERVICE,
    HEADER_SIGNATURE,
    HEADER_TIMESTAMP,
    compute_signature,
)
from app.schemas.runs import CallbackPayload

SERVICE = "affiliateos-agent-test"
SECRET = "client-test-secret-0123456789"


def _client_with_recorder() -> tuple[AffiliateOSClient, list[httpx.Request]]:
    requests: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        requests.append(request)
        return httpx.Response(200, json={"ok": True})

    client = AffiliateOSClient(
        base_url="http://java.test",
        service_id=SERVICE,
        hmac_secret=SECRET,
        http_client=httpx.Client(transport=httpx.MockTransport(handler)),
    )
    return client, requests


def _expected_signature(request: httpx.Request) -> str:
    return compute_signature(
        SECRET,
        service_id=request.headers[HEADER_SERVICE],
        timestamp=request.headers[HEADER_TIMESTAMP],
        nonce=request.headers[HEADER_NONCE],
        method=request.method,
        path=request.url.path,
        body=request.content,
    )


def test_callback_is_signed_and_carries_idempotency_key() -> None:
    client, requests = _client_with_recorder()
    payload = CallbackPayload(status="SUCCEEDED", result={"x": 1}, error_code=None)
    response = client.send_callback("run-1", payload, idempotency_key="run-1:callback:1")
    assert response.status_code == 200
    assert len(requests) == 1

    request = requests[0]
    assert request.method == "POST"
    assert request.url.path == "/internal/v1/agent-runs/run-1/callback"
    assert request.headers[HEADER_SERVICE] == SERVICE
    assert request.headers["idempotency-key"] == "run-1:callback:1"
    assert request.headers[HEADER_SIGNATURE] == _expected_signature(request)

    body = json.loads(request.content)
    assert body == {"status": "SUCCEEDED", "result": {"x": 1}, "usage": [], "steps": [], "proposals": []}


def test_tool_call_uses_call_id_as_idempotency_key() -> None:
    client, requests = _client_with_recorder()
    client.call_tool(
        "run-1",
        call_id="call-1",
        tool_code="analytics.get_overview",
        arguments={"range": "7d"},
    )
    request = requests[0]
    assert request.url.path == "/internal/v1/agent-runs/run-1/tool-calls"
    assert request.headers["idempotency-key"] == "call-1"
    assert json.loads(request.content) == {
        "arguments": {"range": "7d"},
        "callId": "call-1",
        "toolCode": "analytics.get_overview",
    }
    assert request.headers[HEADER_SIGNATURE] == _expected_signature(request)


def test_runtime_spec_and_tool_status_are_signed_gets() -> None:
    client, requests = _client_with_recorder()
    client.get_runtime_spec("av-1")
    client.get_tool_call("run-1", "call-1")

    spec, tool_status = requests
    assert spec.method == "GET"
    assert spec.url.path == "/internal/v1/agents/av-1/runtime-spec"
    assert spec.content == b""
    assert spec.headers[HEADER_SIGNATURE] == _expected_signature(spec)

    assert tool_status.method == "GET"
    assert tool_status.url.path == "/internal/v1/agent-runs/run-1/tool-calls/call-1"
    assert tool_status.headers[HEADER_SIGNATURE] == _expected_signature(tool_status)
