"""In-process run lifecycle for the Agent Service.

The Java side owns durable task/run state (`agent_tasks`, `agent_runs`,
`agent_task_outbox`). This process is stateless in production: a run is
identified by `runId`, state lives in memory only for the duration of the
process, and repeated start requests for the same `runId` are idempotent.

4.8.5 orchestration loop (design 07 §4): model call -> tool calls through the
Java gateway (callId idempotent; 202 approval pending -> poll) -> tool results
fed back as untrusted observations -> next model turn, until a final output.
Hard limits: model turns (AGENT_MAX_STEPS_PER_RUN), tool calls
(AGENT_MAX_TOOL_CALLS_PER_RUN), tokens (request.maxTokens) and the run timeout.
Proposals are validated as untrusted data and only forwarded in the callback
(Java creates Decisions; Python never executes writes). Cooperative pause /
cancel is honoured at safe points (before model calls, before tool calls and
while polling approvals).
"""

from __future__ import annotations

import asyncio
import json
import logging
import time
import uuid
from dataclasses import dataclass, field
from typing import Any, Callable

from ..clients.openai_client import ModelGateway, ModelOutcome, ModelToolCall
from ..core.config import Settings
from ..core.errors import (
    ApiError,
    ModelProviderError,
    RunCancelled,
    RunLimitExceeded,
    ValidationRejected,
)
from ..schemas.runs import (
    TERMINAL_RUN_STATUSES,
    CallbackPayload,
    Proposal,
    RunStartRequest,
    RunStatus,
    RunView,
    StepRecord,
    StepStatus,
    StepType,
    UsageRecord,
)
from ..tools.gateway import DenyAllToolGateway, ToolGateway
from .callback import CallbackSink

logger = logging.getLogger(__name__)

ALLOWED_RUN_ERROR_MAX = 60
# Prompt-injection hardening: tool results are untrusted data handed back to the
# model as bounded observations only; a tool call outside the run's whitelist is
# denied locally before any gateway call (the Java gateway enforces it again).
OBSERVATION_RESULT_LIMIT_BYTES = 64 * 1024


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
    proposals: list[Proposal] = field(default_factory=list)
    task: asyncio.Task[None] | None = None


