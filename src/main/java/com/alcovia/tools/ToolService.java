package com.alcovia.tools;

import com.alcovia.tools.Model.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/** The eight tools. Each returns `data` for the response, or throws ToolException. */
@Service
public class ToolService {

    private final Store store;
    private final AccessPolicy access;
    private final SchedulePolicy schedule;

    public ToolService(Store store) {
        this.store = store;
        this.access = new AccessPolicy(store);
        this.schedule = new SchedulePolicy(store);
    }

    /** One call at a time, so two requests cannot both take the same mentor slot. */
    public synchronized Map<String, Object> call(String tool, JsonNode body) {
        if (body == null || !body.isObject()) {
            throw ToolException.invalidRequest("The body must be a JSON object with caller_id, role and args.");
        }
        Caller caller = access.identify(body.get("caller_id"), body.get("role"));
        JsonNode rawArgs = body.has("args") ? body.get("args") : JsonNodeFactory.instance.objectNode();
        Map<String, String> args = ToolCatalog.validate(tool, rawArgs);
        return switch (tool) {
            case "list_students" -> listStudents(caller, args);
            case "get_roadmap" -> getRoadmap(caller, args);
            case "list_sessions" -> listSessions(caller, args);
            case "get_progress" -> getProgress(caller, args);
            case "search_faqs" -> searchFaqs(caller, args);
            case "reschedule_session" -> rescheduleSession(caller, args);
            case "escalate_to_coach" -> escalateToCoach(caller, args);
            case "log_feedback" -> logFeedback(caller, args);
            default -> throw new IllegalStateException("In tools.json but not implemented: " + tool);
        };
    }

    public synchronized void reset() {
        store.reset();
    }

    private Map<String, Object> listStudents(Caller caller, Map<String, String> args) {
        List<String> wanted = nameWords(args.getOrDefault("name", ""));
        return Map.of("students", access.studentsFor(caller).stream()
                .filter(s -> wanted.stream()
                        .allMatch(w -> nameWords(s.name()).stream().anyMatch(word -> word.startsWith(w))))
                .map(s -> fields(
                        "student_id", s.id(), "name", s.name(), "grade", s.grade(),
                        "coach_id", s.coachId(), "status", s.status()))
                .toList());
    }

    private Map<String, Object> getRoadmap(Caller caller, Map<String, String> args) {
        Student student = access.requireStudent(caller, args.get("student_id"));
        Roadmap roadmap = store.roadmaps.get(student.id());
        if (roadmap == null) {
            throw ToolException.notFound(
                    "The student exists but has no roadmap yet. There are no goals to report.");
        }
        List<Map<String, Object>> goals = roadmap.goals().stream()
                .map(g -> fields("goal_id", g.id(), "title", g.title(), "milestones", g.milestones().stream()
                        .map(m -> fields(
                                "milestone_id", m.id(), "title", m.title(),
                                "status", m.status(), "due_date", m.dueDate()))
                        .toList()))
                .toList();
        Map<String, Object> data = fields(
                "student_id", student.id(), "updated_at", roadmap.updatedAt().toString(), "goals", goals);
        List<Map<String, Object>> notes = newerNotes(roadmap);
        if (!notes.isEmpty()) {
            data.put("newer_notes", notes);
        }
        return data;
    }

    /**
     * Progress logged after the roadmap was updated that names one of its milestones. ST002's roadmap
     * says 'Build the first prototype' is done; a later log says it is still pending. We cannot know
     * which is right, so we show both.
     */
    private List<Map<String, Object>> newerNotes(Roadmap roadmap) {
        List<Map<String, Object>> notes = new ArrayList<>();
        for (Goal goal : roadmap.goals()) {
            for (Milestone milestone : goal.milestones()) {
                for (ProgressEntry entry : store.progress) {
                    if (entry.studentId().equals(roadmap.studentId())
                            && entry.date().isAfter(roadmap.updatedAt())
                            && lower(entry.text()).contains(lower(milestone.title()))) {
                        Map<String, Object> note = fields("milestone_id", milestone.id());
                        note.putAll(view(entry));
                        notes.add(note);
                    }
                }
            }
        }
        return notes;
    }

