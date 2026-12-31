"""Tool gateway client.

All tool calls go to the Java gateway (`POST /internal/v1/agent-runs/{runId}/
tool-calls`) and approval waits are polled through `GET .../tool-calls/{callId}`;
there is no local business implementation and no database access. The Java
gateway enforces the five gates, including rejecting any HIGH_RISK_WRITE /
FINANCIAL_ACTION tool-call (403) regardless of whitelist.
"""

from __future__ import annotations

import asyncio
import time
from typing import Any, Callable, Protocol

from ..clients.affiliateos_client import AffiliateOSClient
from ..core.errors import RunCancelled

COMPLETED_STATUSES = {"SUCCEEDED", "FAILED", "DENIED", "TIMED_OUT"}


class ToolGateway(Protocol):
    async def call(
        self,
        run_id: str,
        *,
        call_id: str,
        tool_code: str,
        arguments: dict[str, Any],
    ) -> dict[str, Any]:
        """Call POST tool-calls; returns {status: SUCCEEDED|FAILED|DENIED|APPROVAL_PENDING, ...}."""

    async def poll(
        self,
        run_id: str,
        *,
        call_id: str,
        timeout_seconds: float = 60.0,
        should_cancel: Callable[[], bool] | None = None,
    ) -> dict[str, Any]:
        """Poll GET tool-calls/{callId} until a final status or timeout."""


class DenyAllToolGateway:
    """Default when no Java tool gateway is configured: never fakes success."""

    async def call(self, run_id: str, *, call_id: str, tool_code: str, arguments: dict[str, Any]) -> dict[str, Any]:
        return {"status": "DENIED", "code": "TOOL_GATEWAY_NOT_CONFIGURED"}

    async def poll(
        self,
        run_id: str,
        *,
        call_id: str,
        timeout_seconds: float = 60.0,
        should_cancel: Callable[[], bool] | None = None,
    ) -> dict[str, Any]:
        return {"status": "DENIED", "code": "TOOL_GATEWAY_NOT_CONFIGURED"}


class JavaToolGateway:
    def __init__(self, client: AffiliateOSClient, *, poll_interval_seconds: float = 0.05) -> None:
        self._client = client
        self._poll_interval = poll_interval_seconds

    async def call(
        self,
        run_id: str,
        *,
        call_id: str,
        tool_code: str,
        arguments: dict[str, Any],
    ) -> dict[str, Any]:
        response = await asyncio.to_thread(
            self._client.call_tool,
            run_id,
            call_id=call_id,
            tool_code=tool_code,
            arguments=arguments,
        )
        return self._normalize_call(response)

    async def poll(
        self,
        run_id: str,
        *,
        call_id: str,
        timeout_seconds: float = 60.0,
        should_cancel: Callable[[], bool] | None = None,
    ) -> dict[str, Any]:
        deadline = time.monotonic() + timeout_seconds
        while True:
            if should_cancel is not None and should_cancel():
                raise RunCancelled()
            response = await asyncio.to_thread(self._client.get_tool_call, run_id, call_id)
            if response.status_code >= 400:
                body = _safe_json(response)
                return {
                    "status": "DENIED",
                    "httpStatus": response.status_code,
                    "code": str(body.get("code") or "TOOL_CALL_FAILED"),
                }
            body = _safe_json(response)
            status = body.get("status")
            if status == "SUCCEEDED":
                result: dict[str, Any] = {"status": "SUCCEEDED", "result": body.get("result")}
                if body.get("approvalId"):
                    result["approvalId"] = body.get("approvalId")
                return result
            if status in COMPLETED_STATUSES:
                return {
                    "status": "DENIED" if status == "DENIED" else "FAILED",
                    "errorCode": body.get("errorCode") or status,
                    "httpStatus": 200,
                }
            if time.monotonic() >= deadline:
                return {"status": "FAILED", "errorCode": "TOOL_CALL_TIMEOUT"}
            await asyncio.sleep(self._poll_interval)

    @staticmethod
    def _normalize_call(response: Any) -> dict[str, Any]:
        body = _safe_json(response)
        if response.status_code == 202:
            pending: dict[str, Any] = {"status": "APPROVAL_PENDING", "httpStatus": 202}
            if body.get("approvalId"):
                pending["approvalId"] = body.get("approvalId")
            return pending
        if response.status_code >= 400:
            return {
                "status": "DENIED",
                "httpStatus": response.status_code,
                "code": str(body.get("code") or "TOOL_CALL_FAILED"),
            }
        result: dict[str, Any] = {
            "status": "SUCCEEDED",
            "httpStatus": response.status_code,
            "result": body.get("result"),
        }
        if body.get("approvalId"):
            result["approvalId"] = body.get("approvalId")
        return result


def _safe_json(response: Any) -> dict[str, Any]:
    try:
        value = response.json()
    except Exception:
        return {}
    return value if isinstance(value, dict) else {}
