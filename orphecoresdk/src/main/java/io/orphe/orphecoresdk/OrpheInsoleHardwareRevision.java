package io.orphe.orphecoresdk;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;

/** ファームウェアから判定する ORPHE INSOLE の圧力センサー配置。 */
public enum OrpheInsoleHardwareRevision {
    INSL1_0("INSL1.0", "Midfoot (center)", "Midfoot (lateral)"),
    INSL1_1("INSL1.1", "Ball (lateral)", "Arch (lateral)");

    private static final int BUILD_ID_LENGTH = 15;
    private static final int FIRMWARE_PAYLOAD_LENGTH = 23;

    private final String name;
    private final String channel4Label;
    private final String channel5Label;

    OrpheInsoleHardwareRevision(String name, String channel4Label, String channel5Label) {
        this.name = name;
        this.channel4Label = channel4Label;
        this.channel5Label = channel5Label;
    }

    @NonNull
    @Override
    public String toString() {
        return name;
    }

    /**
     * BLE のチャンネルに対応する部位名を返します。
     * {@code center} は ch4、{@code midOutside} は ch5 の補正キーです。
     */
    @NonNull
    public String pressureSensorLabel(@NonNull OrpheInsoleSensorPosition sensor) {
        switch (sensor) {
            case toeInside: return "Toe (medial)";
            case midInside: return "Ball (medial)";
            case toeOutside: return "Toe (lateral)";
            case center: return channel4Label;
            case midOutside: return channel5Label;
            case heel: return "Heel";
        }
        throw new AssertionError(sensor);
    }

    @NonNull
    static OrpheInsoleHardwareRevision fromFirmwarePayload(@Nullable byte[] payload) {
        if (payload == null || payload.length < FIRMWARE_PAYLOAD_LENGTH) {
            return INSL1_0;
        }
        int buildIdEnd = 0;
        while (buildIdEnd < BUILD_ID_LENGTH
                && payload[buildIdEnd] >= 0x20 && payload[buildIdEnd] <= 0x7e) {
            buildIdEnd++;
        }
        final String buildId = new String(payload, 0, buildIdEnd, StandardCharsets.US_ASCII);
        final int major = payload[15] & 0xff;
        final int minor = (payload[16] & 0xff) << 8 | (payload[17] & 0xff);
        final int year = (payload[18] & 0xff) << 8 | (payload[19] & 0xff);
        final int month = payload[20] & 0xff;
        final int day = payload[21] & 0xff;
        final int patch = payload[22] & 0xff;
        if (!buildId.replace("-", "").contains("INSL") || major != 1
                || year < 2000 || year > 2199 || month < 1 || month > 12
                || day < 1 || day > 31) {
            return INSL1_0;
        }
        final boolean earlyInsl11Build = minor == 0 && year == 2026
                && month == 6 && day == 22 && patch == 1;
        return minor >= 1 || earlyInsl11Build ? INSL1_1 : INSL1_0;
    }
}
