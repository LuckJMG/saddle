package dev.saddle.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class MessageBufferTest {
    @Test
    void enforcesCapacitySinceSeqAndClear() {
        MessageBuffer buffer = new MessageBuffer(3);
        buffer.record("system", "m1");
        buffer.record("actionbar", "m2");
        buffer.record("player_chat", "m3");
        buffer.record("disguised_chat", "m4");

        // Capacity 3 drops m1, keeping seq 2, 3, 4.
        MessageBuffer.ReadResult all = buffer.read(0, 10, false);
        assertEquals(4L, all.lastSeq());
        assertEquals(3, all.messages().size());
        assertEquals("m2", all.messages().get(0).text());
        assertEquals("m4", all.messages().get(2).text());

        // Incremental read returns only messages with seq > 2.
        MessageBuffer.ReadResult incremental = buffer.read(2, 10, false);
        assertEquals(2, incremental.messages().size());
        assertEquals("m3", incremental.messages().get(0).text());
        assertEquals("m4", incremental.messages().get(1).text());

        // Limit keeps the latest N matching messages; clear empties the buffer while preserving lastSeq.
        MessageBuffer.ReadResult limitedAndCleared = buffer.read(0, 1, true);
        assertEquals(1, limitedAndCleared.messages().size());
        assertEquals("m4", limitedAndCleared.messages().get(0).text());

        MessageBuffer.ReadResult afterClear = buffer.read(0, 10, false);
        assertEquals(0, afterClear.messages().size());
        assertEquals(4L, afterClear.lastSeq());
    }

    @Test
    void rejectsNonPositiveCapacity() {
        assertThrows(IllegalArgumentException.class, () -> new MessageBuffer(0));
    }
}
