package dev.saddle.core;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ToolArgsTest {
    @Test
    void playerNameValidationAcceptsValidAndRejectsInvalid() {
        assertDoesNotThrow(() -> ToolArgs.validatePlayerName("Bot_1"));
        assertDoesNotThrow(() -> ToolArgs.validatePlayerName("a123456789012345"));

        for (String invalid : new String[] {null, "", "bad name", "bot-1", "a1234567890123456"}) {
            ToolException ex = assertThrows(ToolException.class, () -> ToolArgs.validatePlayerName(invalid));
            assertEquals(StandardTools.ERR_INVALID_ARGS, ex.code());
        }
    }

    @Test
    void primitiveParsingValidatesRequiredAndOptionalValues() throws ToolException {
        JsonObject missing = new JsonObject();
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.requireString(missing, "name")).code());
        assertNull(ToolArgs.optionalString(missing, "dimension"));
        assertNull(ToolArgs.optionalDouble(missing, "x"));
        assertNull(ToolArgs.parseOptionalBoundedInt(missing, "holdTicks", 1, 200));
        assertNull(ToolArgs.optionalNullableBoolean(missing, "sneaking"));

        JsonObject wrongType = new JsonObject();
        wrongType.addProperty("name", 123);
        wrongType.addProperty("x", "not-a-number");
        wrongType.addProperty("sneaking", "yes");
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.requireString(wrongType, "name")).code());
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.optionalDouble(wrongType, "x")).code());
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.optionalNullableBoolean(wrongType, "sneaking")).code());

        JsonObject valid = new JsonObject();
        valid.addProperty("name", "Bot_1");
        valid.addProperty("x", 12.5);
        valid.addProperty("holdTicks", 20);
        valid.addProperty("sneaking", true);
        assertEquals("Bot_1", ToolArgs.requireString(valid, "name"));
        assertEquals(12.5, ToolArgs.optionalDouble(valid, "x"));
        assertEquals(20, ToolArgs.parseOptionalBoundedInt(valid, "holdTicks", 1, 200));
        assertEquals(Boolean.TRUE, ToolArgs.optionalNullableBoolean(valid, "sneaking"));
    }

    @Test
    void lookAtComputesMinecraftYawAndPitch() {
        ToolArgs.LookRotation south = ToolArgs.computeLookAt(0, 0, 0, 0, 0, 5);
        assertEquals(0.0f, south.yaw(), 0.01f);
        assertEquals(0.0f, south.pitch(), 0.01f);

        ToolArgs.LookRotation east = ToolArgs.computeLookAt(0, 0, 0, 5, 0, 0);
        assertEquals(-90.0f, east.yaw(), 0.01f);
        assertEquals(0.0f, east.pitch(), 0.01f);

        ToolArgs.LookRotation up = ToolArgs.computeLookAt(0, 0, 0, 0, 5, 0);
        assertEquals(-90.0f, up.pitch(), 0.01f);
        ToolArgs.LookRotation down = ToolArgs.computeLookAt(0, 0, 0, 0, -5, 0);
        assertEquals(90.0f, down.pitch(), 0.01f);

        assertEquals(-90.0f, ToolArgs.clampPitch(-120.0f), 0.001f);
        assertEquals(90.0f, ToolArgs.clampPitch(145.0f), 0.001f);
        assertEquals(32.5f, ToolArgs.clampPitch(32.5f), 0.001f);
    }

    @Test
    void handFaceRadiusHotbarAndUuidValidationEnforceBounds() throws ToolException {
        assertEquals("main", ToolArgs.parseHandName(null));
        assertEquals("off", ToolArgs.parseHandName("OFF"));
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.parseHandName("left")).code());

        assertEquals("up", ToolArgs.parseFaceName(null));
        assertEquals("north", ToolArgs.parseFaceName("North"));
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.parseFaceName("side")).code());

        JsonObject okRadius = new JsonObject();
        okRadius.addProperty("radius", 12);
        assertEquals(12, ToolArgs.parseBoundedInt(okRadius, "radius", 8, 1, 16));

        JsonObject tooLarge = new JsonObject();
        tooLarge.addProperty("radius", 17);
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.parseBoundedInt(tooLarge, "radius", 8, 1, 16)).code());

        JsonObject slotZero = new JsonObject();
        slotZero.addProperty("slot", 0);
        assertEquals(0, ToolArgs.requireHotbarSlot(slotZero, "slot"));
        JsonObject slotNine = new JsonObject();
        slotNine.addProperty("slot", 9);
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.requireHotbarSlot(slotNine, "slot")).code());

        UUID expected = UUID.fromString("07d41d2b-04c2-3cbb-9e24-bf5d6e7f8cd7");
        JsonObject validUuid = new JsonObject();
        validUuid.addProperty("uuid", expected.toString());
        assertEquals(expected, ToolArgs.requireUuid(validUuid, "uuid"));

        JsonObject badUuid = new JsonObject();
        badUuid.addProperty("uuid", "not-a-uuid");
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.requireUuid(badUuid, "uuid")).code());
    }

    @Test
    void containerClickTypeAndSlotButtonValidationEnforceRules() throws ToolException {
        assertEquals("pickup", ToolArgs.parseClickTypeName(null));
        assertEquals("quick_move", ToolArgs.parseClickTypeName("QUICK_MOVE"));
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.parseClickTypeName("quick_craft")).code());

        assertDoesNotThrow(() -> ToolArgs.validateContainerSlotAndButton(0, 0, "pickup", 46));
        assertDoesNotThrow(() -> ToolArgs.validateContainerSlotAndButton(-999, 0, "pickup", 46));
        assertDoesNotThrow(() -> ToolArgs.validateContainerSlotAndButton(5, 40, "swap", 46));

        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.validateContainerSlotAndButton(46, 0, "pickup", 46)).code());
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.validateContainerSlotAndButton(-999, 0, "quick_move", 46)).code());
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.validateContainerSlotAndButton(5, 9, "swap", 46)).code());
    }

    @Test
    void loopbackHostAndPortValidationRejectNonLoopbackAndOutOfRange() throws ToolException {
        JsonObject empty = new JsonObject();
        assertEquals("127.0.0.1", ToolArgs.parseLoopbackHost(empty, "host", "127.0.0.1"));
        assertEquals(25565, ToolArgs.parsePort(empty, "port", 25565));

        JsonObject localhost = new JsonObject();
        localhost.addProperty("host", "LOCALHOST");
        localhost.addProperty("port", 25570);
        assertEquals("localhost", ToolArgs.parseLoopbackHost(localhost, "host", "127.0.0.1"));
        assertEquals(25570, ToolArgs.parsePort(localhost, "port", 25565));

        JsonObject remote = new JsonObject();
        remote.addProperty("host", "192.168.1.50");
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.parseLoopbackHost(remote, "host", "127.0.0.1")).code());

        JsonObject badPort = new JsonObject();
        badPort.addProperty("port", 70000);
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.parsePort(badPort, "port", 25565)).code());

        assertEquals("click", ToolArgs.parseKeyAction(null));
        assertEquals("hold", ToolArgs.parseKeyAction("HOLD"));
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.parseKeyAction("tap")).code());

        assertEquals("click", ToolArgs.parseScreenAction("click"));
        assertEquals("close", ToolArgs.parseScreenAction("CLOSE"));
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.parseScreenAction(null)).code());
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> ToolArgs.parseScreenAction("drag")).code());
    }
}
