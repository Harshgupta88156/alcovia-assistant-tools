"""Malformed calls, and what GET /tools tells the model."""
import pytest
from conftest import raw_data


@pytest.mark.parametrize(
    "tool, args",
    [
        ("get_roadmap", {}),
        ("get_roadmap", {"student_id": None}),
        ("get_roadmap", {"student_id": 1}),
        ("get_roadmap", {"student_id": ["ST001", "ST002"]}),
        ("list_sessions", {"student_id": "ST001", "status": "completed"}),
        ("list_sessions", {"student_id": "ST001", "include_internal_notes": "true"}),
        ("get_progress", {"student_id": "ST001", "from": "01/11/2026"}),
        ("get_progress", {"student_id": "ST001", "to": "2026-02-30"}),
        ("get_progress", {"student_id": "ST001", "from": "2026-12-01", "to": "2026-11-01"}),
        ("search_faqs", {"query": " "}),
        ("reschedule_session", {"session_id": "S001"}),
    ],
)
def test_bad_arguments(api, tool, args):
    api.refused("invalid_request", "P001", tool, **args)


def test_unknown_ids_and_tools(api):
    api.refused("not_found", "P001", "get_roadmap", student_id="ST999")
    api.refused("not_found", "P001", "delete_student", student_id="ST001")


def test_optional_arguments_may_be_null_and_ids_may_be_lower_case(api):
    assert api.ok("P001", "list_sessions", student_id="st001", status=None)["sessions"]


@pytest.mark.parametrize("raw", [b"", b"not json", b"[]", b'"text"', b"\xff\xfe", b"{}"])
def test_body_that_is_not_a_valid_request(api, raw):
    status, body = api.http("POST", "/tools/list_students", raw)
    assert status == 200 and body["error"]["code"] == "invalid_request"


@pytest.mark.parametrize("args", [None, [], "ST001"])
def test_args_must_be_an_object(api, args):
    body = {"caller_id": "P001", "role": "parent", "args": args}
    assert api.post("/tools/list_students", body)["error"]["code"] == "invalid_request"


def test_catalog_describes_all_eight_tools(api):
    _, tools = api.http("GET", "/tools")
    assert {t["name"] for t in tools} == {s["tool"] for s in raw_data("sample_calls")}
    for tool in tools:
        schema = tool["input_schema"]
        assert len(tool["description"]) > 100
        assert schema["additionalProperties"] is False
        assert set(schema["required"]) <= set(schema["properties"])
        assert all(p["description"] for p in schema["properties"].values())


def test_catalog_accepts_every_sample_call(api):
    _, tools = api.http("GET", "/tools")
    schemas = {t["name"]: t["input_schema"] for t in tools}
    for sample in raw_data("sample_calls"):
        args, schema = sample["request"]["args"], schemas[sample["tool"]]
        assert set(schema["required"]) <= set(args) <= set(schema["properties"])


def test_catalog_does_not_leak_internal_policy(api):
    text = str(api.http("GET", "/tools")[1]).lower()
    assert "retention" not in text and "working hours" not in text
