package dev.saddle.core;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Marshals tool work onto a target executor thread with a hard timeout,
 * canceling late work and unwrapping {@link ToolException} causes.
 */
public final class MainThreadRunner {
    @FunctionalInterface
    public interface ThrowingSupplier<T> {
        T get() throws ToolException;
    }

    private MainThreadRunner() {}

    public static <T> T run(
        Executor executor,
        Duration timeout,
        String timeoutCode,
        String threadLabel,
        ThrowingSupplier<T> task
    ) throws ToolException {
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(timeoutCode, "timeoutCode");
        Objects.requireNonNull(threadLabel, "threadLabel");
        Objects.requireNonNull(task, "task");

        CompletableFuture<T> future = new CompletableFuture<>();
        executor.execute(() -> {
            if (future.isCancelled()) {
                return;
            }
            try {
                future.complete(task.get());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });

        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(false);
            throw new ToolException(
                timeoutCode,
                "Minecraft " + threadLabel + " thread did not respond within " + timeout.toSeconds() + "s"
            );
        } catch (InterruptedException e) {
            future.cancel(false);
            Thread.currentThread().interrupt();
            throw new ToolException("interrupted", "Request interrupted while waiting for " + threadLabel + " thread");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof ToolException toolException) {
                throw toolException;
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new RuntimeException(capitalize(threadLabel) + " task failed", cause);
        }
    }

    private static String capitalize(String label) {
        if (label.isEmpty()) {
            return label;
        }
        return Character.toUpperCase(label.charAt(0)) + label.substring(1);
    }
}
