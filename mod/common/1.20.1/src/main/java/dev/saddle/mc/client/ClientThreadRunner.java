package dev.saddle.mc.client;

import dev.saddle.core.MainThreadRunner;
import dev.saddle.core.ToolException;
import java.time.Duration;
import java.util.Objects;
import net.minecraft.client.Minecraft;

/**
 * Marshals client tool work onto the Minecraft client main/render thread with a hard timeout
 * so bridge requests cannot corrupt client state or hang indefinitely.
 */
public final class ClientThreadRunner {
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);

    @FunctionalInterface
    public interface ClientTask<T> {
        T run(Minecraft client) throws ToolException;
    }

    private final Duration timeout;

    public ClientThreadRunner(Duration timeout) {
        this.timeout = Objects.requireNonNull(timeout, "timeout");
    }

    public <T> T run(ClientTask<T> task) throws ToolException {
        Objects.requireNonNull(task, "task");
        Minecraft client = Minecraft.getInstance();
        if (client == null) {
            throw new ToolException("client_unavailable", "Minecraft client instance is not initialized");
        }
        if (client.isSameThread()) {
            return task.run(client);
        }
        return MainThreadRunner.run(client::execute, timeout, "client_timeout", "client", () -> task.run(client));
    }
}
