"""Moving a session changes a family's week, so most of this is about when the answer is no."""
from concurrent.futures import ThreadPoolExecutor

import pytest


def refuse(api, caller_id, session_id, new_datetime, code="invalid_request"):
    return api.refused(
        code, caller_id, "reschedule_session", session_id=session_id, new_datetime=new_datetime
    )


@pytest.mark.parametrize("caller_id", ["ST001", "P001", "C01"])
def test_teen_parent_and_coach_can_move_and_everyone_sees_it(api, caller_id):
    moved = api.move(caller_id, "S001", "2026-12-23T18:00:00+05:30")["session"]
    assert moved["start"] == "2026-12-23T18:00:00+05:30"
    for reader in ("ST001", "P001", "C01"):
        assert api.session(reader, "ST001", "S001") == moved


def test_moving_past_another_session_changes_the_order(api):
    api.move("P001", "S001", "2027-01-06T18:00:00+05:30")
    assert api.session_ids("P001", "ST001", status="upcoming") == ["S016", "S001"]


def test_new_time_in_utc_or_without_offset_is_stored_as_ist(api):
    assert api.move("P014", "S005", "2026-12-28T12:00:00Z")["session"]["start"] == "2026-12-28T17:30:00+05:30"
    assert api.move("P014", "S005", "2026-12-28T16:00")["session"]["start"] == "2026-12-28T16:00:00+05:30"


@pytest.mark.parametrize(
    "caller_id, session_id, why",
    [
        ("P008", "S007", "12 hours' notice"),  # starts in 90 minutes
        ("P005", "S009", "cancelled"),
        ("P001", "S013", "already taken place"),  # completed
        ("P002", "S006", "already taken place"),  # still says 'scheduled' in the file
    ],
)
def test_sessions_that_cannot_be_moved(api, caller_id, session_id, why):
    assert why in refuse(api, caller_id, session_id, "2027-01-11T10:00:00+05:30")


@pytest.mark.parametrize(
    "new_datetime, why",
    [
        ("2026-12-20T17:00:00+05:30", "past"),
        ("2026-12-21T10:00:00+05:30", "past"),  # exactly now
        ("2026-12-21T20:00:00+05:30", "12 hours"),
        ("2026-12-30T17:00:00+05:30", "winter break"),
        ("2027-01-01T17:00:00+05:30", "winter break"),
        ("2027-01-03T17:00:00+05:30", "winter break"),
        ("2026-12-29T22:00:00Z", "winter break"),  # 30 December in India
        ("2026-12-23T05:30:00+05:30", "AM and PM"),
        ("2026-12-23T23:00:00+05:30", "AM and PM"),
        ("2027-12-23T17:30:00+05:30", "year"),
        ("2026-12-22T18:00:00+05:30", "already at that time"),
        ("2026-12-22T12:30:00Z", "already at that time"),  # the same moment in UTC
    ],
)
def test_times_a_session_cannot_move_to(api, new_datetime, why):
    assert why in refuse(api, "P001", "S001", new_datetime)
    assert api.session("P001", "ST001", "S001")["start"] == "2026-12-22T18:00:00+05:30"


@pytest.mark.parametrize("new_datetime", ["2026-12-29T18:00:00+05:30", "2027-01-04T18:00:00+05:30"])
def test_the_days_around_the_winter_break_are_allowed(api, new_datetime):
    api.move("P001", "S001", new_datetime)


def test_a_session_booked_inside_the_break_can_be_moved_out(api):
    """S068 is on 3 January, which the FAQ says is in the break."""
    api.move("P015", "S068", "2027-01-05T10:00:00+05:30")


def test_student_cannot_be_in_two_sessions(api):
    # ST006 has S004 on 24 Dec 17:00-17:45 with a different mentor.
    assert "S004" in refuse(api, "P004", "S003", "2026-12-24T17:30:00+05:30")


@pytest.mark.parametrize("start", ["17:16", "18:00", "18:44"])
def test_mentor_cannot_be_in_two_sessions(api, start):
    # Karan Oberoi (M01) has S067 on 26 Dec 18:00-18:45.
    assert "mentor" in refuse(api, "P001", "S001", f"2026-12-26T{start}:00+05:30")


@pytest.mark.parametrize("start", ["17:15", "18:45"])
def test_back_to_back_sessions_are_fine(api, start):
    # Ends exactly when S067 starts, or starts exactly when it ends.
    api.move("P001", "S001", f"2026-12-26T{start}:00+05:30")


def test_a_cancelled_session_does_not_block_its_slot(api):
    api.move("P014", "S005", "2026-12-23T18:00:00+05:30")  # S009, same mentor, is cancelled


def test_clashes_are_checked_against_moved_times(api):
    api.move("P001", "S001", "2026-12-23T10:00:00+05:30")
    refuse(api, "P010", "S052", "2026-12-23T10:00:00+05:30")  # the slot S001 moved into is taken
    api.move("P010", "S052", "2026-12-22T18:00:00+05:30")  # the slot it left is free


def test_fourth_move_in_a_month_is_refused_for_that_student_only(api):
    """The limit is per student, so switching between parent, teen and coach does not avoid it."""
    api.move("P004", "S003", "2026-12-23T10:00:00+05:30")
    api.move("ST006", "S004", "2026-12-24T10:00:00+05:30")
    refuse(api, "P004", "S003", "2026-12-20T10:00:00+05:30")  # a refused call does not count
    api.move("C02", "S036", "2026-12-28T10:00:00+05:30")
    assert "3 reschedules" in refuse(api, "C02", "S036", "2026-12-28T12:00:00+05:30")
    api.move("P004", "S002", "2026-12-26T10:00:00+05:30")  # the sibling has their own limit


@pytest.mark.parametrize(
    "new_datetime, code",
    [
        ("2026-12-28", "needs_clarification"),  # a day but no time: the person has to say
        ("tomorrow at 5", "invalid_request"),
        ("28/12/2026 17:30", "invalid_request"),
        ("2026-02-30T17:30:00+05:30", "invalid_request"),
        ("2026-12-28T25:00:00+05:30", "invalid_request"),
        ("0001-01-01T00:00:00+14:00", "invalid_request"),
        ("", "invalid_request"),
    ],
)
def test_unreadable_times(api, new_datetime, code):
    refuse(api, "P001", "S001", new_datetime, code)


def test_unknown_session(api):
    refuse(api, "P001", "S999", "2026-12-28T17:30:00+05:30", "not_found")


def test_two_families_cannot_take_the_same_slot_at_once(api):
    calls = [("P001", "S001"), ("P010", "S052"), ("P014", "S067"), ("P006", "S044")]  # all Karan Oberoi
    with ThreadPoolExecutor() as pool:
        results = list(
            pool.map(
                lambda c: api.call(
                    c[0], "reschedule_session", session_id=c[1], new_datetime="2026-12-28T10:00:00+05:30"
                ),
                calls,
            )
        )
    assert sum(r["ok"] for r in results) == 1
    assert len(api.log()) == 1
