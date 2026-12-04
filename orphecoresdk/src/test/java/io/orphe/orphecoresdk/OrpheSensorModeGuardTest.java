package io.orphe.orphecoresdk;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OrpheSensorModeGuardTest {
    @Test
    public void realtimePacketWithinGracePeriodIsTolerated() {
        OrpheSensorModeGuard guard = new OrpheSensorModeGuard();
        guard.start(0L);
        guard.onModeCommandSent(100L);

        assertEquals(
                OrpheSensorModeGuard.Action.none,
                guard.onRealtimePacket(100L + OrpheSensorModeGuard.GRACE_PERIOD_MILLIS - 1L)
        );
        assertEquals(0, guard.reapplyCount());
    }

    @Test
    public void realtimePacketAfterGracePeriodRequestsReapply() {
        OrpheSensorModeGuard guard = new OrpheSensorModeGuard();
        guard.start(0L);
        guard.onModeCommandSent(0L);

        assertEquals(
                OrpheSensorModeGuard.Action.reapply,
                guard.onRealtimePacket(OrpheSensorModeGuard.GRACE_PERIOD_MILLIS)
        );
        assertEquals(1, guard.reapplyCount());
        // やり直し直後に届く0x32では連続して判定しない。
        assertEquals(
                OrpheSensorModeGuard.Action.none,
                guard.onRealtimePacket(OrpheSensorModeGuard.GRACE_PERIOD_MILLIS + 1L)
        );
    }

    @Test
    public void reportsFailureAfterMaxReapplyCount() {
        OrpheSensorModeGuard guard = new OrpheSensorModeGuard();
        guard.start(0L);
        long now = 0L;
        for (int i = 0; i < OrpheSensorModeGuard.MAX_REAPPLY_COUNT; i++) {
            now += OrpheSensorModeGuard.GRACE_PERIOD_MILLIS;
            assertEquals(OrpheSensorModeGuard.Action.reapply, guard.onRealtimePacket(now));
        }
        now += OrpheSensorModeGuard.GRACE_PERIOD_MILLIS;
        assertEquals(OrpheSensorModeGuard.Action.failed, guard.onRealtimePacket(now));
        assertTrue(guard.hasFailed());

        // 失敗通知は1回だけ。
        now += OrpheSensorModeGuard.GRACE_PERIOD_MILLIS;
        assertEquals(OrpheSensorModeGuard.Action.none, guard.onRealtimePacket(now));
    }

    @Test
    public void requestPacketResetsReapplyCount() {
        OrpheSensorModeGuard guard = new OrpheSensorModeGuard();
        guard.start(0L);
        guard.onRealtimePacket(OrpheSensorModeGuard.GRACE_PERIOD_MILLIS);
        assertEquals(1, guard.reapplyCount());

        guard.onRequestPacket();

        assertEquals(0, guard.reapplyCount());
        assertFalse(guard.hasFailed());
    }

    @Test
    public void initializationFailureSharesReapplyBudget() {
        OrpheSensorModeGuard guard = new OrpheSensorModeGuard();
        guard.start(0L);
        for (int i = 0; i < OrpheSensorModeGuard.MAX_REAPPLY_COUNT; i++) {
            assertEquals(OrpheSensorModeGuard.Action.reapply, guard.onInitializationFailed(i));
        }
        assertEquals(OrpheSensorModeGuard.Action.failed, guard.onInitializationFailed(100L));
    }

    @Test
    public void inactiveGuardIgnoresEverything() {
        OrpheSensorModeGuard guard = new OrpheSensorModeGuard();
        assertEquals(OrpheSensorModeGuard.Action.none, guard.onRealtimePacket(10_000L));

        guard.start(0L);
        guard.stop();
        assertFalse(guard.isActive());
        assertEquals(OrpheSensorModeGuard.Action.none, guard.onRealtimePacket(10_000L));
        assertEquals(OrpheSensorModeGuard.Action.none, guard.onInitializationFailed(10_000L));
    }
}
