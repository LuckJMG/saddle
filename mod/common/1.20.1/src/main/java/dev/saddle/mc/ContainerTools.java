package dev.saddle.mc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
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
    private ContainerTools() {}

    static void registerAll(ToolRegistry registry, ServerThreadRunner runner, SimulatedPlayerManager manager) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(manager, "manager");

        registry.register(SaddleTool.of(
            StandardTools.CONTAINER_STATE,
            "Inspects the player's active containerMenu (opened block/machine or inventoryMenu) (args: name, optional includeEmpty)",
            args -> containerState(runner, manager, args)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CONTAINER_CLICK,
            "Clicks a slot in the player's active containerMenu (args: name, slot, optional button, clickType)",
            args -> containerClick(runner, manager, args)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CONTAINER_CLOSE,
            "Closes the player's currently opened external containerMenu (args: name)",
            args -> containerClose(runner, manager, args)
        ));
    }

    private static JsonElement containerState(ServerThreadRunner runner, SimulatedPlayerManager manager, JsonObject args)
        throws ToolException {
        String name = ToolArgs.requireString(args, "name");
        boolean includeEmpty = ToolArgs.optionalBoolean(args, "includeEmpty", false);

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
            result.add("carried", SimulatedPlayerSerializer.itemJson(menu.getCarried()));

            JsonArray slotsJson = new JsonArray();
            for (int i = 0; i < menu.slots.size(); i++) {
                Slot slot = menu.slots.get(i);
                ItemStack stack = slot.getItem();
                if (!includeEmpty && stack.isEmpty()) {
                    continue;
                }
                JsonObject slotJson = SimulatedPlayerSerializer.itemJson(stack);
                slotJson.addProperty("slot", i);
                slotsJson.add(slotJson);
            }
            result.add("slots", slotsJson);
            return result;
        });
    }

    private static JsonElement containerClick(ServerThreadRunner runner, SimulatedPlayerManager manager, JsonObject args)
        throws ToolException {
        String name = ToolArgs.requireString(args, "name");
        int slot = ToolArgs.requireInt(args, "slot");
        Integer rawButton = ToolArgs.optionalInt(args, "button");
        int button = rawButton != null ? rawButton : 0;
        String clickTypeName = ToolArgs.parseClickTypeName(ToolArgs.optionalString(args, "clickType"));

        return runner.run(server -> {
            ServerPlayer player = manager.requirePlayer(name);
            AbstractContainerMenu menu = player.containerMenu;
            ToolArgs.validateContainerSlotAndButton(slot, button, clickTypeName, menu.slots.size());

            menu.clicked(slot, button, ClickType.valueOf(clickTypeName.toUpperCase(Locale.ROOT)), player);
            menu.broadcastChanges();

            JsonObject result = new JsonObject();
            result.addProperty("name", player.getGameProfile().getName());
            result.addProperty("containerId", menu.containerId);
            result.addProperty("slot", slot);
            result.addProperty("button", button);
            result.addProperty("clickType", clickTypeName);
            result.add("carried", SimulatedPlayerSerializer.itemJson(menu.getCarried()));
            if (slot >= 0 && slot < menu.slots.size()) {
                result.add("slotItem", SimulatedPlayerSerializer.itemJson(menu.slots.get(slot).getItem()));
            }
            return result;
        });
    }

    private static JsonElement containerClose(ServerThreadRunner runner, SimulatedPlayerManager manager, JsonObject args)
        throws ToolException {
        String name = ToolArgs.requireString(args, "name");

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
}
