"""Escalations, feedback, the action log and reset. Restart is covered in StoreTest.java."""


def test_each_successful_action_is_one_log_line_with_who_and_what(api):
    api.move("P014", "S005", "2026-12-28T17:30:00+05:30")
    api.ok("P009", "escalate_to_coach", student_id="ST009", reason="mentor_change", summary="Clashes.")
    api.ok("ST010", "log_feedback", student_id="ST010", text="Too fast – ठीक नहीं")
    move, task, feedback = api.log()
    assert (move["tool"], move["caller_id"], move["student_id"]) == ("reschedule_session", "P014", "ST014")
    assert (move["details"]["old_start"], move["details"]["new_start"]) == ("2026-12-29T16:30:00+05:30", "2026-12-28T17:30:00+05:30")
    assert (task["details"]["coach_id"], task["details"]["summary"]) == ("C02", "Clashes.")
    assert feedback["details"]["text"] == "Too fast – ठीक नहीं"
    assert {a["at"] for a in (move, task, feedback)} == {"2026-12-21T10:00:00+05:30"}  # meta.json, not the clock


def test_reading_is_not_logged(api):
    api.ok("P001", "list_students")
    api.ok("P001", "list_sessions", student_id="ST001")
    assert api.log() == []


def test_task_goes_to_the_students_own_coach_and_ids_are_unique(api):
    tasks = [
        api.ok(parent, "escalate_to_coach", student_id=student, reason="other", summary="Call me.")["task"]
        for parent, student in [("P004", "ST005"), ("P004", "ST006"), ("P004", "ST006")]
    ]
    assert [t["coach_id"] for t in tasks] == ["C01", "C02", "C02"]  # siblings have different coaches
    assert len({t["task_id"] for t in tasks}) == 3


def test_caller_cannot_choose_the_coach(api):
    api.refused(
        "invalid_request", "P004", "escalate_to_coach",
        student_id="ST005", reason="other", summary="Call me.", coach_id="C03",
    )


def test_actions_need_real_content(api):
    api.refused("invalid_request", "P001", "escalate_to_coach", student_id="ST001", reason="other", summary="  ")
    api.refused("invalid_request", "P001", "escalate_to_coach", student_id="ST001", summary="Call me.")
    api.refused("invalid_request", "P001", "log_feedback", student_id="ST001", text="")


def test_reset_restores_sessions_limits_and_the_log(api):
    for hour in (10, 11, 12):
        api.move("P014", "S005", f"2026-12-28T{hour}:00:00+05:30")
    api.post("/reset", {})
    assert api.log() == []
    assert api.session("P014", "ST014", "S005")["start"] == "2026-12-29T16:30:00+05:30"
    api.move("P014", "S005", "2026-12-28T10:00:00+05:30")  # would be the fourth without the reset
