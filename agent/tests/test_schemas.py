from __future__ import annotations

import pytest
from pydantic import ValidationError

from app.schemas.runs import CallbackPayload, Proposal, RunStartRequest, ToolSpec


def test_run_start_accepts_camel_case_aliases() -> None:
    request = RunStartRequest(
        runId="r1",
        taskId="t1",
        workspaceId="w1",
        agentVersionId="v1",
        model="m1",
        timeoutSeconds=30,
    )
    assert request.run_id == "r1"
    assert request.timeout_seconds == 30


def test_run_start_rejects_unknown_fields() -> None:
    with pytest.raises(ValidationError):
        RunStartRequest(
            runId="r1", taskId="t1", workspaceId="w1", agentVersionId="v1", model="m1",
            status="RUNNING",
        )


def test_timeout_bounds_enforced() -> None:
    with pytest.raises(ValidationError):
        RunStartRequest(runId="r1", taskId="t1", workspaceId="w1", agentVersionId="v1", model="m1", timeoutSeconds=10)
    with pytest.raises(ValidationError):
        RunStartRequest(runId="r1", taskId="t1", workspaceId="w1", agentVersionId="v1", model="m1", timeoutSeconds=3601)


def test_tool_spec_allows_only_run_safe_classes() -> None:
    assert ToolSpec(code="analytics.get_overview", operationClass="READ").operation_class.value == "READ"
    assert ToolSpec(code="content.create_draft_version", operationClass="PREPARE").operation_class.value == "PREPARE"
    for forbidden in ("HIGH_RISK_WRITE", "FINANCIAL_ACTION"):
        with pytest.raises(ValidationError):
            ToolSpec(code="campaign.update_budget", operationClass=forbidden)


def test_tool_code_pattern() -> None:
    with pytest.raises(ValidationError):
        ToolSpec(code="Not a code")


def test_proposal_forbids_model_controlled_status_fields() -> None:
    with pytest.raises(ValidationError):
        Proposal(
            actionType="campaign.budget.update",
            target={"type": "CAMPAIGN", "id": "c1"},
            params={"newBudget": "100.000000"},
            objective="raise budget",
            approvalStatus="APPROVED",
        )
    with pytest.raises(ValidationError):
        Proposal(
            actionType="campaign.budget.update",
            target={"type": "CAMPAIGN", "id": "c1"},
            params={"newBudget": "100.000000"},
            objective="raise budget",
            riskLevel="LOW",
        )


def test_proposal_confidence_bounds() -> None:
    with pytest.raises(ValidationError):
        Proposal(
            actionType="campaign.budget.update",
            target={"type": "CAMPAIGN", "id": "c1"},
            params={},
            objective="x",
            confidence=1.5,
        )


def test_callback_status_enum() -> None:
    with pytest.raises(ValidationError):
        CallbackPayload(status="DONE")
    payload = CallbackPayload(status="FAILED", errorCode="MODEL_PROVIDER_ERROR")
    assert payload.error_code == "MODEL_PROVIDER_ERROR"
