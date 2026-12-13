package dev.saddle.core;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Tracks server or client ticks and completes HTTP tool requests after N ticks
 * without blocking the game tick loop.
 */
public final class TickWaiter {
    public record WaitResult(int waitedTicks, long startTick, long endTick) {}

    private record PendingWait(long startTick, long targetTick, CompletableFuture<WaitResult> future) {}

    private final List<PendingWait> pending = new ArrayList<>();
    private long currentTick = 0L;
    private boolean closed = false;
    private String closeReason;

    public synchronized long currentTick() {
        return currentTick;
    }

    public void onTick() {
        List<PendingWait> ready = null;
        long tickNow;
        synchronized (this) {
            if (closed) {
                return;
            }
            currentTick++;
            tickNow = currentTick;
            if (!pending.isEmpty()) {
                Iterator<PendingWait> it = pending.iterator();
                while (it.hasNext()) {
                    PendingWait wait = it.next();
                    if (tickNow >= wait.targetTick()) {
                        it.remove();
                        if (ready == null) {
                            ready = new ArrayList<>();
                        }
                        ready.add(wait);
                    }
                }
            }
        }
        if (ready != null) {
            for (PendingWait wait : ready) {
                int waited = (int) (tickNow - wait.startTick());
                wait.future().complete(new WaitResult(waited, wait.startTick(), tickNow));
            }
        }
    }

    public WaitResult awaitTicks(int ticks, Duration timeout) throws ToolException {
        if (ticks < 1) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument 'ticks' must be >= 1");
        }
        Objects.requireNonNull(timeout, "timeout");

        PendingWait wait;
        synchronized (this) {
            if (closed) {
                throw new ToolException(
                    StandardTools.ERR_WAIT_TIMEOUT,
                    closeReason != null ? closeReason : "Bridge is shutting down"
                );
            }
            long start = currentTick;
            wait = new PendingWait(start, start + ticks, new CompletableFuture<>());
            pending.add(wait);
        }

        try {
            return wait.future().get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            long elapsedTicks;
            synchronized (this) {
                pending.remove(wait);
                elapsedTicks = currentTick - wait.startTick();
            }
            wait.future().cancel(false);
            throw new ToolException(
                StandardTools.ERR_WAIT_TIMEOUT,
                "Timed out after " + timeout.toMillis() + "ms waiting for " + ticks
                    + " ticks (advanced " + elapsedTicks + " ticks)"
            );
        } catch (InterruptedException e) {
            synchronized (this) {
                pending.remove(wait);
            }
            Thread.currentThread().interrupt();
            throw new ToolException("interrupted", "Wait interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof ToolException toolException) {
                throw toolException;
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new RuntimeException("Tick wait failed", cause);
        }
    }

    public void cancelAll(String reason) {
        List<PendingWait> cancelled;
        synchronized (this) {
            closed = true;
            closeReason = reason;
            cancelled = new ArrayList<>(pending);
            pending.clear();
        }
        ToolException error = new ToolException(
            StandardTools.ERR_WAIT_TIMEOUT,
            reason != null ? reason : "Cancelled during shutdown"
        );
        for (PendingWait wait : cancelled) {
            wait.future().completeExceptionally(error);
        }
    }
}
