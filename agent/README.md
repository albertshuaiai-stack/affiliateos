# AffiliateOS Python AI Agent Service (`agent/`)

Design: `docs/design/2026-12-30_07_Python_AI_Agent_服务_设计.md` (chapter 07) +
`2026-12-29_4.8_AI_Agent_Platform_设计_v1.md` (owner of the contract).
**Status: skeleton (4.8.5 groundwork). Phase A / early Phase B; no real LLM calls.**

## What this service is

An internal, stateless service that performs **model calls and run
orchestration only**. Java is the control centre: permissions, task/run state,
approvals, audit and all business writes live in Java.

Hard boundaries enforced by code and tests here:

- **No database credentials, no DB driver, no DB connection** — the only data
  access is the Java internal API (HMAC signed).
- **Tool calls only through the Java gateway** (`/internal/v1/agent-runs/{runId}/tool-calls`);
  no local business implementation. `HIGH_RISK_WRITE` / `FINANCIAL_ACTION`
  tool-calls never reach this service and are rejected by the Java gateway.
- **No approval / Decision creation** — write intents may only be returned as
  `proposals[]` in the run callback; Java validates and creates Decisions.
- **No real paid LLM calls in tests/CI** — the default provider is `mock`.

## Layout

```
agent/
├── app/
│   ├── main.py                     FastAPI factory + /healthz /health /readyz
│   ├── api/internal.py             /internal/v1/runs (+ pause/resume/cancel)
│   ├── core/                       env config, HMAC signing, error taxonomy
│   ├── schemas/runs.py             strict Pydantic models (extra="forbid")
│   ├── orchestration/              in-memory run manager + callback sinks
│   ├── clients/openai_client.py    model gateway boundary (mock default; openai stub)
│   ├── clients/affiliateos_client.py  signed Java internal API client
│   ├── tools/gateway.py            tool gateway client (delegates to Java)
│   └── prompts/                    non-authoritative notes/fixtures only
└── tests/                          pytest, fully offline
```

## Run locally

```bash
cd agent
python3 -m venv .venv --without-pip   # WSL python3.12 has no ensurepip; bootstrap pip once
curl -sS https://bootstrap.pypa.io/get-pip.py -o /tmp/get-pip.py
.venv/bin/python /tmp/get-pip.py
.venv/bin/python -m pip install -r requirements-dev.txt
.venv/bin/python -m pytest
.venv/bin/uvicorn --factory app.main:create_app --host 127.0.0.1 --port 8081
```

Configuration comes from environment variables only; see `.env.example`.

## Endpoints

| Method | Path | Notes |
|---|---|---|
| GET | `/healthz` | liveness (`/health` is an alias) |
| GET | `/readyz` | config/dependency readiness; 503 + names-only problems |
| POST | `/internal/v1/runs` | HMAC + `Idempotency-Key`; starts/continues a run (202) |
| GET | `/internal/v1/runs/{runId}` | run status/result/usage/steps |
| POST | `/internal/v1/runs/{runId}/pause` · `/resume` · `/cancel` | cooperative control |

All `/internal/v1/**` requests require `X-AO-Service-Id`, `X-AO-Timestamp`
(±300s), `X-AO-Nonce` (single-use), `X-AO-Signature`:

```
canonical = serviceId|timestamp|nonce|METHOD|path|sha256(body) hex
signature = hex(hmac_sha256(secret, canonical))
```

Nonces are single-use (in-memory store in the skeleton; production should use
a shared fail-closed store).

## Outbound (Python -> Java)

`AffiliateOSClient` signs callbacks/tool-calls/runtime-spec reads and sends
`Idempotency-Key`. Callback delivery over HTTP is off by default
(`CALLBACK_ENABLED=false`); tests use `RecordingCallbackSink` so nothing
leaves the process.

## Not in this step (tracked for 4.8.2+)

Control-plane API, outbox worker, tool gateway (Java side), tool-calling
loop, proposals handling / Decision creation, real OpenAI Responses adapter,
health/readiness metrics, streaming usage.
