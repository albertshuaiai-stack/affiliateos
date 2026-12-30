"""Internal API consumed by the Java side (HMAC service identity only).

Endpoint surface is deliberately small (4.8 §4.1 / 07 §4.2):
  POST /internal/v1/runs
  GET  /internal/v1/runs/{runId}
  POST /internal/v1/runs/{runId}/pause|resume|cancel

Authentication is checked before any payload parsing so unsigned requests are
always 401 even when their body is malformed. There is no tool execution,
approval, decision or database-backed endpoint here: Python cannot write
business data or create Decisions.
"""

from __future__ import annotations

from fastapi import APIRouter, Request
from pydantic import ValidationError

from ..core.errors import ApiError
from ..core.signing import HEADER_IDEMPOTENCY, SignatureError, verify_request
from ..schemas.runs import RunStartRequest, RunView

router = APIRouter(prefix="/internal/v1")


async def require_service_auth(request: Request) -> bytes:
    """Verify the Java service HMAC signature and return the raw body."""
    settings = request.app.state.settings
    body = await request.body()
    try:
        verify_request(
            secret=settings.hmac_secret,
            headers=request.headers,
            method=request.method,
            path=request.url.path,
            body=body,
            nonce_store=request.app.state.nonce_store,
            tolerance_seconds=settings.hmac_timestamp_tolerance_seconds,
            expected_service_id=settings.java_service_id,
        )
    except SignatureError as exc:
        raise ApiError(401, exc.code, exc.detail) from exc
    return body


@router.post("/runs", status_code=202, response_model=RunView)
async def start_run(request: Request) -> RunView:
    body = await require_service_auth(request)
    idempotency_key = request.headers.get(HEADER_IDEMPOTENCY)
    if not idempotency_key or len(idempotency_key) > 128:
        raise ApiError(400, "VALIDATION_FAILED", "Idempotency-Key header is required")
    try:
        payload = RunStartRequest.model_validate_json(body)
    except ValidationError as exc:
        fields = sorted(
            {
                ".".join(str(part) for part in error.get("loc", ())) or "body"
                for error in exc.errors()
            }
        )
        # Field paths only: never echo payload values, prompts or secrets.
        raise ApiError(
            400, "VALIDATION_FAILED", "Invalid request payload: " + ", ".join(fields[:20])
        ) from exc
    return request.app.state.run_manager.start(payload)


@router.get("/runs/{run_id}", response_model=RunView)
async def get_run(run_id: str, request: Request) -> RunView:
    await require_service_auth(request)
    view = request.app.state.run_manager.get(run_id)
    if view is None:
        raise ApiError(404, "RUN_NOT_FOUND", "Run not found")
    return view


@router.post("/runs/{run_id}/pause", response_model=RunView)
async def pause_run(run_id: str, request: Request) -> RunView:
    await require_service_auth(request)
    return request.app.state.run_manager.pause(run_id)


@router.post("/runs/{run_id}/resume", response_model=RunView)
async def resume_run(run_id: str, request: Request) -> RunView:
    await require_service_auth(request)
    return request.app.state.run_manager.resume(run_id)


@router.post("/runs/{run_id}/cancel", response_model=RunView)
async def cancel_run(run_id: str, request: Request) -> RunView:
    await require_service_auth(request)
    return request.app.state.run_manager.cancel(run_id)
