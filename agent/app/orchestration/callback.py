"""Callback sinks: where run results/traces/usage are delivered.

Only metadata is logged; prompts, inputs, outputs and secrets are never
logged. `AffiliateOSCallbackSink` is the real HTTP path (HMAC signed); it is
enabled with CALLBACK_ENABLED=true. Tests use `RecordingCallbackSink` so no
network call happens in CI.
"""

from __future__ import annotations

import asyncio
import logging
import time
from typing import Protocol

from ..clients.affiliateos_client import AffiliateOSClient
from ..schemas.runs import CallbackPayload

logger = logging.getLogger(__name__)


class CallbackSink(Protocol):
    async def send(self, run_id: str, payload: CallbackPayload) -> None: ...


class RecordingCallbackSink:
    def __init__(self) -> None:
        self.sent: list[tuple[str, CallbackPayload]] = []

    async def send(self, run_id: str, payload: CallbackPayload) -> None:
        self.sent.append((run_id, payload))


class LoggingCallbackSink:
    async def send(self, run_id: str, payload: CallbackPayload) -> None:
        logger.info(
            "run callback",
            extra={
                "run_id": run_id,
                "status": payload.status,
                "usage_count": len(payload.usage),
                "step_count": len(payload.steps),
                "proposal_count": len(payload.proposals),
            },
        )


class AffiliateOSCallbackSink:
    def __init__(self, client: AffiliateOSClient) -> None:
        self._client = client

    async def send(self, run_id: str, payload: CallbackPayload) -> None:
        response = await asyncio.to_thread(
            self._client.send_callback,
            run_id,
            payload,
            idempotency_key=f"{run_id}:callback:{int(time.time() * 1000)}",
        )
        if response.status_code >= 400:
            logger.warning(
                "callback rejected",
                extra={"run_id": run_id, "http_status": response.status_code},
            )
