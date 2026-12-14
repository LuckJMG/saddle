package dev.saddle.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bounded, thread-safe ring buffer of captured log entries with a monotonic cursor.
 * A reader passes the last seen seq and gets the oldest newer entries first, plus how many
 * newer entries the buffer evicted before the read.
 */
public final class LogBuffer {
    public static final int DEFAULT_CAPACITY = 500;
    public static final int MAX_MESSAGE_CHARS = 4096;
    public static final int MAX_STACK_LINES = 20;

    /** One captured log event. {@code thrown} is null when the event had no exception. */
    public record Entry(
        long seq, long timestampMs, String level, String logger, String thread, String message, String thrown
    ) {}

    /**
     * {@code lastSeq} is the cursor for the next read. {@code more} is true when {@code limit}
     * cut the result. {@code dropped} counts newer entries that the buffer evicted before the read.
     */
    public record ReadResult(List<Entry> entries, long lastSeq, long dropped, boolean more) {}

    private final int capacity;
    private final Deque<Entry> entries = new ArrayDeque<>();
    private long lastSeq = 0L;
    private long lastEvictedSeq = 0L;

    public LogBuffer() {
        this(DEFAULT_CAPACITY);
    }

    public LogBuffer(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be >= 1");
        }
        this.capacity = capacity;
    }

    public synchronized void record(
        long timestampMs, String level, String logger, String thread, String message, Throwable thrown
    ) {
        if (entries.size() >= capacity) {
            lastEvictedSeq = entries.removeFirst().seq();
        }
        lastSeq++;
        entries.addLast(new Entry(
            lastSeq,
            timestampMs,
            level,
            logger != null ? logger : "",
            thread != null ? thread : "",
            truncate(message != null ? message : ""),
            thrown != null ? truncate(formatThrowable(thrown)) : null
        ));
    }

    /** Returns up to {@code limit} entries after {@code sinceSeq} whose logger starts with {@code loggerPrefix}. */
    public synchronized ReadResult read(long sinceSeq, int limit, String loggerPrefix) {
        if (sinceSeq < 0) {
            throw new IllegalArgumentException("sinceSeq must be >= 0");
        }
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be >= 1");
        }
        List<Entry> matched = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.seq() <= sinceSeq || (loggerPrefix != null && !entry.logger().startsWith(loggerPrefix))) {
                continue;
            }
            if (matched.size() == limit) {
                return new ReadResult(matched, matched.get(limit - 1).seq(), dropped(sinceSeq), true);
            }
            matched.add(entry);
        }
        return new ReadResult(matched, Math.max(lastSeq, sinceSeq), dropped(sinceSeq), false);
    }

    private long dropped(long sinceSeq) {
        return Math.max(0L, lastEvictedSeq - sinceSeq);
    }

    private static String truncate(String text) {
        return text.length() <= MAX_MESSAGE_CHARS ? text : text.substring(0, MAX_MESSAGE_CHARS) + "...";
    }

    /** Formats the exception and its cause chain, with {@link #MAX_STACK_LINES} stack frames in total. */
    static String formatThrowable(Throwable thrown) {
        StringBuilder out = new StringBuilder();
        Map<Throwable, Boolean> seen = new IdentityHashMap<>();
        int framesLeft = MAX_STACK_LINES;
        String prefix = "";
        for (Throwable current = thrown; current != null && seen.put(current, Boolean.TRUE) == null;
             current = current.getCause()) {
            out.append(prefix).append(current).append('\n');
            StackTraceElement[] frames = current.getStackTrace();
            int shown = Math.min(frames.length, framesLeft);
            for (int i = 0; i < shown; i++) {
                out.append("\tat ").append(frames[i]).append('\n');
            }
            if (shown < frames.length) {
                out.append("\t... ").append(frames.length - shown).append(" more\n");
            }
            framesLeft -= shown;
            prefix = "Caused by: ";
        }
        return out.toString();
    }
}