    private Map<String, Object> listSessions(Caller caller, Map<String, String> args) {
        Student student = access.requireStudent(caller, args.get("student_id"));
        String status = args.getOrDefault("status", "all");
        return Map.of("sessions", store.sessions.values().stream()
                .filter(s -> s.studentId().equals(student.id()))
                .filter(s -> !status.equals("upcoming") || schedule.isUpcoming(s))
                .filter(s -> !status.equals("past") || schedule.isPast(s))
                .sorted(Comparator.comparing(Session::start))
                .map(ToolService::view)
                .toList());
    }

    private Map<String, Object> getProgress(Caller caller, Map<String, String> args) {
        Student student = access.requireStudent(caller, args.get("student_id"));
        LocalDate from = day(args, "from", LocalDate.MIN);
        LocalDate to = day(args, "to", LocalDate.MAX);
        if (from.isAfter(to)) {
            throw ToolException.invalidRequest("`from` is after `to`.");
        }
        return Map.of("entries", store.progress.stream()
                .filter(e -> e.studentId().equals(student.id()))
                .filter(e -> !e.date().isBefore(from) && !e.date().isAfter(to))
                .sorted(Comparator.comparing(ProgressEntry::date).thenComparing(ProgressEntry::id))
                .map(ToolService::view)
                .toList());
    }

    private Map<String, Object> searchFaqs(Caller caller, Map<String, String> args) {
        List<Faq> readable = store.faqs.stream().filter(f -> access.canRead(caller, f)).toList();
        return Map.of("results", FaqSearch.search(readable, args.get("query")).stream()
                .map(f -> fields(
                        "faq_id", f.id(), "question", f.question(),
                        "answer", f.answer(), "updated_at", f.updatedAt()))
                .toList());
    }

    private Map<String, Object> rescheduleSession(Caller caller, Map<String, String> args) {
        Session session = access.requireSession(caller, args.get("session_id"));
        var newStart = schedule.parseNewStart(args.get("new_datetime"));
        schedule.checkMove(session, newStart);
        store.record("reschedule_session", caller, session.studentId(), Map.of(
                "session_id", session.id(),
                "old_start", Store.format(session.start()),
                "new_start", Store.format(newStart)));
        return Map.of("session", view(store.sessions.get(session.id())));
    }

    private Map<String, Object> escalateToCoach(Caller caller, Map<String, String> args) {
        Student student = access.requireStudent(caller, args.get("student_id"));
        Action action = store.record("escalate_to_coach", caller, student.id(), Map.of(
                "coach_id", student.coachId(), "reason", args.get("reason"), "summary", args.get("summary")));
        return Map.of("task", fields(
                "task_id", action.id(), "student_id", student.id(),
                "coach_id", student.coachId(), "reason", args.get("reason")));
    }

    private Map<String, Object> logFeedback(Caller caller, Map<String, String> args) {
        Student student = access.requireStudent(caller, args.get("student_id"));
        Action action = store.record("log_feedback", caller, student.id(), Map.of("text", args.get("text")));
        return Map.of("feedback", fields("feedback_id", action.id(), "student_id", student.id()));
    }

    // ---- helpers ----

    private static Map<String, Object> view(Session s) {
        return fields(
                "session_id", s.id(), "student_id", s.studentId(), "type", s.type(),
                "mentor_name", s.mentorName(), "start", Store.format(s.start()),
                "duration_min", s.durationMin(), "status", s.status(), "summary", s.summary());
    }

    private static Map<String, Object> view(ProgressEntry e) {
        return fields("log_id", e.id(), "student_id", e.studentId(), "date", e.date().toString(), "text", e.text());
    }

    /** name, value, name, value... Keeps the order and, unlike Map.of, allows null (summary). */
    private static Map<String, Object> fields(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    /** Lower-case words without apostrophes, so 'dsouza' finds D'Souza. */
    private static List<String> nameWords(String name) {
        return Arrays.stream(lower(name).replaceAll("['\u2019]", "").split("\\s+"))
                .filter(w -> !w.isEmpty())
                .toList();
    }

    private static String lower(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    private static LocalDate day(Map<String, String> args, String name, LocalDate fallback) {
        try {
            return args.containsKey(name) ? LocalDate.parse(args.get(name)) : fallback;
        } catch (DateTimeParseException e) {
            throw ToolException.invalidRequest("`" + name + "` must be a real date written as YYYY-MM-DD.");
        }
    }
}
