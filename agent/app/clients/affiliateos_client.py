"""Outbound client for the Java internal API (HMAC signed, idempotent).

The Agent Service only reaches Java through these endpoints:
  POST /internal/v1/agent-runs/{runId}/callback
  POST /internal/v1/agent-runs/{runId}/tool-calls
  GET  /internal/v1/agent-runs/{runId}/tool-calls/{callId}
  GET  /internal/v1/agents/{agentVersionId}/runtime-spec

It never calls domain write APIs and never touches a database.
"""

from __future__ import annotations

import secrets
import time
from typing import Any, Callable

import httpx

from ..core.signing import (
    HEADER_IDEMPOTENCY,
    HEADER_NONCE,
    HEADER_SERVICE,
    HEADER_SIGNATURE,
    HEADER_TIMESTAMP,
    compute_signature,
)
from ..schemas.runs import CallbackPayload


def _default_nonce() -> str:
    return secrets.token_hex(16)


class AffiliateOSClient:
    def __init__(
        self,
        *,
        base_url: str,
        service_id: str,
        hmac_secret: str,
        timeout_seconds: float = 30.0,
        connect_timeout_seconds: float = 5.0,
        http_client: httpx.Client | None = None,
        clock: Callable[[], float] = time.time,
        nonce_factory: Callable[[], str] = _default_nonce,
    ) -> None:
        self._base_url = base_url.rstrip("/")
        self._service_id = service_id
        self._hmac_secret = hmac_secret
        self._clock = clock
        self._nonce_factory = nonce_factory
        self._client = http_client or httpx.Client(
            timeout=httpx.Timeout(timeout_seconds, connect=connect_timeout_seconds)
        )

    def close(self) -> None:
        self._client.close()

    def _signed_headers(
        self,
        *,
        method: str,
        path: str,
        body: bytes,
        idempotency_key: str | None = None,
    ) -> dict[str, str]:
        timestamp = str(int(self._clock()))
        nonce = self._nonce_factory()
        signature = compute_signature(
            self._hmac_secret,
            service_id=self._service_id,
            timestamp=timestamp,
            nonce=nonce,
            method=method,
            path=path,
            body=body,
        )
        headers = {
            "Content-Type": "application/json",
            HEADER_SERVICE: self._service_id,
            HEADER_TIMESTAMP: timestamp,
            HEADER_NONCE: nonce,
            HEADER_SIGNATURE: signature,
        }
        if idempotency_key:
            headers[HEADER_IDEMPOTENCY] = idempotency_key
        return headers

    def _request(
        self,
        method: str,
        path: str,
        *,
        body: bytes = b"",
        idempotency_key: str | None = None,
    ) -> httpx.Response:
        headers = self._signed_headers(method=method, path=path, body=body, idempotency_key=idempotency_key)
        return self._client.request(method, self._base_url + path, content=body, headers=headers)

    def send_callback(
        self,
        run_id: str,
        payload: CallbackPayload,
        *,
        idempotency_key: str | None = None,
    ) -> httpx.Response:
        path = f"/internal/v1/agent-runs/{run_id}/callback"
        body = payload.model_dump_json(by_alias=True, exclude_none=True).encode("utf-8")
        return self._request("POST", path, body=body, idempotency_key=idempotency_key)

    def call_tool(
        self,
        run_id: str,
        *,
        call_id: str,
        tool_code: str,
        arguments: dict[str, Any],
        idempotency_key: str | None = None,
    ) -> httpx.Response:
        path = f"/internal/v1/agent-runs/{run_id}/tool-calls"
        payload = {"callId": call_id, "toolCode": tool_code, "arguments": arguments}
        body = _compact_json(payload)
        return self._request("POST", path, body=body, idempotency_key=idempotency_key or call_id)

    def get_tool_call(self, run_id: str, call_id: str) -> httpx.Response:
        path = f"/internal/v1/agent-runs/{run_id}/tool-calls/{call_id}"
        return self._request("GET", path)

    def get_runtime_spec(self, agent_version_id: str) -> httpx.Response:
        path = f"/internal/v1/agents/{agent_version_id}/runtime-spec"
        return self._request("GET", path)


def _compact_json(payload: dict[str, Any]) -> bytes:
    import json

    return json.dumps(payload, separators=(",", ":"), ensure_ascii=False, sort_keys=True).encode("utf-8")
