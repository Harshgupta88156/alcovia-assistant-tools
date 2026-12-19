package com.alcovia.tools;

/** A refusal. The code is one of the four in the brief; the message is read by the model. */
public class ToolException extends RuntimeException {

    private final String code;

    private ToolException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }

    static ToolException forbidden(String message) {
        return new ToolException("forbidden", message);
    }

    static ToolException notFound(String message) {
        return new ToolException("not_found", message);
    }

    static ToolException invalidRequest(String message) {
        return new ToolException("invalid_request", message);
    }

    static ToolException needsClarification(String message) {
        return new ToolException("needs_clarification", message);
    }
}
