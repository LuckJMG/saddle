package dev.saddle.core;

/**
 * Canonical tool names and error codes shared across all Saddle loader and version adapters.
 */
public final class StandardTools {
    private StandardTools() {}

    public static final String SERVER_STATUS = "server.status";
    public static final String SERVER_COMMAND = "server.command";
    public static final String SERVER_LOGS = "server.logs";
    public static final String SERVER_WAIT_TICKS = "server.wait_ticks";

    public static final String PLAYER_SPAWN = "player.spawn";
    public static final String PLAYER_LIST = "player.list";
    public static final String PLAYER_STATE = "player.state";
    public static final String PLAYER_MESSAGES = "player.messages";
    public static final String PLAYER_DESPAWN = "player.despawn";
    public static final String PLAYER_RESPAWN = "player.respawn";
    public static final String PLAYER_COMMAND = "player.command";
    public static final String PLAYER_CHAT = "player.chat";

    public static final String PLAYER_MOVE = "player.move";
    public static final String PLAYER_INTERACT_BLOCK = "player.interact_block";
    public static final String PLAYER_USE_ITEM = "player.use_item";
    public static final String WORLD_NEARBY = "world.nearby";
    public static final String WORLD_ENTITY_COUNT = "world.entity_count";
    public static final String WORLD_BLOCK_ENTITY = "world.block_entity";
    public static final String WORLD_ENTITY = "world.entity";

    public static final String PLAYER_SELECT_SLOT = "player.select_slot";
    public static final String PLAYER_DROP_ITEM = "player.drop_item";
    public static final String PLAYER_ATTACK_ENTITY = "player.attack_entity";
    public static final String PLAYER_INTERACT_ENTITY = "player.interact_entity";
    public static final String PLAYER_BREAK_BLOCK = "player.break_block";
    public static final String PLAYER_WALK = "player.walk";
    public static final String PLAYER_MINE = "player.mine";
    public static final String PLAYER_WAIT_ACTION = "player.wait_action";
    public static final String PLAYER_CANCEL_ACTION = "player.cancel_action";

    public static final String CONTAINER_STATE = "container.state";
    public static final String CONTAINER_CLICK = "container.click";
    public static final String CONTAINER_CLOSE = "container.close";

    public static final String CLIENT_STATUS = "client.status";
    public static final String CLIENT_CONNECT = "client.connect";
    public static final String CLIENT_DISCONNECT = "client.disconnect";
    public static final String CLIENT_SCREENSHOT = "client.screenshot";
    public static final String CLIENT_KEYBINDS = "client.keybinds";
    public static final String CLIENT_KEY = "client.key";
    public static final String CLIENT_SCREEN_STATE = "client.screen_state";
    public static final String CLIENT_SCREEN_ACTION = "client.screen_action";
    public static final String CLIENT_QUIT = "client.quit";
    public static final String CLIENT_LOGS = "client.logs";
    public static final String CLIENT_WAIT_TICKS = "client.wait_ticks";
    public static final String CLIENT_LOOK = "client.look";
    public static final String CLIENT_RELOAD_RESOURCES = "client.reload_resources";

    public static final String ERR_INVALID_ARGS = "invalid_args";
    public static final String ERR_PLAYER_ALREADY_EXISTS = "player_already_exists";
    public static final String ERR_PLAYER_NOT_FOUND = "player_not_found";
    public static final String ERR_INVALID_DIMENSION = "invalid_dimension";
    public static final String ERR_INVALID_GAME_MODE = "invalid_game_mode";
    public static final String ERR_ENTITY_NOT_FOUND = "entity_not_found";
    public static final String ERR_KEYBIND_NOT_FOUND = "keybind_not_found";
    public static final String ERR_NO_SCREEN = "no_screen";
    public static final String ERR_WAIT_TIMEOUT = "wait_timeout";
    public static final String ERR_NOT_IN_WORLD = "not_in_world";
}
