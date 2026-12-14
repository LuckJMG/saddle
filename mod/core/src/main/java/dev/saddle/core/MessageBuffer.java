package dev.saddle.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Bounded ring buffer storing chat and actionbar messages delivered to a simulated player.
 * Thread-safe so outbound packets sent from async threads cannot corrupt reads.
 */
public final class MessageBuffer {
    public static final int DEFAULT_CAPACITY = 100;

    public record Entry(long seq, long timestampMs, String kind, String text) {}

    public record ReadResult(List<Entry> messages, long lastSeq) {}

    private final int capacity;
    private final Deque<Entry> entries = new ArrayDeque<>();
    private long lastSeq = 0L;

    public MessageBuffer() {
        this(DEFAULT_CAPACITY);
    }

    public MessageBuffer(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be >= 1");
        }
        this.capacity = capacity;
    }

    public synchronized void record(String kind, String text) {
        long seq = ++lastSeq;
        if (entries.size() >= capacity) {
            entries.removeFirst();
        }
        entries.addLast(new Entry(seq, System.currentTimeMillis(), kind, text != null ? text : ""));
    }

    public synchronized ReadResult read(long sinceSeq, int limit) {
        return snapshot(sinceSeq, limit);
    }

    public synchronized ReadResult readAndClear(long sinceSeq, int limit) {
        ReadResult result = snapshot(sinceSeq, limit);
        entries.clear();
        return result;
    }

    private ReadResult snapshot(long sinceSeq, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be >= 1");
        }
        List<Entry> matched = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.seq() > sinceSeq) {
                matched.add(entry);
            }
        }
        if (matched.size() > limit) {
            matched = new ArrayList<>(matched.subList(matched.size() - limit, matched.size()));
        }
        return new ReadResult(matched, lastSeq);
    }
}
