from __future__ import annotations

import hashlib
import time

import pytest

from app.core.signing import (
    HEADER_NONCE,
    HEADER_SERVICE,
    HEADER_SIGNATURE,
    HEADER_TIMESTAMP,
    InMemoryNonceStore,
    SignatureError,
    canonical_signing_string,
    compute_signature,
    verify_request,
)

from conftest import SECRET, SERVICE_ID

NONCE = "0123456789abcdef0123456789abcdef"
PATH = "/internal/v1/agent-runs/run-1/callback"
BODY = b'{"a":1}'


def _headers(timestamp: str = "1767200000", nonce: str = NONCE, signature: str | None = None) -> dict[str, str]:
    signature = signature or compute_signature(
        SECRET,
        service_id=SERVICE_ID,
        timestamp=timestamp,
        nonce=nonce,
        method="POST",
        path=PATH,
        body=BODY,
    )
    return {
        HEADER_SERVICE: SERVICE_ID,
        HEADER_TIMESTAMP: timestamp,
        HEADER_NONCE: nonce,
        HEADER_SIGNATURE: signature,
    }


def test_fixed_vector_matches_documented_canonical_form() -> None:
    canonical = canonical_signing_string(
        service_id=SERVICE_ID,
        timestamp="1767200000",
        nonce=NONCE,
        method="POST",
        path=PATH,
        body=BODY,
    )
    assert canonical == (
        "affiliateos-java|1767200000|0123456789abcdef0123456789abcdef|POST|"
        "/internal/v1/agent-runs/run-1/callback|"
        + hashlib.sha256(BODY).hexdigest()
    )
    assert compute_signature(
        "test-secret-value-0123456789",
        service_id=SERVICE_ID,
        timestamp="1767200000",
        nonce=NONCE,
        method="POST",
        path=PATH,
        body=BODY,
    ) == "69e9e7f5f41c97264ee763ed47ae4089f7930ae8ccc24a1abeb41edb319dcc7c"


def test_cross_language_fixed_vector_matches_java_client() -> None:
    """Same vector as HttpAgentRuntimeClientTests.fixedCrossLanguageVectorMatchesPythonSigning (P2-3)."""
    signature = compute_signature(
        "test-secret-value-0123456789",
        service_id="affiliateos-java",
        timestamp="1798700000",
        nonce="0123456789abcdef0123456789abcdef",
        method="POST",
        path="/internal/v1/runs",
        body=b'{"a":1}',
    )
    assert signature == "e552e1b2563a88d05d9977e531c025d3085dcf69ccdfcc70bbb74df5cd3257ef"


def test_valid_request_verifies() -> None:
    verified = verify_request(
        secret=SECRET,
        headers=_headers(),
        method="POST",
        path=PATH,
        body=BODY,
        nonce_store=InMemoryNonceStore(),
        now=1767200000,
        expected_service_id=SERVICE_ID,
    )
    assert verified.service_id == SERVICE_ID
    assert verified.nonce == NONCE


def test_body_or_path_change_invalidates_signature() -> None:
    nonce_store = InMemoryNonceStore()
    with pytest.raises(SignatureError) as excinfo:
        verify_request(
            secret=SECRET,
            headers=_headers(),
            method="POST",
            path=PATH,
            body=b'{"a":2}',
            nonce_store=nonce_store,
            now=1767200000,
        )
    assert excinfo.value.code == "BAD_SIGNATURE"

    with pytest.raises(SignatureError) as excinfo:
        verify_request(
            secret=SECRET,
            headers=_headers(),
            method="POST",
            path="/internal/v1/agent-runs/run-2/callback",
            body=BODY,
            nonce_store=nonce_store,
            now=1767200000,
        )
    assert excinfo.value.code == "BAD_SIGNATURE"


def test_missing_headers_rejected() -> None:
    with pytest.raises(SignatureError) as excinfo:
        verify_request(
            secret=SECRET,
            headers={},
            method="POST",
            path=PATH,
            body=BODY,
            nonce_store=InMemoryNonceStore(),
            now=1767200000,
        )
    assert excinfo.value.code == "MISSING_SIGNATURE"


def test_stale_timestamp_rejected() -> None:
    now = 1767200000
    with pytest.raises(SignatureError) as excinfo:
        verify_request(
            secret=SECRET,
            headers=_headers(timestamp=str(now - 301)),
            method="POST",
            path=PATH,
            body=BODY,
            nonce_store=InMemoryNonceStore(),
            now=now,
        )
    assert excinfo.value.code == "STALE_TIMESTAMP"


def test_nonce_replay_rejected() -> None:
    store = InMemoryNonceStore()
    now = 1767200000
    verify_request(
        secret=SECRET, headers=_headers(), method="POST", path=PATH, body=BODY,
        nonce_store=store, now=now, expected_service_id=SERVICE_ID,
    )
    with pytest.raises(SignatureError) as excinfo:
        verify_request(
            secret=SECRET, headers=_headers(), method="POST", path=PATH, body=BODY,
            nonce_store=store, now=now, expected_service_id=SERVICE_ID,
        )
    assert excinfo.value.code == "NONCE_REPLAY"


def test_invalid_signature_does_not_consume_nonce() -> None:
    store = InMemoryNonceStore()
    now = 1767200000
    bad = _headers(signature="0" * 64)
    with pytest.raises(SignatureError):
        verify_request(
            secret=SECRET, headers=bad, method="POST", path=PATH, body=BODY,
            nonce_store=store, now=now,
        )
    # The same nonce is still usable for a properly signed request.
    verify_request(
        secret=SECRET, headers=_headers(), method="POST", path=PATH, body=BODY,
        nonce_store=store, now=now,
    )


def test_wrong_service_identity_rejected() -> None:
    with pytest.raises(SignatureError) as excinfo:
        verify_request(
            secret=SECRET, headers=_headers(), method="POST", path=PATH, body=BODY,
            nonce_store=InMemoryNonceStore(), now=1767200000, expected_service_id="another-service",
        )
    assert excinfo.value.code == "SERVICE_MISMATCH"


def test_nonce_store_expires_entries() -> None:
    store = InMemoryNonceStore()
    assert store.remember("n1", 1000.0, 1010.0) is True
    assert store.remember("n1", 1001.0, 1010.0) is False
    assert store.remember("n1", 1011.0, 1020.0) is True


def test_verify_uses_wall_clock_by_default() -> None:
    timestamp = str(int(time.time()))
    signature = compute_signature(
        SECRET, service_id=SERVICE_ID, timestamp=timestamp, nonce=NONCE,
        method="GET", path="/internal/v1/runs/r1", body=b"",
    )
    headers = {
        HEADER_SERVICE: SERVICE_ID,
        HEADER_TIMESTAMP: timestamp,
        HEADER_NONCE: NONCE,
        HEADER_SIGNATURE: signature,
    }
    verify_request(
        secret=SECRET, headers=headers, method="GET", path="/internal/v1/runs/r1", body=b"",
        nonce_store=InMemoryNonceStore(), expected_service_id=SERVICE_ID,
    )
