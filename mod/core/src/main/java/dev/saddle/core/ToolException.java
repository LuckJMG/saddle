package dev.saddle.core;

import java.util.Objects;

/**
 * Expected tool failure returned to callers as a structured JSON error.
 * Keep messages safe for external callers without internal stack details.
 */
public final class ToolException extends Exception {
    private final String code;

    public ToolException(String code, String message) {
        super(Objects.requireNonNull(message, "message"));
        this.code = Objects.requireNonNull(code, "code");
    }

    public String code() {
        return code;
    }
}