class RunManager:
    def __init__(
        self,
        settings: Settings,
        model_gateway: ModelGateway,
        callback_sink: CallbackSink,
        *,
        tool_gateway: ToolGateway | None = None,
        clock: Callable[[], float] = time.time,
    ) -> None:
        self._settings = settings
        self._model = model_gateway
        self._callback_sink = callback_sink
        self._tools: ToolGateway = tool_gateway or DenyAllToolGateway()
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
        except RunLimitExceeded:
            await self._finish(record, RunStatus.FAILED, "AGENT_LIMIT_EXCEEDED")
            return
        except ValidationRejected as exc:
            await self._finish(record, RunStatus.FAILED, exc.code[:ALLOWED_RUN_ERROR_MAX])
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
        observations: list[dict[str, Any]] = []
        tool_calls_used = 0
        tokens_used = 0
        final_output: dict[str, Any] | None = None
        max_turns = max(1, self._settings.max_steps_per_run)
        max_tool_calls = max(0, self._settings.max_tool_calls_per_run)
        for _ in range(max_turns):
            await self._wait_until_runnable(record)
            started = time.monotonic()
            model_step = StepRecord(
                step_index=len(record.steps) + 1,
                step_type=StepType.MODEL_CALL,
                status=StepStatus.STARTED,
                name=request.model,
            )
            record.steps.append(model_step)
            outcome: ModelOutcome = await self._complete_with_control(record, observations)
            record.steps[-1] = model_step.model_copy(
                update={
                    "status": StepStatus.SUCCEEDED,
                    "duration_ms": int((time.monotonic() - started) * 1000),
                }
            )
            tokens_used += self._record_usage(record, outcome.usage)
            if request.max_tokens is not None and tokens_used > request.max_tokens:
                raise RunLimitExceeded()
            for raw_proposal in outcome.proposals:
                try:
                    record.proposals.append(Proposal.model_validate(raw_proposal))
                except Exception as exc:
                    raise ValidationRejected("SCHEMA_INVALID", "Proposal failed schema validation") from exc
            if not outcome.tool_calls:
                final_output = outcome.output
                break
            for tool_call in outcome.tool_calls:
                if tool_calls_used >= max_tool_calls:
                    raise RunLimitExceeded()
                tool_calls_used += 1
                observations.append(await self._execute_tool_call(record, tool_call))
        if final_output is None:
            raise RunLimitExceeded()
        record.result = final_output
        # Safe point after the final model call: honour a pause that arrived while
        # the call was in flight before declaring the run terminal.
        await self._wait_until_runnable(record)

    async def _execute_tool_call(self, record: RunRecord, call: ModelToolCall) -> dict[str, Any]:
        request = record.request
        await self._wait_until_runnable(record)
        call_id = uuid.uuid4().hex
        started = time.monotonic()
        tool_step = StepRecord(
            step_index=len(record.steps) + 1,
            step_type=StepType.TOOL_CALL,
            status=StepStatus.STARTED,
            tool_code=call.tool_code,
            call_id=call_id,
            name=call.tool_code,
        )
        record.steps.append(tool_step)
        allowed_tools = {tool.code for tool in request.tools}
        if call.tool_code not in allowed_tools:
            # Prompt injection cannot widen the run's tool whitelist: deny locally,
            # never contact the gateway, and feed the refusal back as data.
            result = {"status": "DENIED", "errorCode": "AGENT_TOOL_NOT_ALLOWED"}
        else:
            try:
                result = await self._tools.call(
                    request.run_id,
                    call_id=call_id,
                    tool_code=call.tool_code,
                    arguments=call.arguments,
                )
                if result.get("status") == "APPROVAL_PENDING":
                    # Approval requested by the gateway: poll until the decision and
                    # the (single) execution complete, or the tool timeout expires.
                    result = await self._tools.poll(
                        request.run_id,
                        call_id=call_id,
                        timeout_seconds=float(self._settings.tool_timeout_seconds),
                        should_cancel=lambda: record.cancel_requested,
                    )
            except RunCancelled:
                raise
            except Exception:
                logger.warning(
                    "tool call failed",
                    extra={"run_id": request.run_id, "tool_code": call.tool_code},
                )
                result = {"status": "FAILED", "errorCode": "TOOL_CALL_FAILED"}
        status, error_code = _tool_step_status(result)
        record.steps[-1] = tool_step.model_copy(
            update={
                "status": status,
                "duration_ms": int((time.monotonic() - started) * 1000),
                "error_code": error_code,
            }
        )
        observation: dict[str, Any] = {
            "toolCode": call.tool_code,
            "callId": call_id,
            "status": result.get("status"),
        }
        if result.get("result") is not None:
            observation["result"] = _bounded_result(result.get("result"))
        error = result.get("errorCode") or result.get("code")
        if error:
            observation["errorCode"] = str(error)[:ALLOWED_RUN_ERROR_MAX]
        return observation

    def _record_usage(self, record: RunRecord, usages: list[Any]) -> int:
        total = 0
        for usage in usages:
            record.usage.append(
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
            )
            total += int(usage.total_tokens)
        return total

    async def _wait_until_runnable(self, record: RunRecord) -> None:
        while True:
            if record.cancel_requested:
                raise RunCancelled()
            if not record.paused:
                return
            await asyncio.sleep(0.01)

    async def _complete_with_control(
        self, record: RunRecord, observations: list[dict[str, Any]] | None = None
    ) -> ModelOutcome:
        task = asyncio.ensure_future(self._model.complete(record.request, observations=observations))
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
            proposals=list(record.proposals),
        )
        try:
            await self._callback_sink.send(record.request.run_id, payload)
        except Exception:
            logger.warning("callback sink failed", extra={"run_id": record.request.run_id})


def _bounded_result(value: Any) -> Any:
    """Cap tool result size before handing it back to the model as untrusted data."""
    try:
        encoded = json.dumps(value, ensure_ascii=False)
    except (TypeError, ValueError):
        return {"truncated": True}
    if len(encoded.encode("utf-8")) > OBSERVATION_RESULT_LIMIT_BYTES:
        return {"truncated": True}
    return value


def _tool_step_status(result: dict[str, Any]) -> tuple[StepStatus, str | None]:
    status = result.get("status")
    if status == "SUCCEEDED":
        return StepStatus.SUCCEEDED, None
    error = result.get("errorCode") or result.get("code")
    error_code = str(error)[:ALLOWED_RUN_ERROR_MAX] if error else "TOOL_CALL_FAILED"
    if status == "DENIED":
        return StepStatus.DENIED, error_code
    return StepStatus.FAILED, error_code
