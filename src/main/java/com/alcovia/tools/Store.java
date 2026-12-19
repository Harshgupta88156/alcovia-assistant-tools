package com.alcovia.tools;

import com.alcovia.tools.Model.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Loads the dataset, cleans it once, and holds the current state. Phones, emails and internal_note
 * are never read, so no bug further up can leak them.
 */
public class Store {

    private static final Map<String, String> ID_PREFIX =
            Map.of("reschedule_session", "R", "escalate_to_coach", "T", "log_feedback", "FB");

    private final ObjectMapper json = new ObjectMapper();
    private final Path dataDir;
    private final Path logFile;

    OffsetDateTime now;
    Map<String, Student> students;
    Map<String, List<String>> parents; // parent id -> student ids
    Map<String, List<String>> coaches; // coach id -> student ids
    Map<String, Roadmap> roadmaps;
    Map<String, Session> sessions;
    List<ProgressEntry> progress;
    List<Faq> faqs;
    List<Action> actions;

    public Store(Path dataDir, Path logFile) {
        this.dataDir = dataDir;
        this.logFile = logFile;
        try {
            load();
            replayLog();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Back to the original dataset with an empty action log. */
    void reset() {
        try {
            Files.writeString(logFile, "");
            load();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- actions ----

    /** Append one action to the log, then apply it. If the write fails, nothing changes. */
    Action record(String tool, Caller caller, String studentId, Map<String, String> details) {
        long number = 1 + actions.stream().filter(a -> a.tool().equals(tool)).count();
        String id = String.format("%s-%04d", ID_PREFIX.get(tool), number);
        Action action = new Action(id, format(now), tool, caller.id(), caller.role(), studentId, details);
        try {
            Files.writeString(
                    logFile, json.writeValueAsString(action) + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        apply(action);
        return action;
    }

    private void apply(Action action) {
        actions.add(action);
        if (action.tool().equals("reschedule_session")) {
            OffsetDateTime newStart = OffsetDateTime.parse(action.details().get("new_start"));
            sessions.computeIfPresent(action.details().get("session_id"), (id, s) -> s.movedTo(newStart));
        }
    }

    /** Re-apply logged actions, so a restart does not forget a family's new session time. */
    private void replayLog() throws IOException {
        if (Files.exists(logFile)) {
            for (String line : Files.readAllLines(logFile)) {
                apply(json.readValue(line, Action.class));
            }
        }
    }

    // ---- loading and cleaning ----

    private void load() throws IOException {
        now = OffsetDateTime.parse(read("meta").get("now").asText());
        actions = new ArrayList<>();
        students = new LinkedHashMap<>();
        for (JsonNode n : read("students")) {
            Student s = new Student(
                    text(n, "student_id"), cleanName(text(n, "name")), n.get("grade").asInt(),
                    text(n, "coach_id"), text(n, "status"), strings(n.get("parent_ids")));
            students.put(s.id(), s);
        }
        parents = links("parents", "parent_id");
        coaches = links("coaches", "coach_id");
        roadmaps = new HashMap<>();
        for (JsonNode n : read("roadmaps")) {
            roadmaps.put(text(n, "student_id"), roadmap(n));
        }
        progress = new ArrayList<>();
        for (JsonNode n : read("progress_logs")) {
            progress.add(new ProgressEntry(
                    text(n, "log_id"), normaliseId(text(n, "student_id")), date(text(n, "date")), text(n, "text")));
        }
        faqs = new ArrayList<>();
        for (JsonNode n : read("faqs")) {
            faqs.add(new Faq(
                    text(n, "faq_id"), text(n, "question"), text(n, "answer"), text(n, "updated_at"),
                    text(n, "audience")));
        }
        sessions = new LinkedHashMap<>();
        for (JsonNode n : read("sessions")) {
            Session session = session(n);
            Session earlier = sessions.putIfAbsent(session.id(), session);
            // S057 is in the file twice. Identical copies are harmless; differing ones are not.
            if (earlier != null && !earlier.equals(session)) {
                throw new IllegalStateException("Conflicting copies of session " + session.id());
            }
        }
    }

    private Session session(JsonNode n) {
        // Some starts are in UTC ('Z'). Convert everything to the programme's own offset (IST).
        OffsetDateTime start = OffsetDateTime.parse(text(n, "start")).withOffsetSameInstant(now.getOffset());
        String summary = text(n, "summary_for_family");
        summary = summary == null || summary.isBlank() ? null : summary;
        String status = text(n, "status");
        if (status.equals("scheduled") && start.isBefore(now) && summary != null) {
            status = "completed"; // S006: it has a summary, so it took place; the sheet was not updated
        }
        return new Session(
                text(n, "session_id"), text(n, "student_id"), text(n, "type"), text(n, "mentor_id"),
                text(n, "mentor_name"), start, n.get("duration_min").asInt(), status, summary);
    }

    private static Roadmap roadmap(JsonNode n) {
        List<Goal> goals = new ArrayList<>();
        for (JsonNode g : n.get("goals")) {
            List<Milestone> milestones = new ArrayList<>();
            for (JsonNode m : g.get("milestones")) {
                milestones.add(new Milestone(
                        text(m, "milestone_id"), text(m, "title"), text(m, "status"), text(m, "due_date")));
            }
            goals.add(new Goal(text(g, "goal_id"), text(g, "title"), milestones));
        }
        return new Roadmap(text(n, "student_id"), LocalDate.parse(text(n, "updated_at")), goals);
    }

    private Map<String, List<String>> links(String file, String idField) throws IOException {
        Map<String, List<String>> links = new HashMap<>();
        for (JsonNode n : read(file)) {
            links.put(text(n, idField), strings(n.get("student_ids")));
        }
        return links;
    }

    private JsonNode read(String name) throws IOException {
        return json.readTree(dataDir.resolve(name + ".json").toFile());
    }

    private static String text(JsonNode node, String field) {
        return node.get(field).textValue();
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(v -> values.add(v.asText()));
        return values;
    }

    /** Three entries are DD/MM/YYYY ('17/12/2026' shows day comes first); the rest are ISO. */
    private static LocalDate date(String text) {
        return text.contains("/")
                ? LocalDate.parse(text, DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                : LocalDate.parse(text);
    }

    /** ' aarav khanna' has a stray space and no capitals. */
    private static String cleanName(String name) {
        return Arrays.stream(name.strip().split("\\s+"))
                .map(w -> w.substring(0, 1).toUpperCase(Locale.ROOT) + w.substring(1))
                .collect(Collectors.joining(" "));
    }

    /** One progress log says 'st003'. */
    static String normaliseId(String id) {
        return id.strip().toUpperCase(Locale.ROOT);
    }

    /** Always with seconds and offset, e.g. 2026-12-22T18:00:00+05:30. */
    static String format(OffsetDateTime time) {
        return time.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}
