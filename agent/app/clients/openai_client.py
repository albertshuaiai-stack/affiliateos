"""Model provider boundary.

The default provider is `mock`: a deterministic, offline gateway that never
contacts a paid LLM (CI and tests must not make real model calls). The real
OpenAI Responses API adapter is intentionally a stub and only gets a working
implementation with the Phase B integration gate (4.8.5); a run under the
`openai` provider fails with a clear error code instead of silently calling
or guessing provider behavior.
"""

from __future__ import annotations

from dataclasses import dataclass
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
class ModelOutcome:
    output: dict[str, Any]
    usage: list[ModelUsageSummary]


class ModelGateway(Protocol):
    async def complete(self, request: RunStartRequest) -> ModelOutcome:
        """Return a structured output and usage. Must not execute tools."""


class MockModelGateway:
    """Offline gateway used by tests and local development."""

    def __init__(self, output: dict[str, Any] | None = None) -> None:
        self._output = output if output is not None else {"mock": True}

    async def complete(self, request: RunStartRequest) -> ModelOutcome:
        return ModelOutcome(
            output=dict(self._output),
            usage=[
                ModelUsageSummary(
                    provider="mock",
                    model=request.model,
                    prompt_tokens=0,
                    completion_tokens=0,
                    total_tokens=0,
                    latency_ms=0,
                )
            ],
        )


class OpenAIResponsesGateway:
    """Placeholder for the OpenAI Responses API adapter (official SDK).

    Not wired in the skeleton: no code path here performs a network call.
    Requires the Phase B gate (model allowlist, data-retention decision,
    structured output schema) before implementation.
    """

    def __init__(self, settings: Settings) -> None:
        self._settings = settings

    async def complete(self, request: RunStartRequest) -> ModelOutcome:
        raise ModelProviderError(
            "MODEL_PROVIDER_NOT_WIRED",
            "OpenAI Responses adapter is not wired until the Phase B gate",
        )


def build_model_gateway(settings: Settings) -> ModelGateway:
    if settings.llm_provider == "mock":
        return MockModelGateway()
    return OpenAIResponsesGateway(settings)
