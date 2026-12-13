package dev.saddle.neoforge;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import dev.saddle.core.ToolException;
import org.junit.jupiter.api.Test;

class SimulatedPlayerTest {
    @Test
    void playerNameValidationAcceptsValidAndRejectsInvalid() {
        assertDoesNotThrow(() -> PlayerTools.validatePlayerName("Bot_1"));
        assertDoesNotThrow(() -> PlayerTools.validatePlayerName("a123456789012345"));

        for (String invalid : new String[] {null, "", "bad name", "bot-1", "a1234567890123456"}) {
            ToolException ex = assertThrows(ToolException.class, () -> PlayerTools.validatePlayerName(invalid));
            assertEquals("invalid_args", ex.code());
        }
    }

    @Test
    void argumentParsingValidatesRequiredStringsAndOptionalNumbers() throws ToolException {
        JsonObject missing = new JsonObject();
        assertEquals("invalid_args", assertThrows(ToolException.class, () -> PlayerTools.requireString(missing, "name")).code());
        assertNull(PlayerTools.optionalString(missing, "dimension"));
        assertNull(PlayerTools.optionalDouble(missing, "x"));

        JsonObject wrongType = new JsonObject();
        wrongType.addProperty("name", 123);
        wrongType.addProperty("x", "not-a-number");
        assertEquals("invalid_args", assertThrows(ToolException.class, () -> PlayerTools.requireString(wrongType, "name")).code());
        assertEquals("invalid_args", assertThrows(ToolException.class, () -> PlayerTools.optionalDouble(wrongType, "x")).code());

        JsonObject valid = new JsonObject();
        valid.addProperty("name", "Bot_1");
        valid.addProperty("x", 12.5);
        assertEquals("Bot_1", PlayerTools.requireString(valid, "name"));
        assertEquals(12.5, PlayerTools.optionalDouble(valid, "x"));
    }

    @Test
    void messageBufferEnforcesCapacitySinceSeqAndClear() {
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
}
