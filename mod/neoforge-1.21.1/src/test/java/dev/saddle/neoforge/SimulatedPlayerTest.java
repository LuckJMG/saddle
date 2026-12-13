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
}
