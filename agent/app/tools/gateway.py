"""Tool gateway client.

All tool calls go to the Java gateway (`POST /internal/v1/agent-runs/{runId}/
tool-calls`); there is no local business implementation and no database
access. The Java gateway enforces the five gates, including rejecting any
HIGH_RISK_WRITE / FINANCIAL_ACTION tool-call (403) regardless of whitelist.
"""

from __future__ import annotations

import asyncio
from typing import Any, Protocol

from ..clients.affiliateos_client import AffiliateOSClient


class ToolGateway(Protocol):
    async def call(
        self,
        run_id: str,
        *,
        call_id: str,
        tool_code: str,
        arguments: dict[str, Any],
    ) -> dict[str, Any]: ...


class JavaToolGateway:
    def __init__(self, client: AffiliateOSClient) -> None:
        self._client = client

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
        if response.status_code == 202:
            return {"status": "APPROVAL_REQUIRED", "httpStatus": 202}
        if response.status_code >= 400:
            code = "TOOL_CALL_FAILED"
            try:
                code = str(response.json().get("code") or code)
            except Exception:
                pass
            return {"status": "DENIED", "httpStatus": response.status_code, "code": code}
        return response.json()
