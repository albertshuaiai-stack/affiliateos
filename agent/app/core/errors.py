"""Error taxonomy for the Agent Service.

Two layers (design chapter 07 §4.2 / 10 §2.2):

* `ApiError` -> stable HTTP code returned to the Java caller. Messages are
  generic and never echo payload values, prompts, secrets or stack traces.
* `RunFailure` -> internal run-level failure classification used to decide
  whether a run ends FAILED vs TIMED_OUT / CANCELLED.
"""

from __future__ import annotations


class ApiError(Exception):
    def __init__(self, status_code: int, code: str, message: str = "Request failed") -> None:
        super().__init__(message)
        self.status_code = status_code
        self.code = code
        self.message = message


class ModelProviderError(Exception):
    """Raised by a model gateway. `code` is a stable run error code."""

    def __init__(self, code: str, message: str = "Model provider error") -> None:
        super().__init__(message)
        self.code = code
        self.message = message


class RunCancelled(Exception):
    """Internal signal: the run was cancelled cooperatively at a safe point."""


class RunLimitExceeded(Exception):
    """Internal signal: a run exceeded a hard limit (steps/tool calls/tokens)."""

    def __init__(self, message: str = "Run limit exceeded") -> None:
        super().__init__(message)
        self.code = "AGENT_LIMIT_EXCEEDED"


class ValidationRejected(Exception):
    """Model output failed strict schema validation (pre-check, fail fast)."""

    def __init__(self, code: str = "SCHEMA_INVALID", message: str = "Model output invalid") -> None:
        super().__init__(message)
        self.code = code
        self.message = message
