package io.orphe.orphecoresdk;

import androidx.annotation.NonNull;

/**
 * 圧力センサー1点の呼び名。
 */
public final class OrpheInsolePressureSensorLabel {
    /** 英語の識別名（例: {@code midOutside}）。 */
    @NonNull public final String key;
    /** 日本語の部位名。 */
    @NonNull public final String ja;
    /** 英語の部位名。 */
    @NonNull public final String en;

    private OrpheInsolePressureSensorLabel(
            @NonNull final String key,
            @NonNull final String ja,
            @NonNull final String en
    ) {
        this.key = key;
        this.ja = ja;
        this.en = en;
    }

    private static final OrpheInsolePressureSensorLabel TOE_INSIDE =
            new OrpheInsolePressureSensorLabel("toeInside", "つま先内側", "Toe (medial)");
    private static final OrpheInsolePressureSensorLabel MID_INSIDE =
            new OrpheInsolePressureSensorLabel("midInside", "母趾球", "Ball (medial)");
    private static final OrpheInsolePressureSensorLabel TOE_OUTSIDE =
            new OrpheInsolePressureSensorLabel("toeOutside", "つま先外側", "Toe (lateral)");
    private static final OrpheInsolePressureSensorLabel HEEL =
            new OrpheInsolePressureSensorLabel("heel", "踵", "Heel");

    /** INSL1.0（旧配置）のch1〜6の呼び名。 */
    private static final OrpheInsolePressureSensorLabel[] INSL1_0 = {
            TOE_INSIDE,
            MID_INSIDE,
            TOE_OUTSIDE,
            new OrpheInsolePressureSensorLabel("center", "中足部中央", "Midfoot (center)"),
            new OrpheInsolePressureSensorLabel("midOutside", "中足部外側", "Midfoot (lateral)"),
            HEEL,
    };

    /** INSL1.1（新配置）のch1〜6の呼び名。 */
    private static final OrpheInsolePressureSensorLabel[] INSL1_1 = {
            TOE_INSIDE,
            MID_INSIDE,
            TOE_OUTSIDE,
            new OrpheInsolePressureSensorLabel("midOutside", "小趾球", "Ball (lateral)"),
            new OrpheInsolePressureSensorLabel("archOutside", "土踏まず外側", "Arch (lateral)"),
            HEEL,
    };

    /**
     * ハードウェア版に合ったch1〜6の呼び名を返します。
     *
     * @param revision ハードウェア版。
     * @return ch1〜6の順の呼び名（呼び出しごとに新しい配列）。
     */
    @NonNull
    public static OrpheInsolePressureSensorLabel[] forRevision(
            @NonNull final OrpheInsoleHardwareRevision revision
    ) {
        return (revision == OrpheInsoleHardwareRevision.INSL1_1 ? INSL1_1 : INSL1_0).clone();
    }

    @NonNull
    @Override
    public String toString() {
        return key;
    }
}
