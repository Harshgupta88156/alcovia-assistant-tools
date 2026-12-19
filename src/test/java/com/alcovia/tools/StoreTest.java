package com.alcovia.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alcovia.tools.Model.Caller;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the HTTP tests in tests/ cannot reach: a restart, and the rules against the FAQ text. */
class StoreTest {

    @TempDir
    Path temp;

    private Store start() {
        return new Store(Path.of("data"), temp.resolve("log.jsonl"));
    }

    @Test
    void aRestartKeepsMovedSessions() {
        String newStart = "2026-12-28T17:30:00+05:30";
        start().record("reschedule_session", new Caller("P014", "parent"), "ST014",
                Map.of("session_id", "S005", "new_start", newStart));

        Store restarted = start();

        assertEquals(newStart, Store.format(restarted.sessions.get("S005").start()));
        assertEquals(1, restarted.actions.size());
    }

    /** If someone edits the FAQ, this fails until the code follows. */
    @Test
    void rulesMatchTheCurrentFaqs() {
        assertTrue(answer("F017").contains("at least " + SchedulePolicy.MIN_NOTICE.toHours() + " hours"));
        assertTrue(answer("F017").contains("up to " + SchedulePolicy.MAX_MOVES_PER_MONTH + " sessions a month"));
        assertTrue(answer("F016").contains("30 December to 3 January"));
    }

    private String answer(String faqId) {
        return start().faqs.stream().filter(f -> f.id().equals(faqId)).findFirst().orElseThrow().answer();
    }
}
