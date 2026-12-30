from __future__ import annotations

import pytest

from app.core.config import ConfigError, Settings

from conftest import SECRET, make_settings


def test_missing_required_env_lists_names_only() -> None:
    with pytest.raises(ConfigError) as excinfo:
        Settings.from_env({})
    message = str(excinfo.value)
    assert "AO_SERVICE_ID" in message
    assert "AO_HMAC_SECRET" in message


def test_short_hmac_secret_rejected() -> None:
    with pytest.raises(ConfigError):
        Settings.from_env({"AO_SERVICE_ID": "svc", "AO_HMAC_SECRET": "short"})


def test_invalid_provider_rejected() -> None:
    with pytest.raises(ConfigError):
        Settings.from_env(
            {"AO_SERVICE_ID": "svc", "AO_HMAC_SECRET": SECRET, "LLM_PROVIDER": "self-hosted"}
        )


def test_openai_provider_requires_key_and_model() -> None:
    with pytest.raises(ConfigError) as excinfo:
        Settings.from_env({"AO_SERVICE_ID": "svc", "AO_HMAC_SECRET": SECRET, "LLM_PROVIDER": "openai"})
    message = str(excinfo.value)
    assert "OPENAI_API_KEY" in message
    assert "OPENAI_MODEL" in message


def test_defaults_are_offline_and_safe() -> None:
    settings = Settings.from_env({"AO_SERVICE_ID": "svc", "AO_HMAC_SECRET": SECRET})
    assert settings.llm_provider == "mock"
    assert settings.callback_enabled is False
    assert settings.max_concurrent_runs == 2
    assert settings.hmac_timestamp_tolerance_seconds == 300
    assert settings.java_service_id == "affiliateos-java"
    assert settings.readiness_problems() == []


def test_invalid_integer_and_boolean_rejected() -> None:
    with pytest.raises(ConfigError):
        make_settings(AGENT_MAX_CONCURRENT_RUNS="0")
    with pytest.raises(ConfigError):
        make_settings(AGENT_MAX_CONCURRENT_RUNS="two")
    with pytest.raises(ConfigError):
        make_settings(CALLBACK_ENABLED="maybe")


def test_readiness_never_exposes_secret() -> None:
    settings = make_settings()
    assert SECRET not in str(settings.readiness_problems())

    broken = make_settings(LLM_PROVIDER="openai", OPENAI_API_KEY="test-only-placeholder", OPENAI_MODEL="m")
    problems = str(broken.readiness_problems())
    assert "test-only-placeholder" not in problems
    assert "llm_provider_not_wired" in problems
