package dev.saddle.neoforge.client;

import dev.saddle.core.ToolException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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

        CompletableFuture<T> future = new CompletableFuture<>();
        client.execute(() -> {
            try {
                future.complete(task.run(client));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });

        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(false);
            throw new ToolException(
                "client_timeout",
                "Minecraft client thread did not respond within " + timeout.toSeconds() + "s"
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ToolException("interrupted", "Request interrupted while waiting for client thread");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof ToolException toolException) {
                throw toolException;
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new RuntimeException("Client task failed", cause);
        }
    }
}
