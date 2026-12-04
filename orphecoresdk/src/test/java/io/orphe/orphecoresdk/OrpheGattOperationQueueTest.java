package io.orphe.orphecoresdk;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class OrpheGattOperationQueueTest {
    @Test
    public void nextOperationWaitsForCompletion() {
        Recorder recorder = new Recorder();
        OrpheGattOperationQueue queue = new OrpheGattOperationQueue(recorder);

        queue.enqueue(recorder.op("syncRead", true), 0L);
        queue.enqueue(recorder.op("mode", true), 0L);

        assertEquals(Arrays.asList("syncRead"), recorder.executed);

        queue.onOperationComplete(10L);

        assertEquals(Arrays.asList("syncRead", "mode"), recorder.executed);
    }

    @Test
    public void busyOperationIsRetriedInsteadOfDropped() {
        Recorder recorder = new Recorder();
        OrpheGattOperationQueue queue = new OrpheGattOperationQueue(recorder);
        Op mode = recorder.op("mode", false);

        queue.enqueue(mode, 0L);
        assertEquals(1, mode.attempts);

        mode.result = true;
        queue.tick(OrpheGattOperationQueue.RETRY_INTERVAL_MILLIS);

        assertEquals(2, mode.attempts);
        assertTrue(recorder.dropped.isEmpty());
    }

    @Test
    public void operationIsDroppedAfterMaxAttempts() {
        Recorder recorder = new Recorder();
        OrpheGattOperationQueue queue = new OrpheGattOperationQueue(recorder);
        Op mode = recorder.op("mode", false);
        queue.enqueue(mode, 0L);
        queue.enqueue(recorder.op("next", true), 0L);

        long now = 0L;
        for (int i = 1; i < OrpheGattOperationQueue.MAX_ATTEMPTS; i++) {
            now += OrpheGattOperationQueue.RETRY_INTERVAL_MILLIS;
            queue.tick(now);
        }

        assertEquals(OrpheGattOperationQueue.MAX_ATTEMPTS, mode.attempts);
        assertEquals(Arrays.asList("mode"), recorder.dropped);
        assertEquals("next", recorder.executed.get(recorder.executed.size() - 1));
    }

    @Test
    public void missingCompletionTimesOutAndAdvances() {
        Recorder recorder = new Recorder();
        OrpheGattOperationQueue queue = new OrpheGattOperationQueue(recorder);
        queue.enqueue(recorder.op("first", true), 0L);
        queue.enqueue(recorder.op("second", true), 0L);

        queue.tick(OrpheGattOperationQueue.OPERATION_TIMEOUT_MILLIS - 1L);
        assertEquals(Arrays.asList("first"), recorder.executed);

        queue.tick(OrpheGattOperationQueue.OPERATION_TIMEOUT_MILLIS);
        assertEquals(Arrays.asList("first", "second"), recorder.executed);
    }

    @Test
    public void clearDiscardsPendingOperations() {
        Recorder recorder = new Recorder();
        OrpheGattOperationQueue queue = new OrpheGattOperationQueue(recorder);
        queue.enqueue(recorder.op("first", true), 0L);
        queue.enqueue(recorder.op("second", true), 0L);

        queue.clear();
        queue.onOperationComplete(10L);

        assertTrue(queue.isIdle());
        assertEquals(Arrays.asList("first"), recorder.executed);
        assertEquals(-1L, queue.nextTickDelayMillis(10L));
    }

    private static final class Op implements OrpheGattOperationQueue.Operation {
        final String name;
        final Recorder recorder;
        boolean result;
        int attempts;

        Op(String name, boolean result, Recorder recorder) {
            this.name = name;
            this.result = result;
            this.recorder = recorder;
        }

        @Override
        public boolean execute() {
            attempts++;
            if (result) {
                recorder.executed.add(name);
            }
            return result;
        }

        @NonNull
        @Override
        public String describe() {
            return name;
        }
    }

    private static final class Recorder implements OrpheGattOperationQueue.Listener {
        final List<String> executed = new ArrayList<>();
        final List<String> dropped = new ArrayList<>();

        Op op(String name, boolean result) {
            return new Op(name, result, this);
        }

        @Override
        public void onDropped(@NonNull OrpheGattOperationQueue.Operation operation, @NonNull String reason) {
            dropped.add(operation.describe());
        }
    }
}
