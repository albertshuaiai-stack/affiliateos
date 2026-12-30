"""HMAC-SHA256 service authentication shared with the Java side.

Canonical form (4.8 §7.1):

    X-AO-Service-Id | X-AO-Timestamp | X-AO-Nonce | METHOD | path | sha256(body) hex
    X-AO-Signature = hex(hmac_sha256(secret, canonical))

Timestamps are accepted within a configurable tolerance (default ±300s).
Nonces are single-use within the tolerance window; the store is fail-closed
(if it cannot remember the nonce the request is rejected).
"""

from __future__ import annotations

import hashlib
import hmac
import threading
import time
from dataclasses import dataclass
from typing import Mapping, Protocol

HEADER_SERVICE = "X-AO-Service-Id"
HEADER_TIMESTAMP = "X-AO-Timestamp"
HEADER_NONCE = "X-AO-Nonce"
HEADER_SIGNATURE = "X-AO-Signature"
HEADER_IDEMPOTENCY = "Idempotency-Key"

_REQUIRED_HEADERS = (HEADER_SERVICE, HEADER_TIMESTAMP, HEADER_NONCE, HEADER_SIGNATURE)


class SignatureError(Exception):
    """Authentication failure. `code` is stable; `detail` is safe to return."""

    def __init__(self, code: str, detail: str = "Service authentication failed"):
        super().__init__(detail)
        self.code = code
        self.detail = detail


def sha256_hex(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def canonical_signing_string(
    *,
    service_id: str,
    timestamp: str,
    nonce: str,
    method: str,
    path: str,
    body: bytes,
) -> str:
    return "|".join(
        (service_id, str(timestamp), nonce, method.upper(), path, sha256_hex(body))
    )


def compute_signature(
    secret: str,
    *,
    service_id: str,
    timestamp: str,
    nonce: str,
    method: str,
    path: str,
    body: bytes,
) -> str:
    message = canonical_signing_string(
        service_id=service_id,
        timestamp=timestamp,
        nonce=nonce,
        method=method,
        path=path,
        body=body,
    )
    return hmac.new(secret.encode("utf-8"), message.encode("utf-8"), hashlib.sha256).hexdigest()


class NonceStore(Protocol):
    def remember(self, nonce: str, now: float, expires_at: float) -> bool:
        """Return True if the nonce is new (now recorded), False on replay."""


class InMemoryNonceStore:
    """Process-local single-use nonce store.

    Sufficient for the skeleton and single-instance deployments. Production
    multi-instance deployments must back this with Redis (fail-closed); the
    protocol keeps that swap local to app wiring. `now` is passed by the
    caller (the same clock used for timestamp validation) so injected clocks
    behave consistently.
    """

    def __init__(self) -> None:
        self._seen: dict[str, float] = {}
        self._lock = threading.Lock()

    def remember(self, nonce: str, now: float, expires_at: float) -> bool:
        with self._lock:
            expired = [key for key, expiry in self._seen.items() if expiry <= now]
            for key in expired:
                del self._seen[key]
            if nonce in self._seen:
                return False
            self._seen[nonce] = expires_at
            return True


@dataclass(frozen=True)
class VerifiedRequest:
    service_id: str
    timestamp: int
    nonce: str


def _header(headers: Mapping[str, str], name: str) -> str | None:
    # Starlette Headers are case-insensitive; plain dicts (e.g. tests) may not be.
    value = headers.get(name)
    if value is not None:
        return value
    lowered = name.lower()
    for key, candidate in headers.items():
        if key.lower() == lowered:
            return candidate
    return None


def verify_request(
    *,
    secret: str,
    headers: Mapping[str, str],
    method: str,
    path: str,
    body: bytes,
    nonce_store: NonceStore,
    now: float | None = None,
    tolerance_seconds: int = 300,
    expected_service_id: str | None = None,
) -> VerifiedRequest:
    values = {name: _header(headers, name) for name in _REQUIRED_HEADERS}
    if any(not value for value in values.values()):
        raise SignatureError("MISSING_SIGNATURE", "Missing service authentication headers")

    service_id = values[HEADER_SERVICE] or ""
    timestamp_raw = values[HEADER_TIMESTAMP] or ""
    nonce = values[HEADER_NONCE] or ""
    signature = values[HEADER_SIGNATURE] or ""

    try:
        timestamp = int(timestamp_raw)
    except ValueError as exc:
        raise SignatureError("INVALID_TIMESTAMP", "Invalid service timestamp") from exc
    if len(nonce) < 16 or len(nonce) > 128:
        raise SignatureError("INVALID_NONCE", "Invalid service nonce")
    if len(signature) != 64 or any(ch not in "0123456789abcdefABCDEF" for ch in signature):
        raise SignatureError("BAD_SIGNATURE", "Invalid service signature")

    current = time.time() if now is None else now
    if abs(current - timestamp) > tolerance_seconds:
        raise SignatureError("STALE_TIMESTAMP", "Service timestamp outside tolerance window")

    if expected_service_id is not None and service_id != expected_service_id:
        raise SignatureError("SERVICE_MISMATCH", "Unexpected service identity")

    expected = compute_signature(
        secret,
        service_id=service_id,
        timestamp=timestamp_raw,
        nonce=nonce,
        method=method,
        path=path,
        body=body,
    )
    if not hmac.compare_digest(expected, signature.lower()):
        raise SignatureError("BAD_SIGNATURE", "Invalid service signature")

    # Record the nonce only after the signature is proven valid (no cache poisoning).
    if not nonce_store.remember(nonce, current, timestamp + tolerance_seconds + 1):
        raise SignatureError("NONCE_REPLAY", "Service nonce has already been used")

    return VerifiedRequest(service_id=service_id, timestamp=timestamp, nonce=nonce)
