"""In-process run lifecycle for the Agent Service skeleton.

The Java side owns durable task/run state (`agent_tasks`, `agent_runs`,
`agent_task_outbox`). This process is stateless in production: a run is
identified by `runId`, state lives in memory only for the duration of the
process, and repeated start requests for the same `runId` are idempotent.

Skeleton scope: one model call per run (mock gateway), cooperative
pause/resume/cancel, run timeout, and callback emission. Tool-calling loops,
proposal handling and the real provider adapter land with 4.8.4/4.8.5.
"""

from __future__ import annotations

import asyncio
import logging
import time
from dataclasses import dataclass, field
from typing import Any, Callable

from ..clients.openai_client import ModelGateway
from ..core.config import Settings
from ..core.errors import ApiError, ModelProviderError, RunCancelled
from ..schemas.runs import (
    TERMINAL_RUN_STATUSES,
    CallbackPayload,
    RunStartRequest,
    RunStatus,
    RunView,
    StepRecord,
    StepStatus,
    StepType,
    UsageRecord,
)
from .callback import CallbackSink

logger = logging.getLogger(__name__)


@dataclass
class RunRecord:
    request: RunStartRequest
    status: RunStatus = RunStatus.QUEUED
    paused: bool = False
    cancel_requested: bool = False
    result: dict[str, Any] | None = None
    error_code: str | None = None
    usage: list[UsageRecord] = field(default_factory=list)
    steps: list[StepRecord] = field(default_factory=list)
    task: asyncio.Task[None] | None = None


class RunManager:
    def __init__(
        self,
        settings: Settings,
        model_gateway: ModelGateway,
        callback_sink: CallbackSink,
        *,
        clock: Callable[[], float] = time.time,
    ) -> None:
        self._settings = settings
        self._model = model_gateway
        self._callback_sink = callback_sink
        self._clock = clock
        self._runs: dict[str, RunRecord] = {}
        self._semaphore = asyncio.Semaphore(settings.max_concurrent_runs)

    # ------------------------------------------------------------------ API
    def start(self, request: RunStartRequest) -> RunView:
        existing = self._runs.get(request.run_id)
        if existing is not None:
            # Idempotent start: the same runId never executes twice.
            return self._view(existing)
        record = RunRecord(request=request)
        self._runs[request.run_id] = record
        loop = asyncio.get_running_loop()
        record.task = loop.create_task(self._execute(record), name=f"agent-run-{request.run_id}")
        return self._view(record)

    def get(self, run_id: str) -> RunView | None:
        record = self._runs.get(run_id)
        return None if record is None else self._view(record)

    def pause(self, run_id: str) -> RunView:
        record = self._require(run_id)
        if record.status in TERMINAL_RUN_STATUSES:
            raise ApiError(409, "INVALID_RUN_STATE", "Run is already terminal")
        record.paused = True
        return self._view(record)

    def resume(self, run_id: str) -> RunView:
        record = self._require(run_id)
        if record.status in TERMINAL_RUN_STATUSES:
            raise ApiError(409, "INVALID_RUN_STATE", "Run is already terminal")
        record.paused = False
        return self._view(record)

    def cancel(self, run_id: str) -> RunView:
        record = self._require(run_id)
        if record.status == RunStatus.CANCELLED:
            return self._view(record)
        if record.status in TERMINAL_RUN_STATUSES:
            raise ApiError(409, "INVALID_RUN_STATE", "Run is already terminal")
        record.cancel_requested = True
        return self._view(record)

    # -------------------------------------------------------------- internals
    def _require(self, run_id: str) -> RunRecord:
        record = self._runs.get(run_id)
        if record is None:
            raise ApiError(404, "RUN_NOT_FOUND", "Run not found")
        return record

    def _view(self, record: RunRecord) -> RunView:
        request = record.request
        return RunView(
            run_id=request.run_id,
            task_id=request.task_id,
            workspace_id=request.workspace_id,
            agent_version_id=request.agent_version_id,
            status=record.status,
            paused=record.paused,
            cancel_requested=record.cancel_requested,
            result=record.result,
            error_code=record.error_code,
            usage=list(record.usage),
            steps=list(record.steps),
        )

    async def _execute(self, record: RunRecord) -> None:
        request = record.request
        record.status = RunStatus.RUNNING
        try:
            async with self._semaphore:
                async with asyncio.timeout(request.timeout_seconds):
                    await self._run(record)
        except RunCancelled:
            await self._finish(record, RunStatus.CANCELLED)
            return
        except TimeoutError:
            await self._finish(record, RunStatus.TIMED_OUT, "RUN_TIMEOUT")
            return
        except ModelProviderError as exc:
            await self._finish(record, RunStatus.FAILED, exc.code)
            return
        except asyncio.CancelledError:
            record.status = RunStatus.CANCELLED
            raise
        except Exception:
            logger.exception("run failed unexpectedly", extra={"run_id": request.run_id})
            await self._finish(record, RunStatus.FAILED, "INTERNAL_ERROR")
            return
        await self._finish(record, RunStatus.SUCCEEDED)

    async def _run(self, record: RunRecord) -> None:
        request = record.request
        await self._wait_until_runnable(record)

        step = StepRecord(
            step_index=len(record.steps) + 1,
            step_type=StepType.MODEL_CALL,
            status=StepStatus.STARTED,
            name=request.model,
        )
        record.steps.append(step)
        started = time.monotonic()
        outcome = await self._complete_with_control(record)
        record.steps[-1] = step.model_copy(
            update={
                "status": StepStatus.SUCCEEDED,
                "duration_ms": int((time.monotonic() - started) * 1000),
            }
        )

        record.result = outcome.output
        record.usage = [
            UsageRecord(
                provider=usage.provider,
                model=usage.model,
                prompt_tokens=usage.prompt_tokens,
                completion_tokens=usage.completion_tokens,
                total_tokens=usage.total_tokens,
                cached_input_tokens=usage.cached_input_tokens,
                reasoning_tokens=usage.reasoning_tokens,
                latency_ms=usage.latency_ms,
                status=usage.status,
                error_code=usage.error_code,
            )
            for usage in outcome.usage
        ]

        # Safe point after the model call: honour a pause that arrived while the
        # call was in flight before declaring the run terminal.
        await self._wait_until_runnable(record)

    async def _wait_until_runnable(self, record: RunRecord) -> None:
        while True:
            if record.cancel_requested:
                raise RunCancelled()
            if not record.paused:
                return
            await asyncio.sleep(0.01)

    async def _complete_with_control(self, record: RunRecord):
        task = asyncio.ensure_future(self._model.complete(record.request))
        try:
            while not task.done():
                if record.cancel_requested:
                    task.cancel()
                    raise RunCancelled()
                await asyncio.wait({task}, timeout=0.01)
            return task.result()
        except asyncio.CancelledError:
            if not task.done():
                task.cancel()
            raise

    async def _finish(self, record: RunRecord, status: RunStatus, error_code: str | None = None) -> None:
        record.status = status
        record.error_code = error_code
        if status in (RunStatus.FAILED, RunStatus.CANCELLED, RunStatus.TIMED_OUT):
            record.result = None
        payload = CallbackPayload(
            status=status.value,
            result=record.result,
            error_code=record.error_code,
            usage=list(record.usage),
            steps=list(record.steps),
            proposals=[],
        )
        try:
            await self._callback_sink.send(record.request.run_id, payload)
        except Exception:
            logger.warning("callback sink failed", extra={"run_id": record.request.run_id})
