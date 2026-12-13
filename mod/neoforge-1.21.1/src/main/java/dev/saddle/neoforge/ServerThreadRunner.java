package dev.saddle.neoforge;

import dev.saddle.core.ToolException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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

        CompletableFuture<T> future = new CompletableFuture<>();
        server.execute(() -> {
            try {
                future.complete(task.run(server));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });

        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(false);
            throw new ToolException(
                "server_timeout",
                "Minecraft server thread did not respond within " + timeout.toSeconds() + "s"
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ToolException("interrupted", "Request interrupted while waiting for server thread");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof ToolException toolException) {
                throw toolException;
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new RuntimeException("Server task failed", cause);
        }
    }
}
