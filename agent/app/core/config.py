"""Environment-driven configuration for the AffiliateOS Agent Service.

All configuration comes from environment variables (design chapter 07 §3).
No database credentials exist here on purpose: Python has no DB access.
Secrets are never logged; error messages only name the missing variable.
"""

from __future__ import annotations

import os
from dataclasses import dataclass
from typing import Mapping


class ConfigError(RuntimeError):
    """Raised when required configuration is missing or invalid."""


_TRUE_VALUES = {"1", "true", "yes", "on"}
_FALSE_VALUES = {"0", "false", "no", "off"}


def _parse_bool(raw: str | None, default: bool) -> bool:
    if raw is None or raw.strip() == "":
        return default
    value = raw.strip().lower()
    if value in _TRUE_VALUES:
        return True
    if value in _FALSE_VALUES:
        return False
    raise ValueError("not a boolean")


def _parse_int(raw: str | None, default: int, *, minimum: int, name: str) -> int:
    if raw is None or raw.strip() == "":
        return default
    try:
        value = int(raw)
    except ValueError as exc:
        raise ConfigError(f"{name} must be an integer") from exc
    if value < minimum:
        raise ConfigError(f"{name} must be >= {minimum}")
    return value


@dataclass(frozen=True)
class Settings:
    service_id: str
    hmac_secret: str
    java_service_id: str = "affiliateos-java"
    agent_base: str = "http://127.0.0.1:8081"
    ao_internal_base: str = "http://127.0.0.1:8080"
    llm_provider: str = "mock"
    openai_api_key: str = ""
    openai_model: str = ""
    callback_enabled: bool = False
    max_concurrent_runs: int = 2
    max_steps_per_run: int = 40
    max_tool_calls_per_run: int = 8
    hmac_timestamp_tolerance_seconds: int = 300
    run_start_timeout_seconds: int = 120
    tool_timeout_seconds: int = 60
    callback_timeout_seconds: int = 30
    log_level: str = "INFO"
    environment: str = "local"

    @property
    def openai_wired(self) -> bool:
        """The real provider adapter is wired only after the Phase B gate (4.8.5)."""
        return False

    def readiness_problems(self) -> list[str]:
        """Names-only list of readiness blockers (never values)."""
        problems: list[str] = []
        if not self.service_id:
            problems.append("AO_SERVICE_ID")
        if not self.hmac_secret:
            problems.append("AO_HMAC_SECRET")
        if not self.java_service_id:
            problems.append("AO_JAVA_SERVICE_ID")
        if self.llm_provider == "openai":
            if not self.openai_api_key:
                problems.append("OPENAI_API_KEY")
            if not self.openai_model:
                problems.append("OPENAI_MODEL")
            if not self.openai_wired:
                problems.append("llm_provider_not_wired")
        if self.max_concurrent_runs < 1:
            problems.append("AGENT_MAX_CONCURRENT_RUNS")
        return problems

    @classmethod
    def from_env(cls, environ: Mapping[str, str] | None = None) -> "Settings":
        env = os.environ if environ is None else environ

        service_id = (env.get("AO_SERVICE_ID") or "").strip()
        hmac_secret = env.get("AO_HMAC_SECRET") or ""
        missing = []
        if not service_id:
            missing.append("AO_SERVICE_ID")
        if not hmac_secret:
            missing.append("AO_HMAC_SECRET")
        if missing:
            raise ConfigError("Missing required environment variables: " + ", ".join(missing))
        if len(hmac_secret) < 16:
            raise ConfigError("AO_HMAC_SECRET must be at least 16 characters")

        llm_provider = (env.get("LLM_PROVIDER") or "mock").strip().lower()
        if llm_provider not in {"mock", "openai"}:
            raise ConfigError("LLM_PROVIDER must be one of: mock, openai")
        openai_api_key = env.get("OPENAI_API_KEY") or ""
        openai_model = (env.get("OPENAI_MODEL") or "").strip()
        if llm_provider == "openai":
            missing_openai = []
            if not openai_api_key:
                missing_openai.append("OPENAI_API_KEY")
            if not openai_model:
                missing_openai.append("OPENAI_MODEL")
            if missing_openai:
                raise ConfigError("Missing required environment variables: " + ", ".join(missing_openai))

        try:
            callback_enabled = _parse_bool(env.get("CALLBACK_ENABLED"), False)
        except ValueError as exc:
            raise ConfigError("CALLBACK_ENABLED must be a boolean") from exc

        return cls(
            service_id=service_id,
            hmac_secret=hmac_secret,
            java_service_id=(env.get("AO_JAVA_SERVICE_ID") or cls.java_service_id).strip(),
            agent_base=(env.get("AGENT_BASE") or cls.agent_base).strip(),
            ao_internal_base=(env.get("AO_INTERNAL_BASE") or cls.ao_internal_base).strip(),
            llm_provider=llm_provider,
            openai_api_key=openai_api_key,
            openai_model=openai_model,
            callback_enabled=callback_enabled,
            max_concurrent_runs=_parse_int(
                env.get("AGENT_MAX_CONCURRENT_RUNS"), 2, minimum=1, name="AGENT_MAX_CONCURRENT_RUNS"
            ),
            max_steps_per_run=_parse_int(
                env.get("AGENT_MAX_STEPS_PER_RUN"), 40, minimum=1, name="AGENT_MAX_STEPS_PER_RUN"
            ),
            max_tool_calls_per_run=_parse_int(
                env.get("AGENT_MAX_TOOL_CALLS_PER_RUN"), 8, minimum=0, name="AGENT_MAX_TOOL_CALLS_PER_RUN"
            ),
            hmac_timestamp_tolerance_seconds=_parse_int(
                env.get("AGENT_HMAC_TOLERANCE_SECONDS"), 300, minimum=1, name="AGENT_HMAC_TOLERANCE_SECONDS"
            ),
            run_start_timeout_seconds=_parse_int(
                env.get("AGENT_RUN_START_TIMEOUT_SECONDS"), 120, minimum=1, name="AGENT_RUN_START_TIMEOUT_SECONDS"
            ),
            tool_timeout_seconds=_parse_int(
                env.get("AGENT_TOOL_TIMEOUT_SECONDS"), 60, minimum=1, name="AGENT_TOOL_TIMEOUT_SECONDS"
            ),
            callback_timeout_seconds=_parse_int(
                env.get("AGENT_CALLBACK_TIMEOUT_SECONDS"), 30, minimum=1, name="AGENT_CALLBACK_TIMEOUT_SECONDS"
            ),
            log_level=(env.get("LOG_LEVEL") or "INFO").strip().upper(),
            environment=(env.get("AGENT_ENVIRONMENT") or "local").strip(),
        )
