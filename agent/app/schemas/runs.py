"""Strict Pydantic schemas for the Java <-> Python run contract (4.8 §4.1 / 07 §4.2).

Every model forbids unknown fields: model output and Java payloads are
untrusted input. The Python validation here is a fail-fast pre-check only;
Java remains the authority for schema, policy, approval and business rules.
"""

from __future__ import annotations

from decimal import Decimal
from enum import Enum
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", populate_by_name=True)


class RunStatus(str, Enum):
    QUEUED = "QUEUED"
    RUNNING = "RUNNING"
    SUCCEEDED = "SUCCEEDED"
    FAILED = "FAILED"
    CANCELLED = "CANCELLED"
    TIMED_OUT = "TIMED_OUT"


TERMINAL_RUN_STATUSES = frozenset(
    {RunStatus.SUCCEEDED, RunStatus.FAILED, RunStatus.CANCELLED, RunStatus.TIMED_OUT}
)


class StepType(str, Enum):
    MODEL_CALL = "MODEL_CALL"
    TOOL_CALL = "TOOL_CALL"
    APPROVAL_WAIT = "APPROVAL_WAIT"
    VALIDATION = "VALIDATION"
    ERROR = "ERROR"


class StepStatus(str, Enum):
    STARTED = "STARTED"
    SUCCEEDED = "SUCCEEDED"
    FAILED = "FAILED"
    DENIED = "DENIED"
    TIMED_OUT = "TIMED_OUT"
    WAITING = "WAITING"


class OperationClass(str, Enum):
    READ = "READ"
    PREPARE = "PREPARE"
    LOW_RISK_WRITE = "LOW_RISK_WRITE"


class ToolSpec(StrictModel):
    """Tool granted to the run. Only run-safe classes may reach Python.

    HIGH_RISK_WRITE / FINANCIAL_ACTION tool-calls are rejected by the Java
    gateway (403) and never belong in a run's tool list; refusing them at the
    run boundary is defense in depth (P0-05, B8).
    """

    code: str = Field(min_length=1, max_length=100, pattern=r"^[a-z][a-z0-9_.]*$")
    operation_class: OperationClass = Field(default=OperationClass.READ, alias="operationClass")


class RunStartRequest(StrictModel):
    run_id: str = Field(alias="runId", min_length=1, max_length=80)
    task_id: str = Field(alias="taskId", min_length=1, max_length=80)
    workspace_id: str = Field(alias="workspaceId", min_length=1, max_length=80)
    agent_version_id: str = Field(alias="agentVersionId", min_length=1, max_length=80)
    input: dict[str, Any] = Field(default_factory=dict)
    context: dict[str, Any] = Field(default_factory=dict)
    prompt_text: str | None = Field(default=None, alias="promptText", max_length=65536)
    model: str = Field(min_length=1, max_length=80)
    model_params: dict[str, Any] = Field(default_factory=dict, alias="modelParams")
    tools: list[ToolSpec] = Field(default_factory=list)
    timeout_seconds: int = Field(default=600, alias="timeoutSeconds", ge=30, le=3600)
    max_tokens: int | None = Field(default=None, alias="maxTokens", ge=1)
    max_cost: Decimal | None = Field(default=None, alias="maxCost", ge=0)


class UsageRecord(StrictModel):
    provider: str = Field(min_length=1, max_length=40)
    model: str = Field(min_length=1, max_length=80)
    prompt_tokens: int = Field(default=0, alias="promptTokens", ge=0)
    completion_tokens: int = Field(default=0, alias="completionTokens", ge=0)
    total_tokens: int = Field(default=0, alias="totalTokens", ge=0)
    cached_input_tokens: int | None = Field(default=None, alias="cachedInputTokens", ge=0)
    reasoning_tokens: int | None = Field(default=None, alias="reasoningTokens", ge=0)
    latency_ms: int | None = Field(default=None, alias="latencyMs", ge=0)
    status: Literal["SUCCESS", "FAILED"] = "SUCCESS"
    error_code: str | None = Field(default=None, alias="errorCode", max_length=60)


class StepRecord(StrictModel):
    step_index: int = Field(alias="stepIndex", ge=1)
    step_type: StepType = Field(alias="stepType")
    status: StepStatus
    tool_code: str | None = Field(default=None, alias="toolCode", max_length=100)
    call_id: str | None = Field(default=None, alias="callId", max_length=80)
    name: str | None = Field(default=None, max_length=120)
    duration_ms: int | None = Field(default=None, alias="durationMs", ge=0)
    error_code: str | None = Field(default=None, alias="errorCode", max_length=60)


class Proposal(StrictModel):
    """A proposed business action.

    Untrusted model text; Java validates, classifies via action_policies and
    creates the Decision. Status / approval fields are deliberately absent:
    a model cannot set them (extra="forbid" rejects them).
    """

    action_type: str = Field(alias="actionType", min_length=1, max_length=80)
    target: dict[str, Any]
    params: dict[str, Any]
    budget_impact: dict[str, Any] | None = Field(default=None, alias="budgetImpact")
    expected_impact: dict[str, Any] | None = Field(default=None, alias="expectedImpact")
    confidence: float | None = Field(default=None, ge=0, le=1)
    objective: str = Field(min_length=1, max_length=500)


class CallbackPayload(StrictModel):
    status: Literal["SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT"]
    result: dict[str, Any] | None = None
    error_code: str | None = Field(default=None, alias="errorCode", max_length=60)
    usage: list[UsageRecord] = Field(default_factory=list)
    steps: list[StepRecord] = Field(default_factory=list)
    proposals: list[Proposal] = Field(default_factory=list)


class RunView(StrictModel):
    run_id: str = Field(alias="runId")
    task_id: str = Field(alias="taskId")
    workspace_id: str = Field(alias="workspaceId")
    agent_version_id: str = Field(alias="agentVersionId")
    status: RunStatus
    paused: bool = False
    cancel_requested: bool = Field(default=False, alias="cancelRequested")
    result: dict[str, Any] | None = None
    error_code: str | None = Field(default=None, alias="errorCode")
    usage: list[UsageRecord] = Field(default_factory=list)
    steps: list[StepRecord] = Field(default_factory=list)
