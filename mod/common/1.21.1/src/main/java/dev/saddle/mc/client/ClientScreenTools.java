package dev.saddle.mc.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

/**
 * Client GUI screen inspection and interaction tool handlers.
 */
final class ClientScreenTools {
    private ClientScreenTools() {}

    static JsonElement screenState(ClientThreadRunner runner) throws ToolException {
        return runner.run(client -> {
            Screen screen = client.screen;
            JsonObject result = new JsonObject();
            result.addProperty("hasScreen", screen != null);
            if (screen == null) {
                result.add("screen", null);
                result.add("widgets", new JsonArray());
                return result;
            }

            result.addProperty("screen", screen.getClass().getSimpleName());
            result.addProperty("title", screen.getTitle().getString());
            result.addProperty("width", screen.width);
            result.addProperty("height", screen.height);

            JsonArray widgets = new JsonArray();
            List<AbstractWidget> widgetList = collectWidgets(screen);
            for (int i = 0; i < widgetList.size(); i++) {
                AbstractWidget widget = widgetList.get(i);
                JsonObject widgetJson = new JsonObject();
                widgetJson.addProperty("index", i);
                widgetJson.addProperty("type", widget.getClass().getSimpleName());
                widgetJson.addProperty("label", widget.getMessage().getString());
                widgetJson.addProperty("x", widget.getX());
                widgetJson.addProperty("y", widget.getY());
                widgetJson.addProperty("width", widget.getWidth());
                widgetJson.addProperty("height", widget.getHeight());
                widgetJson.addProperty("active", widget.active);
                widgetJson.addProperty("visible", widget.visible);
                widgets.add(widgetJson);
            }
            result.add("widgets", widgets);
            return result;
        });
    }

    static JsonElement screenAction(ClientThreadRunner runner, JsonObject args) throws ToolException {
        String action = ToolArgs.parseScreenAction(ToolArgs.optionalString(args, "action"));
        Integer widgetIndex = ToolArgs.optionalInt(args, "widgetIndex");
        Double x = ToolArgs.optionalDouble(args, "x");
        Double y = ToolArgs.optionalDouble(args, "y");
        int button = ToolArgs.parseBoundedInt(args, "button", 0, 0, 2);
        String text = ToolArgs.optionalString(args, "text");

        if ("click".equals(action) && widgetIndex == null && (x == null || y == null)) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Action 'click' requires either 'widgetIndex' or both 'x' and 'y'"
            );
        }
        if ("type".equals(action) && (text == null || text.isEmpty())) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Action 'type' requires non-empty 'text'");
        }

        return runner.run(client -> {
            Screen screen = client.screen;
            if (screen == null) {
                throw new ToolException(StandardTools.ERR_NO_SCREEN, "No client Screen is currently open");
            }

            JsonObject result = new JsonObject();
            result.addProperty("action", action);
            result.addProperty("screenBefore", screen.getClass().getSimpleName());

            switch (action) {
                case "click" -> clickScreen(screen, widgetIndex, x, y, button, result);
                case "type" -> typeScreen(screen, text, result);
                case "close" -> {
                    screen.onClose();
                    result.addProperty("closed", true);
                }
                default -> throw new IllegalStateException("Unexpected screen action: " + action);
            }

            result.addProperty("screenAfter", client.screen != null ? client.screen.getClass().getSimpleName() : null);
            return result;
        });
    }

    private static void clickScreen(
        Screen screen,
        Integer widgetIndex,
        Double x,
        Double y,
        int button,
        JsonObject result
    ) throws ToolException {
        double clickX;
        double clickY;
        if (widgetIndex != null) {
            List<AbstractWidget> widgets = collectWidgets(screen);
            if (widgetIndex < 0 || widgetIndex >= widgets.size()) {
                throw new ToolException(
                    StandardTools.ERR_INVALID_ARGS,
                    "widgetIndex " + widgetIndex + " is out of range (0.." + (widgets.size() - 1) + ")"
                );
            }
            AbstractWidget widget = widgets.get(widgetIndex);
            clickX = widget.getX() + widget.getWidth() / 2.0;
            clickY = widget.getY() + widget.getHeight() / 2.0;
            result.addProperty("widgetIndex", widgetIndex);
            result.addProperty("widgetLabel", widget.getMessage().getString());
        } else {
            clickX = x;
            clickY = y;
        }
        boolean handled = screen.mouseClicked(clickX, clickY, button);
        screen.mouseReleased(clickX, clickY, button);
        result.addProperty("x", clickX);
        result.addProperty("y", clickY);
        result.addProperty("button", button);
        result.addProperty("handled", handled);
    }

    private static void typeScreen(Screen screen, String text, JsonObject result) {
        int handledChars = 0;
        for (int i = 0; i < text.length(); i++) {
            if (screen.charTyped(text.charAt(i), 0)) {
                handledChars++;
            }
        }
        result.addProperty("length", text.length());
        result.addProperty("handledChars", handledChars);
    }

    private static List<AbstractWidget> collectWidgets(Screen screen) {
        List<AbstractWidget> widgets = new ArrayList<>();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget widget) {
                widgets.add(widget);
            }
        }
        return widgets;
    }
}
