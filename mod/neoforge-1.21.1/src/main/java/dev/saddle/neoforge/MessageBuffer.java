package dev.saddle.neoforge;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Bounded ring buffer storing chat and actionbar messages delivered to a simulated player.
 * Thread-safe so outbound packets sent from async threads cannot corrupt reads.
 */
final class MessageBuffer {
    static final int DEFAULT_CAPACITY = 100;

    record Entry(long seq, long timestampMs, String kind, String text) {}

    record ReadResult(List<Entry> messages, long lastSeq) {}

    private final int capacity;
    private final Deque<Entry> entries = new ArrayDeque<>();
    private long nextSeq = 1L;
    private long lastSeq = 0L;

    MessageBuffer() {
        this(DEFAULT_CAPACITY);
    }

    MessageBuffer(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be >= 1");
        }
        this.capacity = capacity;
    }

    synchronized void record(String kind, String text) {
        long seq = nextSeq++;
        lastSeq = seq;
        if (entries.size() >= capacity) {
            entries.removeFirst();
        }
        entries.addLast(new Entry(seq, System.currentTimeMillis(), kind, text != null ? text : ""));
    }

    synchronized ReadResult read(long sinceSeq, int limit, boolean clear) {
        List<Entry> matched = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.seq() > sinceSeq) {
                matched.add(entry);
            }
        }
        if (matched.size() > limit) {
            matched = new ArrayList<>(matched.subList(matched.size() - limit, matched.size()));
        }
        long currentLastSeq = lastSeq;
        if (clear) {
            entries.clear();
        }
        return new ReadResult(matched, currentLastSeq);
    }
}
