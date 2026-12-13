package dev.saddle.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.Duration;
import java.util.Objects;

/**
 * Reusable SaddleTool that waits for N game ticks without blocking the tick thread.
 * Registered as "server.wait_ticks" on server bridges and "client.wait_ticks" on client bridges.
 */
public final class WaitTicksTool implements SaddleTool {
    public static final int MIN_TICKS = 1;
    public static final int MAX_TICKS = 200;
    public static final int DEFAULT_TIMEOUT_MS = 15_000;
    public static final int MIN_TIMEOUT_MS = 1_000;
    public static final int MAX_TIMEOUT_MS = 30_000;

    private final String toolName;
    private final TickWaiter waiter;

    public WaitTicksTool(String toolName, TickWaiter waiter) {
        this.toolName = Objects.requireNonNull(toolName, "toolName");
        this.waiter = Objects.requireNonNull(waiter, "waiter");
    }

    @Override
    public String name() {
        return toolName;
    }

    @Override
    public String description() {
        return "Waits for N game ticks (1..200) without blocking the game thread (args: ticks, optional timeoutMs 1000..30000)";
    }

    @Override
    public JsonElement execute(JsonObject args) throws ToolException {
        int ticks = ToolArgs.requireInt(args, "ticks");
        if (ticks < MIN_TICKS || ticks > MAX_TICKS) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Argument 'ticks' must be between " + MIN_TICKS + " and " + MAX_TICKS
            );
        }
        int timeoutMs = ToolArgs.parseBoundedInt(
            args,
            "timeoutMs",
            DEFAULT_TIMEOUT_MS,
            MIN_TIMEOUT_MS,
            MAX_TIMEOUT_MS
        );

        TickWaiter.WaitResult waited = waiter.awaitTicks(ticks, Duration.ofMillis(timeoutMs));
        JsonObject result = new JsonObject();
        result.addProperty("waitedTicks", waited.waitedTicks());
        result.addProperty("startTick", waited.startTick());
        result.addProperty("endTick", waited.endTick());
        return result;
    }
}
