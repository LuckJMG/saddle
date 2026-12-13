package dev.saddle.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Objects;

/**
 * Reads captured WARN and higher log entries with a cursor. Loader adapters register it
 * under {@link StandardTools#SERVER_LOGS} or {@link StandardTools#CLIENT_LOGS}.
 */
public final class LogsTool implements SaddleTool {
    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 100;

    private final String name;
    private final LogBuffer buffer;

    public LogsTool(String name, LogBuffer buffer) {
        this.name = Objects.requireNonNull(name, "name");
        this.buffer = Objects.requireNonNull(buffer, "buffer");
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String description() {
        return "Returns captured WARN/ERROR/FATAL log entries after a cursor (args: optional sinceSeq, limit 1..100, logger prefix); pass lastSeq as the next sinceSeq";
    }

    @Override
    public JsonElement execute(JsonObject args) throws ToolException {
        int sinceSeq = ToolArgs.parseBoundedInt(args, "sinceSeq", 0, 0, Integer.MAX_VALUE);
        int limit = ToolArgs.parseBoundedInt(args, "limit", DEFAULT_LIMIT, 1, MAX_LIMIT);
        String loggerPrefix = ToolArgs.optionalString(args, "logger");
        LogBuffer.ReadResult read = buffer.read(sinceSeq, limit, loggerPrefix);

        JsonArray entries = new JsonArray();
        for (LogBuffer.Entry entry : read.entries()) {
            JsonObject json = new JsonObject();
            json.addProperty("seq", entry.seq());
            json.addProperty("timestampMs", entry.timestampMs());
            json.addProperty("level", entry.level());
            json.addProperty("logger", entry.logger());
            json.addProperty("thread", entry.thread());
            json.addProperty("message", entry.message());
            if (entry.thrown() != null) {
                json.addProperty("thrown", entry.thrown());
            }
            entries.add(json);
        }
        JsonObject result = new JsonObject();
        result.addProperty("lastSeq", read.lastSeq());
        result.addProperty("dropped", read.dropped());
        result.addProperty("more", read.more());
        result.add("entries", entries);
        return result;
    }
}
