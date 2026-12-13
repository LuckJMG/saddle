package dev.saddle.neoforge;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.saddle.core.ToolException;
import org.junit.jupiter.api.Test;

class ContainerToolsTest {
    @Test
    void clickTypeValidationAcceptsSupportedValuesAndRejectsUnknown() throws ToolException {
        assertEquals("pickup", ContainerTools.Helpers.parseClickTypeName(null));
        assertEquals("quick_move", ContainerTools.Helpers.parseClickTypeName("QUICK_MOVE"));
        assertEquals("swap", ContainerTools.Helpers.parseClickTypeName("swap"));
        assertEquals("throw", ContainerTools.Helpers.parseClickTypeName("throw"));
        assertEquals("pickup_all", ContainerTools.Helpers.parseClickTypeName("pickup_all"));

        assertEquals(
            "invalid_args",
            assertThrows(ToolException.class, () -> ContainerTools.Helpers.parseClickTypeName("quick_craft")).code()
        );
    }

    @Test
    void slotAndButtonBoundsEnforceMenuSizeAndClickTypeRules() {
        assertDoesNotThrow(() -> ContainerTools.Helpers.validateSlotAndButton(0, 0, "pickup", 46));
        assertDoesNotThrow(() -> ContainerTools.Helpers.validateSlotAndButton(-999, 0, "pickup", 46));
        assertDoesNotThrow(() -> ContainerTools.Helpers.validateSlotAndButton(5, 8, "swap", 46));
        assertDoesNotThrow(() -> ContainerTools.Helpers.validateSlotAndButton(5, 40, "swap", 46));

        assertEquals(
            "invalid_args",
            assertThrows(ToolException.class, () -> ContainerTools.Helpers.validateSlotAndButton(46, 0, "pickup", 46)).code()
        );
        assertEquals(
            "invalid_args",
            assertThrows(ToolException.class, () -> ContainerTools.Helpers.validateSlotAndButton(-999, 0, "quick_move", 46)).code()
        );
        assertEquals(
            "invalid_args",
            assertThrows(ToolException.class, () -> ContainerTools.Helpers.validateSlotAndButton(5, 9, "swap", 46)).code()
        );
        assertEquals(
            "invalid_args",
            assertThrows(ToolException.class, () -> ContainerTools.Helpers.validateSlotAndButton(5, 3, "pickup", 46)).code()
        );
    }
}
