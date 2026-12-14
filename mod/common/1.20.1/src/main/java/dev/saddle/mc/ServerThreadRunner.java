package dev.saddle.mc;

import dev.saddle.core.MainThreadRunner;
import dev.saddle.core.ToolException;
import java.time.Duration;
import java.util.Objects;
import net.minecraft.server.MinecraftServer;

/**
 * Marshals tool work onto the Minecraft server thread with a hard timeout
 * so bridge requests cannot corrupt game state or hang indefinitely.
 */
public final class ServerThreadRunner {
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);

    @FunctionalInterface
    public interface ServerTask<T> {
        T run(MinecraftServer server) throws ToolException;
    }

    private final MinecraftServer server;
    private final Duration timeout;

    public ServerThreadRunner(MinecraftServer server, Duration timeout) {
        this.server = Objects.requireNonNull(server, "server");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
    }

    public <T> T run(ServerTask<T> task) throws ToolException {
        Objects.requireNonNull(task, "task");
        if (server.isSameThread()) {
            return task.run(server);
        }
        return MainThreadRunner.run(server::execute, timeout, "server_timeout", "server", () -> task.run(server));
    }
}
