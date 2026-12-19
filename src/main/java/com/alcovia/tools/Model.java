package com.alcovia.tools;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** The data the service keeps. There is deliberately no field for phones, emails or internal notes. */
final class Model {

    private Model() {}

    record Caller(String id, String role) {}

    record Student(
            String id, String name, int grade, String coachId, String status, List<String> parentIds) {}

    record Session(
            String id, String studentId, String type, String mentorId, String mentorName,
            OffsetDateTime start, int durationMin, String status, String summary) {

        OffsetDateTime end() {
            return start.plusMinutes(durationMin);
        }

        Session movedTo(OffsetDateTime newStart) {
            return new Session(id, studentId, type, mentorId, mentorName, newStart, durationMin, status, summary);
        }
    }

    record ProgressEntry(String id, String studentId, LocalDate date, String text) {}

    record Faq(String id, String question, String answer, String updatedAt, String audience) {}

    record Milestone(String id, String title, String status, String dueDate) {}

    record Goal(String id, String title, List<Milestone> milestones) {}

    record Roadmap(String studentId, LocalDate updatedAt, List<Goal> goals) {}

    /** One line of actions_log.jsonl. `details` depends on the tool. */
    record Action(
            String id, String at, String tool,
            @JsonProperty("caller_id") String callerId, String role,
            @JsonProperty("student_id") String studentId, Map<String, String> details) {}
}
