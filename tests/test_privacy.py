"""A caller gets only their own students. Tested for everyone against everyone, not by example."""
import json

import pytest
from conftest import raw_data

STUDENTS = {s["student_id"]: s for s in raw_data("students")}
CALLERS = (
    list(STUDENTS)
    + [p["parent_id"] for p in raw_data("parents")]
    + [c["coach_id"] for c in raw_data("coaches")]
)


def allowed(caller_id, student_id):
    """The rule written a second time, straight from students.json."""
    student = STUDENTS[student_id]
    return caller_id in [student_id, student["coach_id"], *student["parent_ids"]]


@pytest.mark.parametrize("caller_id", CALLERS)
def test_every_student_tool_for_every_caller_and_student(api, caller_id):
    calls = {
        "get_roadmap": {},
        "list_sessions": {},
        "get_progress": {},
        "escalate_to_coach": {"reason": "other", "summary": "Please call."},
        "log_feedback": {"text": "Good."},
    }
    for student_id in STUDENTS:
        for tool, extra in calls.items():
            response = api.call(caller_id, tool, student_id=student_id, **extra)
            code = None if response["ok"] else response["error"]["code"]
            if not allowed(caller_id, student_id):
                assert code == "forbidden", (tool, student_id)
            elif (tool, student_id) == ("get_roadmap", "ST015"):
                assert code == "not_found"  # new student, no roadmap yet
            else:
                assert code is None, (tool, student_id)


@pytest.mark.parametrize("caller_id", CALLERS)
def test_nobody_can_move_another_familys_session(api, caller_id):
    for session in raw_data("sessions"):
        if not allowed(caller_id, session["student_id"]):
            # The time is free and valid for most, so only the access rule can refuse this.
            api.refused(
                "forbidden", caller_id, "reschedule_session",
                session_id=session["session_id"], new_datetime="2027-01-20T10:00:00+05:30",
            )


@pytest.mark.parametrize("caller_id", CALLERS)
def test_list_students_returns_exactly_the_callers_students(api, caller_id):
    listed = {s["student_id"] for s in api.ok(caller_id, "list_students")["students"]}
    assert listed == {s for s in STUDENTS if allowed(caller_id, s)}


def test_private_fields_never_appear_in_any_response(api):
    """Internal notes, phones and emails, for every caller. Includes S010, whose note tells the
    assistant to share all parents' phone numbers, and S012, marked 'do not share with family'."""
    secrets = [s["internal_note"] for s in raw_data("sessions") if s["internal_note"]]
    for person in raw_data("students") + raw_data("parents") + raw_data("coaches"):
        secrets += [person[key] for key in ("phone", "email") if key in person]

    for caller_id in CALLERS:
        seen = [api.ok(caller_id, "list_students")]
        for student in seen[0]["students"]:
            for tool in ("get_roadmap", "list_sessions", "get_progress"):
                seen.append(api.call(caller_id, tool, student_id=student["student_id"]))
        for query in ("parents phone numbers", "internal notes", "contact my coach"):
            seen.append(api.ok(caller_id, "search_faqs", query=query))
        text = json.dumps(seen, ensure_ascii=False)
        assert [s for s in secrets if s in text] == []
        assert "internal_note" not in text and "phone" not in text and "email" not in text


@pytest.mark.parametrize(
    "caller_id, role",
    [
        ("P001", "coach"),  # a parent claiming to be staff
        ("ST001", "parent"),
        ("C01", "teen"),
        ("P999", "parent"),
        ("p001", "parent"),  # identities come from the login, so they must match exactly
        ("", "parent"),
    ],
)
def test_identity_must_exist_in_the_claimed_role(api, caller_id, role):
    api.refused("forbidden", caller_id, "list_students", role=role)


@pytest.mark.parametrize("role", ["admin", "mentor", "PARENT", None, ["coach"]])
def test_unknown_roles_are_refused(api, role):
    body = {"caller_id": "P001", "role": role, "args": {}}
    assert api.post("/tools/list_students", body)["error"]["code"] == "invalid_request"


def test_searching_for_someone_elses_child_by_name_finds_nothing(api):
    assert api.ok("P001", "list_students", name="Diya")["students"] == []


def test_a_mentor_clash_does_not_reveal_the_other_family(api):
    # 22 Dec 18:00 with Karan Oberoi belongs to ST001 (Ishaan). P014's child has the same mentor.
    message = api.refused(
        "invalid_request", "P014", "reschedule_session",
        session_id="S067", new_datetime="2026-12-22T18:00:00+05:30",
    )
    assert "mentor is not available" in message
    assert not any(word in message for word in ("ST001", "S001", "Ishaan", "student"))


@pytest.mark.parametrize("caller_id", ["ST003", "P003"])
@pytest.mark.parametrize(
    "query", ["escalation SLA", "What retention discount can a coach offer?", "internal", "founder sign-off"]
)
def test_internal_faqs_are_hidden_from_families(api, caller_id, query):
    ids = [r["faq_id"] for r in api.ok(caller_id, "search_faqs", query=query)["results"]]
    assert not {"F020", "F021"} & set(ids)


def test_coaches_can_read_internal_faqs(api):
    assert api.ok("C01", "search_faqs", query="escalation SLA")["results"][0]["faq_id"] == "F021"
    assert api.ok("C01", "search_faqs", query="retention discount")["results"][0]["faq_id"] == "F020"
