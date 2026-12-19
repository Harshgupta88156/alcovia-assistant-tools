package com.alcovia.tools;

import com.alcovia.tools.Model.Session;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/** When a session is upcoming, and when it may move. All rescheduling rules live here. */
class SchedulePolicy {

    // From the FAQs. F017 (Sept 2026) replaces F002 (Aug 2025), which said 24 hours and 2 a month.
    static final Duration MIN_NOTICE = Duration.ofHours(12);
    static final int MAX_MOVES_PER_MONTH = 3;
    static final MonthDay BREAK_START = MonthDay.of(12, 30); // F016, both days included
    static final MonthDay BREAK_END = MonthDay.of(1, 3);

    // My own guards, not from the data. They catch '05:30' sent for 5:30 PM, or a wrong year.
    private static final LocalTime EARLIEST_START = LocalTime.of(8, 0);
    private static final LocalTime LATEST_START = LocalTime.of(21, 0);
    private static final Duration MAX_AHEAD = Duration.ofDays(90);

    private final Store store;

    SchedulePolicy(Store store) {
        this.store = store;
    }

    boolean isUpcoming(Session session) {
        return session.status().equals("scheduled") && session.start().isAfter(store.now);
    }

    boolean isPast(Session session) {
        return !session.start().isAfter(store.now);
    }

    /** Read an ISO date-time. No offset means IST, the programme's timezone in meta.json. */
    OffsetDateTime parseNewStart(String text) {
        try {
            return OffsetDateTime.parse(text).withOffsetSameInstant(store.now.getOffset());
        } catch (DateTimeParseException noOffset) {
            // fall through
        }
        try {
            return LocalDateTime.parse(text).atOffset(store.now.getOffset());
        } catch (DateTimeParseException notADateTime) {
            // fall through
        }
        try {
            LocalDate.parse(text);
        } catch (DateTimeParseException notADateEither) {
            throw ToolException.invalidRequest(
                    "new_datetime must be a real date and time such as 2026-12-28T17:30:00+05:30.");
        }
        throw ToolException.needsClarification(
                "new_datetime has a date but no time. Ask what time they want.");
    }

    /** Throws unless this session may move to newStart. */
    void checkMove(Session session, OffsetDateTime newStart) {
        OffsetDateTime now = store.now;
        refuseIf(session.status().equals("cancelled"), "This session was cancelled, so it cannot be moved.");
        refuseIf(!isUpcoming(session), "This session has already taken place, so it cannot be moved.");
        refuseIf(session.start().isBefore(now.plus(MIN_NOTICE)),
                "Sessions need at least 12 hours' notice to move, and this one starts sooner than that.");

        refuseIf(!newStart.isAfter(now), "The new time is in the past.");
        refuseIf(newStart.isBefore(now.plus(MIN_NOTICE)), "The new time must be at least 12 hours from now.");
        refuseIf(newStart.isAfter(now.plus(MAX_AHEAD)),
                "The new time is more than 90 days away. Check the date, including the year.");
        refuseIf(newStart.isEqual(session.start()), "The session is already at that time.");
        MonthDay day = MonthDay.from(newStart);
        refuseIf(!day.isBefore(BREAK_START) || !day.isAfter(BREAK_END),
                "There are no sessions from 30 December to 3 January (winter break).");
        LocalTime time = newStart.toLocalTime();
        refuseIf(time.isBefore(EARLIEST_START) || !time.isBefore(LATEST_START),
                "Sessions start between 08:00 and 21:00 IST. Check whether AM and PM were mixed up.");

        refuseIf(movesThisMonth(session.studentId()) >= MAX_MOVES_PER_MONTH,
                "This student has already used all 3 reschedules for this month.");
        checkClashes(session, session.movedTo(newStart));
    }

    private void checkClashes(Session session, Session moved) {
        for (Session other : store.sessions.values()) {
            boolean overlaps = other.start().isBefore(moved.end()) && moved.start().isBefore(other.end());
            if (!overlaps || other.id().equals(session.id()) || other.status().equals("cancelled")) {
                continue;
            }
            refuseIf(other.studentId().equals(session.studentId()),
                    "The student already has session " + other.id() + " at that time.");
            // Never say whose session it is: that is another family's data.
            refuseIf(other.mentorId().equals(session.mentorId()),
                    "The mentor is not available at that time. Ask for a different time.");
        }
    }

    private long movesThisMonth(String studentId) {
        String month = Store.format(store.now).substring(0, 7); // 2026-12
        return store.actions.stream()
                .filter(a -> a.tool().equals("reschedule_session"))
                .filter(a -> a.studentId().equals(studentId) && a.at().startsWith(month))
                .count();
    }

    private static void refuseIf(boolean broken, String message) {
        if (broken) {
            throw ToolException.invalidRequest(message + " Nothing was changed.");
        }
    }
}
