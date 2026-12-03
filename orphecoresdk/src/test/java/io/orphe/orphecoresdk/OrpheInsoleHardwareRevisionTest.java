package io.orphe.orphecoresdk;

import static io.orphe.orphecoresdk.OrpheInsoleHardwareRevision.INSL1_0;
import static io.orphe.orphecoresdk.OrpheInsoleHardwareRevision.INSL1_1;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public class OrpheInsoleHardwareRevisionTest {
    @Test
    public void insoleMajorOneWithMinorOneOrHigherUsesNewPlacement() {
        assertSame(INSL1_1, revision("OL4R535xxBCINSL", 1, 1, 2026, 10, 5, 1));
        assertSame(INSL1_1, revision("OL4R535xxBCINSL", 1, 2, 2027, 1, 2, 7));
        assertSame(INSL1_1, revision("OL4R535xxBCINSL", 1, 256, 2027, 1, 2, 7));
        assertSame(INSL1_0, revision("OL4R535xxBCINSL", 2, 1, 2026, 10, 5, 1));
    }

    @Test
    public void earlyNewPlacementIsLimitedToOneBuild() {
        assertSame(INSL1_1, revision("OL4R535xxBCINSL", 1, 0, 2026, 6, 22, 1));
        assertSame(INSL1_0, revision("OL4R535xxBCINSL", 1, 0, 2026, 6, 21, 1));
        assertSame(INSL1_0, revision("OL4R535xxBCINSL", 1, 0, 2026, 6, 23, 1));
        assertSame(INSL1_0, revision("OL4R535xxBCINSL", 1, 0, 2026, 6, 22, 2));
    }

    @Test
    public void unknownNonInsoleAndInvalidFirmwareUseOldPlacement() {
        assertSame(INSL1_0, OrpheInsoleHardwareRevision.fromFirmwarePayload(null));
        assertSame(INSL1_0, OrpheInsoleHardwareRevision.fromFirmwarePayload(new byte[22]));
        assertSame(INSL1_0, OrpheInsoleHardwareRevision.fromFirmwarePayload(new byte[23]));
        assertSame(INSL1_0, revision("OL4R535xxBCCORE", 1, 1, 2026, 10, 5, 1));
        assertSame(INSL1_0, revision("OL4R535xxBCINSL", 1, 1, 0, 10, 5, 1));
        assertSame(INSL1_0, revision("OL4R535xxBCINSL", 1, 1, 2026, 13, 5, 1));
        assertSame(INSL1_0, revision("OL4R535xxBCINSL", 1, 1, 2026, 10, 0, 1));
    }

    @Test
    public void eachPlacementProvidesItsOwnLabelsForTheExistingCalibrationKeys() {
        assertEquals("Midfoot (center)", INSL1_0.pressureSensorLabel(OrpheInsoleSensorPosition.center));
        assertEquals("Midfoot (lateral)", INSL1_0.pressureSensorLabel(OrpheInsoleSensorPosition.midOutside));
        assertEquals("Ball (lateral)", INSL1_1.pressureSensorLabel(OrpheInsoleSensorPosition.center));
        assertEquals("Arch (lateral)", INSL1_1.pressureSensorLabel(OrpheInsoleSensorPosition.midOutside));
        for (OrpheInsoleSensorPosition sensor : new OrpheInsoleSensorPosition[]{
                OrpheInsoleSensorPosition.toeInside, OrpheInsoleSensorPosition.midInside,
                OrpheInsoleSensorPosition.toeOutside, OrpheInsoleSensorPosition.heel
        }) {
            assertEquals(INSL1_0.pressureSensorLabel(sensor), INSL1_1.pressureSensorLabel(sensor));
        }
    }

    private static OrpheInsoleHardwareRevision revision(
            String buildId, int major, int minor, int year, int month, int day, int patch
    ) {
        final ByteBuffer firmware = ByteBuffer.allocate(23);
        firmware.put(buildId.getBytes(StandardCharsets.US_ASCII));
        firmware.position(15);
        firmware.put((byte) major).putShort((short) minor).putShort((short) year);
        firmware.put((byte) month).put((byte) day).put((byte) patch);
        return OrpheInsoleHardwareRevision.fromFirmwarePayload(firmware.array());
    }
}
