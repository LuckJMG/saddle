package dev.saddle.neoforge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import dev.saddle.core.ToolException;
import org.junit.jupiter.api.Test;

class WorldActionToolsTest {
    @Test
    void lookAtComputesMinecraftYawAndPitch() {
        // Looking along +Z (south): yaw 0, pitch 0
        WorldActionTools.Helpers.Rotation south = WorldActionTools.Helpers.computeLookAt(0, 0, 0, 0, 0, 5);
        assertEquals(0.0f, south.yaw(), 0.01f);
        assertEquals(0.0f, south.pitch(), 0.01f);

        // Looking along +X (east): yaw -90, pitch 0
        WorldActionTools.Helpers.Rotation east = WorldActionTools.Helpers.computeLookAt(0, 0, 0, 5, 0, 0);
        assertEquals(-90.0f, east.yaw(), 0.01f);
        assertEquals(0.0f, east.pitch(), 0.01f);

        // Looking straight up: pitch -90; straight down: pitch +90
        WorldActionTools.Helpers.Rotation up = WorldActionTools.Helpers.computeLookAt(0, 0, 0, 0, 5, 0);
        assertEquals(-90.0f, up.pitch(), 0.01f);
        WorldActionTools.Helpers.Rotation down = WorldActionTools.Helpers.computeLookAt(0, 0, 0, 0, -5, 0);
        assertEquals(90.0f, down.pitch(), 0.01f);
    }

    @Test
    void handFaceAndRadiusValidationEnforceAllowedValues() throws ToolException {
        assertEquals("main", WorldActionTools.Helpers.parseHandName(null));
        assertEquals("off", WorldActionTools.Helpers.parseHandName("OFF"));
        assertEquals("invalid_args", assertThrows(ToolException.class, () -> WorldActionTools.Helpers.parseHandName("left")).code());

        assertEquals("up", WorldActionTools.Helpers.parseFaceName(null));
        assertEquals("north", WorldActionTools.Helpers.parseFaceName("North"));
        assertEquals("invalid_args", assertThrows(ToolException.class, () -> WorldActionTools.Helpers.parseFaceName("side")).code());

        JsonObject okRadius = new JsonObject();
        okRadius.addProperty("radius", 12);
        assertEquals(12, WorldActionTools.Helpers.parseBoundedInt(okRadius, "radius", 8, 1, 16));

        JsonObject tooLarge = new JsonObject();
        tooLarge.addProperty("radius", 17);
        assertEquals(
            "invalid_args",
            assertThrows(ToolException.class, () -> WorldActionTools.Helpers.parseBoundedInt(tooLarge, "radius", 8, 1, 16)).code()
        );

        JsonObject nonInt = new JsonObject();
        nonInt.addProperty("radius", 3.5);
        assertEquals(
            "invalid_args",
            assertThrows(ToolException.class, () -> WorldActionTools.Helpers.parseBoundedInt(nonInt, "radius", 8, 1, 16)).code()
        );
    }
}
