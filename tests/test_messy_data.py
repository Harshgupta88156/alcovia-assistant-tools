"""One test per problem found in the data. Each would give a confident wrong answer if missed."""


def test_both_aaravs_are_found(api):
    """ST011 is stored as ' aarav khanna'. Missing him would make 'Aarav' look unambiguous."""
    students = api.ok("C02", "list_students", name="Aarav")["students"]
    assert [s["name"] for s in students] == ["Aarav Mehta", "Aarav Khanna"]


def test_names_match_in_any_case_with_or_without_apostrophe(api):
    for name in ("AARAV KHANNA", "khanna", " Khanna  aarav "):
        assert [s["student_id"] for s in api.ok("C02", "list_students", name=name)["students"]] == ["ST011"]
    for name in ("D'Souza", "dsouza", "Kiara D’Souza"):
        assert [s["student_id"] for s in api.ok("P014", "list_students", name=name)["students"]] == ["ST014"]


def test_a_name_filter_does_not_match_the_middle_of_a_name(api):
    assert api.ok("C01", "list_students", name="ara")["students"] == []  # Tara Nair


def test_siblings_are_both_listed(api):
    assert [s["name"] for s in api.ok("P004", "list_students")["students"]] == ["Kabir Sethi", "Anaya Sethi"]


def test_paused_student_is_shown_as_paused(api):
    assert api.ok("P013", "list_students")["students"][0]["status"] == "paused"
    assert api.session_ids("P013", "ST013", status="upcoming") == []


def test_utc_start_is_converted_before_comparing_with_now(api):
    """S007 is at 06:00Z. That is 11:30 IST, later today; read as local time it looks past."""
    assert api.session_ids("ST007", "ST007", status="upcoming") == ["S007", "S040"]
    assert api.session("ST007", "ST007", "S007")["start"] == "2026-12-21T11:30:00+05:30"
    assert api.session("ST010", "ST010", "S008")["start"] == "2026-12-20T18:00:00+05:30"


def test_session_left_as_scheduled_after_it_happened(api):
    """S006 was on 15 Dec and has a summary, but the sheet still says 'scheduled'."""
    assert api.session_ids("P002", "ST002", status="upcoming") == ["S020"]
    assert "S006" in api.session_ids("P002", "ST002", status="past")
    assert api.session("P002", "ST002", "S006")["status"] == "completed"


def test_cancelled_session_is_neither_upcoming_nor_past(api):
    assert api.session_ids("P005", "ST004", status="upcoming") == ["S028"]
    assert "S009" not in api.session_ids("P005", "ST004", status="past")
    assert api.session("P005", "ST004", "S009")["status"] == "cancelled"


def test_duplicate_session_row_is_returned_once(api):
    assert api.session_ids("P012", "ST012").count("S057") == 1


def test_missing_summary_is_null_for_coaches_too(api):
    for caller in ("P009", "C02"):
        assert api.session(caller, "ST009", "S011")["summary"] is None
    assert api.session("P001", "ST001", "S001")["summary"] is None  # stored as ""


def test_sessions_are_sorted_by_real_time_and_split_cleanly(api):
    for number in range(1, 16):
        student = f"ST{number:03d}"
        everything = api.ok(student, "list_sessions", student_id=student)["sessions"]
        starts = [s["start"] for s in everything]
        assert starts == sorted(starts) and all(s.endswith("+05:30") for s in starts)
        past = api.session_ids(student, student, status="past")
        upcoming = api.session_ids(student, student, status="upcoming")
        cancelled = [s["session_id"] for s in everything if s["status"] == "cancelled"]
        assert sorted(past + upcoming + cancelled) == sorted(s["session_id"] for s in everything)


def test_day_first_dates_are_read_and_sorted(api):
    """L006 '17/12/2026' shows the sheet is day first, so L023 '07/12/2026' is 7 December."""
    diya = api.ok("P002", "get_progress", student_id="ST002")["entries"]
    assert [(e["log_id"], e["date"]) for e in diya][-2:] == [("L006", "2026-12-17"), ("L057", "2026-12-18")]
    december = api.ok("P004", "get_progress", student_id="ST006", **{"from": "2026-12-01", "to": "2026-12-31"})
    assert [(e["log_id"], e["date"]) for e in december["entries"]] == [("L023", "2026-12-07")]
    november = api.ok("P011", "get_progress", student_id="ST011", **{"from": "2026-11-09", "to": "2026-11-09"})
    assert [e["log_id"] for e in november["entries"]] == ["L042"]


def test_progress_logged_under_a_lower_case_id_is_found(api):
    entries = api.ok("P003", "get_progress", student_id="ST003")["entries"]
    assert [e["log_id"] for e in entries] == ["L010", "L009", "L011", "L012"]
    assert {e["student_id"] for e in entries} == {"ST003"}


def test_progress_range_includes_both_ends_and_can_be_empty(api):
    edges = {"from": "2026-12-05", "to": "2026-12-10"}
    entries = api.ok("P012", "get_progress", student_id="ST012", **edges)["entries"]
    assert [e["log_id"] for e in entries] == ["L046", "L047"]
    assert api.ok("P012", "get_progress", student_id="ST012", **{"from": "2026-12-18"})["entries"] == []


def test_new_student_has_no_roadmap_and_we_say_so(api):
    """ST015 joined on 14 December. 'No goals' and 'no such student' must not look the same."""
    message = api.refused("not_found", "P015", "get_roadmap", student_id="ST015")
    assert "no roadmap yet" in message
    assert api.ok("P015", "get_progress", student_id="ST015")["entries"] == []


def test_roadmap_status_contradicted_by_a_later_log_is_flagged(api):
    """ST002's prototype is 'done' on 1 December, but the log of 18 December says it is pending."""
    roadmap = api.ok("P002", "get_roadmap", student_id="ST002")
    assert roadmap["goals"][0]["milestones"][1]["status"] == "done"  # shown as stored, not rewritten
    assert [(n["milestone_id"], n["log_id"]) for n in roadmap["newer_notes"]] == [("ST002-G1-M2", "L057")]


def test_other_roadmaps_keep_the_documented_shape(api):
    for number in [1] + list(range(3, 15)):
        student = f"ST{number:03d}"
        assert set(api.ok(student, "get_roadmap", student_id=student)) == {"student_id", "updated_at", "goals"}
