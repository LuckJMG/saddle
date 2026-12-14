package dev.saddle.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

final class TickWaiterTest {
    @Test
    void completesAfterRequestedTickCount() throws Exception {
        TickWaiter waiter = new TickWaiter();
        waiter.onTick(); // start at tick 1

        CompletableFuture<TickWaiter.WaitResult> call = CompletableFuture.supplyAsync(() -> {
            try {
                return waiter.awaitTicks(3, Duration.ofSeconds(2));
            } catch (ToolException e) {
                throw new RuntimeException(e);
            }
        });

        awaitPending(waiter, 1);
        waiter.onTick();
        waiter.onTick();
        waiter.onTick();

        TickWaiter.WaitResult result = call.get(2, TimeUnit.SECONDS);
        assertEquals(3, result.waitedTicks());
        assertEquals(1L, result.startTick());
        assertEquals(4L, result.endTick());
    }

    @Test
    void timesOutWhenTicksDoNotAdvance() {
        TickWaiter waiter = new TickWaiter();
        ToolException ex = assertThrows(
            ToolException.class,
            () -> waiter.awaitTicks(5, Duration.ofMillis(60))
        );
        assertEquals(StandardTools.ERR_WAIT_TIMEOUT, ex.code());
        assertTrue(ex.getMessage().contains("advanced 0 ticks"));
    }

    @Test
    void cancelsPendingWaitersOnShutdown() throws Exception {
        TickWaiter waiter = new TickWaiter();
        CompletableFuture<ToolException> failure = CompletableFuture.supplyAsync(() -> {
            try {
                waiter.awaitTicks(10, Duration.ofSeconds(5));
                return null;
            } catch (ToolException e) {
                return e;
            }
        });

        awaitPending(waiter, 1);
        waiter.cancelAll("Server stopping");

        ToolException ex = failure.get(2, TimeUnit.SECONDS);
        assertEquals(StandardTools.ERR_WAIT_TIMEOUT, ex.code());
        assertEquals("Server stopping", ex.getMessage());
    }

    @Test
    void waitTicksToolValidatesBounds() {
        WaitTicksTool tool = new WaitTicksTool(StandardTools.SERVER_WAIT_TICKS, new TickWaiter());
        JsonObject zero = new JsonObject();
        zero.addProperty("ticks", 0);
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> tool.execute(zero)).code());

        JsonObject tooMany = new JsonObject();
        tooMany.addProperty("ticks", 201);
        assertEquals(StandardTools.ERR_INVALID_ARGS, assertThrows(ToolException.class, () -> tool.execute(tooMany)).code());
    }

    private static void awaitPending(TickWaiter waiter, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (waiter.pendingCount() < expected) {
            if (System.nanoTime() >= deadline) {
                throw new AssertionError("Timed out waiting for " + expected + " pending waiter(s)");
            }
            Thread.sleep(1);
        }
    }
}
