"""Model provider boundary.

The default provider is `mock`: a deterministic, offline gateway that never
contacts a paid LLM (CI and tests must not make real model calls). The real
OpenAI Responses API adapter is intentionally a stub and only gets a working
implementation with the Phase B integration gate (4.8.5); a run under the
`openai` provider fails with a clear error code instead of silently calling
or guessing provider behavior.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Protocol

from ..core.config import Settings
from ..core.errors import ModelProviderError
from ..schemas.runs import RunStartRequest


@dataclass(frozen=True)
class ModelUsageSummary:
    provider: str
    model: str
    prompt_tokens: int
    completion_tokens: int
    total_tokens: int
    cached_input_tokens: int | None = None
    reasoning_tokens: int | None = None
    latency_ms: int | None = None
    status: str = "SUCCESS"
    error_code: str | None = None


@dataclass(frozen=True)
class ModelToolCall:
    """A tool call requested by the model (untrusted; the Java gateway decides)."""

    tool_code: str
    arguments: dict[str, Any]


@dataclass(frozen=True)
class ModelOutcome:
    output: dict[str, Any]
    usage: list[ModelUsageSummary]
    tool_calls: list[ModelToolCall] = field(default_factory=list)
    proposals: list[dict[str, Any]] = field(default_factory=list)


class ModelGateway(Protocol):
    async def complete(
        self,
        request: RunStartRequest,
        *,
        observations: list[dict[str, Any]] | None = None,
    ) -> ModelOutcome:
        """Return a structured output, usage, tool calls and proposals.

        `observations` carries prior tool results (already redacted to result /
        error summaries). Must not execute tools; tool execution is Java-only.
        """


class MockModelGateway:
    """Offline gateway used by tests and local development.

    `output` keeps the single-turn behavior (one final output, no tool calls).
    `turns` scripts a multi-turn conversation: each turn may contain `output`,
    `toolCalls` (list of {"toolCode", "arguments"}), `proposals` (Proposal dicts)
    and `usage` (list[ModelUsageSummary]). The last turn repeats if a run asks
    for more turns than scripted.
    """

    def __init__(self, output: dict[str, Any] | None = None, *, turns: list[dict[str, Any]] | None = None) -> None:
        if turns is not None:
            self._turns = [dict(turn) for turn in turns] or [{"output": {"mock": True}}]
        else:
            self._turns = [{"output": dict(output) if output is not None else {"mock": True}}]
        self._index = 0

    async def complete(
        self,
        request: RunStartRequest,
        *,
        observations: list[dict[str, Any]] | None = None,
    ) -> ModelOutcome:
        turn = self._turns[min(self._index, len(self._turns) - 1)]
        self._index += 1
        output = dict(turn.get("output") or {})
        tool_calls = [
            ModelToolCall(tool_code=str(item["toolCode"]), arguments=dict(item.get("arguments") or {}))
            for item in (turn.get("toolCalls") or [])
        ]
        proposals = [dict(item) for item in (turn.get("proposals") or [])]
        usage = list(turn.get("usage") or [
            ModelUsageSummary(
                provider="mock",
                model=request.model,
                prompt_tokens=0,
                completion_tokens=0,
                total_tokens=0,
                latency_ms=0,
            )
        ])
        return ModelOutcome(output=output, usage=usage, tool_calls=tool_calls, proposals=proposals)


class OpenAIResponsesGateway:
    """Placeholder for the OpenAI Responses API adapter (official SDK).

    Not wired in the skeleton: no code path here performs a network call.
    Requires the Phase B gate (model allowlist, data-retention decision,
    structured output schema) before implementation.
    """

    def __init__(self, settings: Settings) -> None:
        self._settings = settings

    async def complete(
        self,
        request: RunStartRequest,
        *,
        observations: list[dict[str, Any]] | None = None,
    ) -> ModelOutcome:
        raise ModelProviderError(
            "MODEL_PROVIDER_NOT_WIRED",
            "OpenAI Responses adapter is not wired until the Phase B gate",
        )


def build_model_gateway(settings: Settings) -> ModelGateway:
    if settings.llm_provider == "mock":
        return MockModelGateway()
    return OpenAIResponsesGateway(settings)
