from __future__ import annotations

from pathlib import Path

from fastapi.testclient import TestClient

from app.clients.openai_client import MockModelGateway
from app.core.config import Settings
from app.main import create_app
from app.orchestration.callback import RecordingCallbackSink

AGENT_ROOT = Path(__file__).resolve().parents[1]
DATABASE_NEEDLES = ("psycopg", "sqlalchemy", "asyncpg", "pg8000", "pymysql", "mysqlclient", "pymongo")


def test_requirements_have_no_database_drivers() -> None:
    text = (AGENT_ROOT / "requirements.txt").read_text(encoding="utf-8").lower()
    for needle in DATABASE_NEEDLES:
        assert needle not in text, needle


def test_env_example_has_no_database_configuration() -> None:
    text = (AGENT_ROOT / ".env.example").read_text(encoding="utf-8").lower()
    for needle in ("database_url", "db_host", "db_password", "pgpassword", "postgresql://", "jdbc:"):
        assert needle not in text, needle


def test_app_code_never_imports_database_modules() -> None:
    for path in (AGENT_ROOT / "app").rglob("*.py"):
        source = path.read_text(encoding="utf-8").lower()
        for needle in DATABASE_NEEDLES:
            assert needle not in source, f"{path} mentions {needle}"


def test_internal_route_surface_is_minimal(settings: Settings) -> None:
    app = create_app(settings, model_gateway=MockModelGateway(), callback_sink=RecordingCallbackSink())
    # Use the OpenAPI schema: newer FastAPI keeps included routers as lazy
    # wrapper objects in app.routes, so route.path inspection is version-bound.
    paths = set(app.openapi()["paths"].keys())
    assert {
        "/internal/v1/runs",
        "/internal/v1/runs/{run_id}",
        "/internal/v1/runs/{run_id}/pause",
        "/internal/v1/runs/{run_id}/resume",
        "/internal/v1/runs/{run_id}/cancel",
    } <= paths
    # Python exposes no tool execution, approval or decision endpoint.
    assert not any(
        "tool-calls" in path or "approval" in path or "decision" in path for path in paths
    )


def test_internal_api_requires_hmac_by_default(settings: Settings) -> None:
    app = create_app(settings, model_gateway=MockModelGateway(), callback_sink=RecordingCallbackSink())
    with TestClient(app) as client:
        assert client.get("/internal/v1/runs/run-1").status_code == 401
        assert client.post("/internal/v1/runs", json={}).status_code == 401
