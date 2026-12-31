"""FastAPI application for the AffiliateOS Agent Service.

Run with:  uvicorn --factory app.main:create_app

Configuration is validated at startup from environment variables; missing
required variables fail fast (ConfigError). Health endpoints:
  GET /healthz  liveness
  GET /health   alias of /healthz
  GET /readyz   config / dependency readiness (503 + names-only problems)
"""

from __future__ import annotations

import logging

from fastapi import FastAPI, Request, Response
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from .api.internal import router as internal_router
from .clients.affiliateos_client import AffiliateOSClient
from .clients.openai_client import ModelGateway, build_model_gateway
from .core.config import Settings
from .core.errors import ApiError
from .core.signing import InMemoryNonceStore
from .orchestration.callback import AffiliateOSCallbackSink, CallbackSink, LoggingCallbackSink
from .orchestration.run_manager import RunManager
from .tools.gateway import JavaToolGateway, ToolGateway

logger = logging.getLogger(__name__)


def create_app(
    settings: Settings | None = None,
    *,
    model_gateway: ModelGateway | None = None,
    callback_sink: CallbackSink | None = None,
    tool_gateway: ToolGateway | None = None,
) -> FastAPI:
    settings = settings or Settings.from_env()
    logging.basicConfig(
        level=getattr(logging, settings.log_level, logging.INFO),
        format="%(asctime)s %(levelname)s %(name)s %(message)s",
    )

    app = FastAPI(
        title="AffiliateOS Agent Service",
        version="0.1.0",
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
    )
    app.state.settings = settings
    app.state.nonce_store = InMemoryNonceStore()

    java_client: AffiliateOSClient | None = None
    if callback_sink is None or tool_gateway is None:
        java_client = AffiliateOSClient(
            base_url=settings.ao_internal_base,
            service_id=settings.service_id,
            hmac_secret=settings.hmac_secret,
            timeout_seconds=max(settings.callback_timeout_seconds, settings.tool_timeout_seconds),
        )
    if callback_sink is None:
        if settings.callback_enabled and java_client is not None:
            callback_sink = AffiliateOSCallbackSink(java_client)
        else:
            callback_sink = LoggingCallbackSink()
    if tool_gateway is None:
        tool_gateway = JavaToolGateway(java_client)

    app.state.run_manager = RunManager(
        settings,
        model_gateway or build_model_gateway(settings),
        callback_sink,
        tool_gateway=tool_gateway,
    )

    @app.middleware("http")
    async def no_store(request: Request, call_next):
        response = await call_next(request)
        response.headers["Cache-Control"] = "no-store"
        return response

    @app.exception_handler(ApiError)
    async def api_error_handler(_request: Request, exc: ApiError) -> JSONResponse:
        return JSONResponse(
            status_code=exc.status_code,
            content={"code": exc.code, "message": exc.message},
        )

    @app.exception_handler(RequestValidationError)
    async def validation_error_handler(_request: Request, exc: RequestValidationError) -> JSONResponse:
        fields = sorted(
            {
                ".".join(str(part) for part in error.get("loc", ())[1:]) or "body"
                for error in exc.errors()
            }
        )
        return JSONResponse(
            status_code=400,
            content={"code": "VALIDATION_FAILED", "message": "Invalid request payload", "fields": fields},
        )

    @app.exception_handler(Exception)
    async def unhandled_error_handler(_request: Request, _exc: Exception) -> JSONResponse:
        return JSONResponse(
            status_code=500,
            content={"code": "INTERNAL_SERVER_ERROR", "message": "Internal error"},
        )

    @app.get("/healthz")
    async def healthz() -> dict[str, str]:
        return {"status": "ok", "service": "affiliateos-agent"}

    @app.get("/health")
    async def health_alias() -> dict[str, str]:
        return {"status": "ok", "service": "affiliateos-agent"}

    @app.get("/readyz")
    async def readyz(response: Response) -> dict[str, object]:
        problems = settings.readiness_problems()
        if problems:
            response.status_code = 503
            return {"status": "not_ready", "problems": problems}
        return {"status": "ready", "llmProvider": settings.llm_provider}

    app.include_router(internal_router)
    return app
