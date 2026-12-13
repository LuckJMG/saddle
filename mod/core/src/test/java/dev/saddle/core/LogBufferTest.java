package dev.saddle.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.Test;

final class LogBufferTest {
    private static void record(LogBuffer buffer, String logger, String message) {
        buffer.record(0L, "WARN", logger, "main", message, null);
    }

    @Test
    void cursorPagesOldestFirstAndFiltersByLoggerPrefix() {
        LogBuffer buffer = new LogBuffer(10);
        record(buffer, "com.example.mymod.Machine", "a");
        record(buffer, "net.minecraft.Server", "b");
        record(buffer, "com.example.mymod.Block", "c");
        record(buffer, "com.example.mymod.Block", "d");

        LogBuffer.ReadResult first = buffer.read(0, 2, "com.example.mymod");
        assertEquals(List.of("a", "c"), first.entries().stream().map(LogBuffer.Entry::message).toList());
        assertTrue(first.more());
        assertEquals(3, first.lastSeq());

        LogBuffer.ReadResult second = buffer.read(first.lastSeq(), 2, "com.example.mymod");
        assertEquals(List.of("d"), second.entries().stream().map(LogBuffer.Entry::message).toList());
        assertFalse(second.more());
        assertEquals(4, second.lastSeq());

        LogBuffer.ReadResult empty = buffer.read(second.lastSeq(), 2, null);
        assertTrue(empty.entries().isEmpty());
        assertEquals(4, empty.lastSeq());
    }

    @Test
    void reportsEvictedEntriesAsDropped() {
        LogBuffer buffer = new LogBuffer(2);
        for (int i = 1; i <= 5; i++) {
            record(buffer, "x", "m" + i);
        }
        LogBuffer.ReadResult read = buffer.read(1, 10, null);
        assertEquals(List.of("m4", "m5"), read.entries().stream().map(LogBuffer.Entry::message).toList());
        assertEquals(2, read.dropped());
        assertEquals(0, buffer.read(3, 10, null).dropped());
    }

    @Test
    void truncatesLongMessagesAndStackTraces() {
        LogBuffer buffer = new LogBuffer(2);
        Throwable cause = new IllegalStateException("root cause");
        cause.setStackTrace(Collections.nCopies(30, new StackTraceElement("C", "m", "C.java", 1))
            .toArray(new StackTraceElement[0]));
        buffer.record(0L, "ERROR", "x", "main", "y".repeat(LogBuffer.MAX_MESSAGE_CHARS + 10),
            new RuntimeException("wrapper", cause));

        LogBuffer.Entry entry = buffer.read(0, 1, null).entries().get(0);
        assertEquals(LogBuffer.MAX_MESSAGE_CHARS + 3, entry.message().length());
        assertTrue(entry.thrown().startsWith("java.lang.RuntimeException: wrapper\n"));
        assertTrue(entry.thrown().contains("Caused by: java.lang.IllegalStateException: root cause\n"));
        assertEquals(LogBuffer.MAX_STACK_LINES, entry.thrown().split("\tat ", -1).length - 1);
    }

    @Test
    void appenderCapturesWarnAndAboveOnly() {
        LogBuffer buffer = LogCapture.install();
        assertSame(buffer, LogCapture.install());
        long before = buffer.read(0, 100, null).lastSeq();

        Logger logger = LogManager.getLogger("dev.saddle.test.Capture");
        logger.info("ignored info");
        logger.warn("captured warn");
        logger.error("captured error", new IllegalArgumentException("boom"));

        List<LogBuffer.Entry> entries = buffer.read(before, 100, "dev.saddle.test").entries();
        assertEquals(List.of("captured warn", "captured error"),
            entries.stream().map(LogBuffer.Entry::message).toList());
        assertEquals("WARN", entries.get(0).level());
        assertNull(entries.get(0).thrown());
        assertTrue(entries.get(1).thrown().startsWith("java.lang.IllegalArgumentException: boom"));
    }
}
