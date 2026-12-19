package com.alcovia.tools;

import com.alcovia.tools.Model.*;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Set;

/** Who may see and act on what. Every tool goes through here; no other class decides access. */
class AccessPolicy {

    private final Store store;

    AccessPolicy(Store store) {
        this.store = store;
    }

    /** Check that this person exists in this role. P001 claiming to be a coach is refused. */
    Caller identify(JsonNode callerId, JsonNode role) {
        if (callerId == null || !callerId.isTextual() || role == null || !role.isTextual()) {
            throw ToolException.invalidRequest("caller_id and role are required and must be strings.");
        }
        Set<String> known = switch (role.textValue()) {
            case "teen" -> store.students.keySet();
            case "parent" -> store.parents.keySet();
            case "coach" -> store.coaches.keySet();
            default -> throw ToolException.invalidRequest("role must be teen, parent or coach.");
        };
        if (!known.contains(callerId.textValue())) {
            throw ToolException.forbidden("This caller is not registered in this role.");
        }
        return new Caller(callerId.textValue(), role.textValue());
    }

    /** Links are stored on both sides. Both must agree, so a half-updated link gives no access. */
    private boolean canAccess(Caller caller, Student student) {
        return switch (caller.role()) {
            case "teen" -> student.id().equals(caller.id());
            case "parent" -> student.parentIds().contains(caller.id())
                    && store.parents.get(caller.id()).contains(student.id());
            case "coach" -> student.coachId().equals(caller.id())
                    && store.coaches.get(caller.id()).contains(student.id());
            default -> false;
        };
    }

    List<Student> studentsFor(Caller caller) {
        return store.students.values().stream().filter(s -> canAccess(caller, s)).toList();
    }

    Student requireStudent(Caller caller, String studentId) {
        Student student = store.students.get(Store.normaliseId(studentId));
        if (student == null) {
            throw ToolException.notFound("No student has this student_id. Use list_students to get valid ids.");
        }
        if (!canAccess(caller, student)) {
            throw ToolException.forbidden("This caller may not see or act for this student. Do not retry.");
        }
        return student;
    }

    Session requireSession(Caller caller, String sessionId) {
        Session session = store.sessions.get(Store.normaliseId(sessionId));
        if (session == null) {
            throw ToolException.notFound("No session has this session_id. Use list_sessions to get valid ids.");
        }
        requireStudent(caller, session.studentId());
        return session;
    }

    /** 'all' is for everyone, 'internal' is for staff. An audience we do not know is for nobody. */
    boolean canRead(Caller caller, Faq faq) {
        return faq.audience().equals("all")
                || (faq.audience().equals("internal") && caller.role().equals("coach"));
    }
}
