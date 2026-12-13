package dev.saddle.neoforge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import dev.saddle.core.ToolException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InventoryCombatToolsTest {
    @Test
    void hotbarSlotValidationAcceptsZeroThroughEightAndRejectsOutOfRange() throws ToolException {
        JsonObject zero = new JsonObject();
        zero.addProperty("slot", 0);
        assertEquals(0, InventoryCombatTools.Helpers.requireHotbarSlot(zero, "slot"));

        JsonObject eight = new JsonObject();
        eight.addProperty("slot", 8);
        assertEquals(8, InventoryCombatTools.Helpers.requireHotbarSlot(eight, "slot"));

        for (int bad : new int[] {-1, 9, 36}) {
            JsonObject invalid = new JsonObject();
            invalid.addProperty("slot", bad);
            assertEquals(
                "invalid_args",
                assertThrows(ToolException.class, () -> InventoryCombatTools.Helpers.requireHotbarSlot(invalid, "slot")).code()
            );
        }

        JsonObject missing = new JsonObject();
        assertEquals(
            "invalid_args",
            assertThrows(ToolException.class, () -> InventoryCombatTools.Helpers.requireHotbarSlot(missing, "slot")).code()
        );
    }

    @Test
    void uuidValidationParsesValidAndRejectsMalformed() throws ToolException {
        UUID expected = UUID.fromString("07d41d2b-04c2-3cbb-9e24-bf5d6e7f8cd7");
        JsonObject valid = new JsonObject();
        valid.addProperty("uuid", expected.toString());
        assertEquals(expected, InventoryCombatTools.Helpers.requireUuid(valid, "uuid"));

        JsonObject malformed = new JsonObject();
        malformed.addProperty("uuid", "not-a-uuid");
        assertEquals(
            "invalid_args",
            assertThrows(ToolException.class, () -> InventoryCombatTools.Helpers.requireUuid(malformed, "uuid")).code()
        );
    }
}
