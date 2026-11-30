package io.orphe.orphecoresdk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;

import org.junit.Test;

public class OrpheInsoleHardwareRevisionTest {

    @Test
    public void decodesFirmwareNamePayload() {
        final OrpheFirmwareInfo info = OrpheFirmwareInfo.fromBytes(
                payload("OL4R535xxBCINSL", 1, 1, 2026, 10, 5, 1));
        assertNotNull(info);
        assertEquals("OL4R535xxBCINSL", info.buildId);
        assertEquals(1, info.major);
        assertEquals(1, info.minor);
        assertEquals(20261005, info.releaseDate);
        assertEquals(1, info.patch);
        assertEquals("OL4R535xxBCINSL-1-0001-20261005-01", info.name);
    }

    @Test
    public void invalidPayloadIsNull() {
        assertNull(OrpheFirmwareInfo.fromBytes(null));
        assertNull(OrpheFirmwareInfo.fromBytes(new byte[OrpheFirmwareInfo.BYTE_LENGTH - 1]));
        // 未書き込み（日付が0）
        assertNull(OrpheFirmwareInfo.fromBytes(new byte[OrpheFirmwareInfo.BYTE_LENGTH]));
        assertNull(OrpheFirmwareInfo.fromBytes(payload("OL4R535xxBCINSL", 1, 1, 2026, 13, 5, 1)));
    }

    @Test
    public void insl1_0001IsInsl1_1() {
        assertEquals(OrpheInsoleHardwareRevision.INSL1_1,
                revision("OL4R535xxBCINSL", 1, 1, 2026, 10, 5, 1));
    }

    @Test
    public void exceptionFirmwareIsInsl1_1() {
        assertEquals(OrpheInsoleHardwareRevision.INSL1_1,
                revision("OL4R535xxBCINSL", 1, 0, 2026, 6, 22, 1));
    }

    @Test
    public void otherFirmwareIsInsl1_0() {
        // 1-0000 の別日付・別パッチ
        assertEquals(OrpheInsoleHardwareRevision.INSL1_0,
                revision("OL4R535xxBCINSL", 1, 0, 2026, 6, 23, 1));
        assertEquals(OrpheInsoleHardwareRevision.INSL1_0,
                revision("OL4R535xxBCINSL", 1, 0, 2026, 6, 22, 2));
        // 1-0002 以降は未定のため INSL1.0
        assertEquals(OrpheInsoleHardwareRevision.INSL1_0,
                revision("OL4R535xxBCINSL", 1, 2, 2026, 11, 1, 1));
        // INSOLE 以外の FW
        assertEquals(OrpheInsoleHardwareRevision.INSL1_0,
                revision("OL4R535xxBCTTRT", 1, 1, 2026, 10, 5, 1));
        // FW 不明
        assertEquals(OrpheInsoleHardwareRevision.INSL1_0, OrpheInsoleHardwareRevision.from(null));
    }

    @Test
    public void hyphenatedBuildIdIsAccepted() {
        assertEquals(OrpheInsoleHardwareRevision.INSL1_1,
                OrpheInsoleHardwareRevision.from(
                        new OrpheFirmwareInfo("O-L4R5-35xx-BC-INSL", 1, 1, 20261005, 1)));
    }

    @Test
    public void pressureSensorLabelsFollowRevision() {
        assertEquals("toeInside,midInside,toeOutside,center,midOutside,heel",
                keys(OrpheInsoleHardwareRevision.INSL1_0.pressureSensorLabels()));
        assertEquals("toeInside,midInside,toeOutside,midOutside,archOutside,heel",
                keys(OrpheInsoleHardwareRevision.INSL1_1.pressureSensorLabels()));
        assertEquals("小趾球", OrpheInsoleHardwareRevision.INSL1_1.pressureSensorLabels()[3].ja);
        assertEquals("土踏まず外側", OrpheInsoleHardwareRevision.INSL1_1.pressureSensorLabels()[4].ja);
    }

    private static OrpheInsoleHardwareRevision revision(
            String buildId, int major, int minor, int year, int month, int day, int patch) {
        return OrpheInsoleHardwareRevision.from(
                OrpheFirmwareInfo.fromBytes(payload(buildId, major, minor, year, month, day, patch)));
    }

    private static String keys(OrpheInsolePressureSensorLabel[] labels) {
        final StringBuilder builder = new StringBuilder();
        for (OrpheInsolePressureSensorLabel label : labels) {
            if (builder.length() > 0) {
                builder.append(',');
            }
            builder.append(label.key);
        }
        return builder.toString();
    }

    private static byte[] payload(
            String buildId, int major, int minor, int year, int month, int day, int patch) {
        final byte[] bytes = new byte[OrpheFirmwareInfo.BYTE_LENGTH];
        for (int i = 0; i < buildId.length() && i < 15; i++) {
            bytes[i] = (byte) buildId.charAt(i);
        }
        bytes[15] = (byte) major;
        bytes[16] = (byte) (minor >> 8);
        bytes[17] = (byte) minor;
        bytes[18] = (byte) (year >> 8);
        bytes[19] = (byte) year;
        bytes[20] = (byte) month;
        bytes[21] = (byte) day;
        bytes[22] = (byte) patch;
        return bytes;
    }
}
