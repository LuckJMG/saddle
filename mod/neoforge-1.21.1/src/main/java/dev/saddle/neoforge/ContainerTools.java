package dev.saddle.neoforge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.ToolException;
import dev.saddle.core.ToolRegistry;
import java.util.Locale;
import java.util.Objects;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Registers container and GUI menu tools backed by AbstractContainerMenu,
 * supporting both opened block/machine menus and the player's own InventoryMenu.
 */
final class ContainerTools {
    static final int OUTSIDE_SLOT = -999;

    private ContainerTools() {}

    static void registerAll(ToolRegistry registry, ServerThreadRunner runner, SimulatedPlayerManager manager) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(manager, "manager");

        registry.register(new ContainerStateTool(runner, manager));
        registry.register(new ContainerClickTool(runner, manager));
        registry.register(new ContainerCloseTool(runner, manager));
    }

    /**
     * Pure-Java validators with no Minecraft class dependencies for fast JUnit 5 testing.
     */
    static final class Helpers {
        private Helpers() {}

        static String parseClickTypeName(String raw) throws ToolException {
            if (raw == null) {
                return "pickup";
            }
            String normalized = raw.toLowerCase(Locale.ROOT);
            return switch (normalized) {
                case "pickup", "quick_move", "swap", "throw", "pickup_all" -> normalized;
                default -> throw new ToolException(
                    "invalid_args",
                    "Argument 'clickType' must be one of pickup, quick_move, swap, throw, pickup_all"
                );
            };
        }

        static void validateSlotAndButton(int slot, int button, String clickType, int slotCount) throws ToolException {
            boolean outsideAllowed = "pickup".equals(clickType) || "throw".equals(clickType);
            boolean validSlot = (slot >= 0 && slot < slotCount) || (outsideAllowed && slot == OUTSIDE_SLOT);
            if (!validSlot) {
                throw new ToolException(
                    "invalid_args",
                    "Slot " + slot + " is out of range for container with " + slotCount + " slots"
                );
            }
            if ("swap".equals(clickType)) {
                boolean validSwapButton = (button >= 0 && button <= 8) || button == 40;
                if (!validSwapButton) {
                    throw new ToolException(
                        "invalid_args",
                        "For clickType 'swap', button must be 0 to 8 (hotbar) or 40 (offhand)"
                    );
                }
            } else if (button < 0 || button > 2) {
                throw new ToolException(
                    "invalid_args",
                    "Argument 'button' must be 0, 1, or 2 for clickType '" + clickType + "'"
                );
            }
        }
    }

    private static final class ContainerStateTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private ContainerStateTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return "container.state";
        }

        @Override
        public String description() {
            return "Inspects the player's active containerMenu (opened block/machine or inventoryMenu) (args: name, optional includeEmpty)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = PlayerTools.requireString(args, "name");
            boolean includeEmpty = WorldActionTools.Helpers.optionalBoolean(args, "includeEmpty", false);

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                AbstractContainerMenu menu = player.containerMenu;
                boolean isOpen = menu != player.inventoryMenu;

                JsonObject result = new JsonObject();
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("isOpen", isOpen);
                result.addProperty("containerId", menu.containerId);
                result.addProperty("menuType", resolveMenuType(player, menu));
                result.addProperty("slotCount", menu.slots.size());
                result.add("carried", stackToJson(menu.getCarried()));

                JsonArray slotsJson = new JsonArray();
                for (int i = 0; i < menu.slots.size(); i++) {
                    Slot slot = menu.slots.get(i);
                    ItemStack stack = slot.getItem();
                    if (!includeEmpty && stack.isEmpty()) {
                        continue;
                    }
                    JsonObject slotJson = stackToJson(stack);
                    slotJson.addProperty("index", i);
                    slotsJson.add(slotJson);
                }
                result.add("slots", slotsJson);
                return result;
            });
        }
    }

    private static final class ContainerClickTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private ContainerClickTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return "container.click";
        }

        @Override
        public String description() {
            return "Clicks a slot in the player's active containerMenu (args: name, slot, optional button, clickType)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = PlayerTools.requireString(args, "name");
            int slot = WorldActionTools.Helpers.requireInt(args, "slot");
            Integer rawButton = WorldActionTools.Helpers.optionalInt(args, "button");
            int button = rawButton != null ? rawButton : 0;
            String clickTypeName = Helpers.parseClickTypeName(PlayerTools.optionalString(args, "clickType"));

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                AbstractContainerMenu menu = player.containerMenu;
                Helpers.validateSlotAndButton(slot, button, clickTypeName, menu.slots.size());

                menu.clicked(slot, button, toClickType(clickTypeName), player);
                menu.broadcastChanges();

                JsonObject result = new JsonObject();
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("containerId", menu.containerId);
                result.addProperty("slot", slot);
                result.addProperty("button", button);
                result.addProperty("clickType", clickTypeName);
                result.add("carried", stackToJson(menu.getCarried()));
                if (slot >= 0 && slot < menu.slots.size()) {
                    result.add("slotItem", stackToJson(menu.slots.get(slot).getItem()));
                }
                return result;
            });
        }
    }

    private static final class ContainerCloseTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private ContainerCloseTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return "container.close";
        }

        @Override
        public String description() {
            return "Closes the player's currently opened external containerMenu (args: name)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = PlayerTools.requireString(args, "name");

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                boolean wasOpen = player.containerMenu != player.inventoryMenu;
                if (wasOpen) {
                    player.closeContainer();
                }

                JsonObject result = new JsonObject();
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("closed", wasOpen);
                return result;
            });
        }
    }

    private static String resolveMenuType(ServerPlayer player, AbstractContainerMenu menu) {
        if (menu == player.inventoryMenu) {
            return "minecraft:inventory";
        }
        try {
            ResourceLocation key = BuiltInRegistries.MENU.getKey(menu.getType());
            return key != null ? key.toString() : "unknown";
        } catch (UnsupportedOperationException e) {
            return "unknown";
        }
    }

    private static JsonObject stackToJson(ItemStack stack) {
        JsonObject obj = new JsonObject();
        obj.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        obj.addProperty("count", stack.getCount());
        return obj;
    }

    private static ClickType toClickType(String name) {
        return switch (name) {
            case "pickup" -> ClickType.PICKUP;
            case "quick_move" -> ClickType.QUICK_MOVE;
            case "swap" -> ClickType.SWAP;
            case "throw" -> ClickType.THROW;
            case "pickup_all" -> ClickType.PICKUP_ALL;
            default -> throw new IllegalStateException("Unexpected clickType: " + name);
        };
    }
}
