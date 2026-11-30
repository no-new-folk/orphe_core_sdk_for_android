package io.orphe.orphecoresdk;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * ORPHE INSOLEのハードウェア版（圧力センサーの配置）。
 *
 * <table>
 *     <caption>チャンネルと部位の対応</caption>
 *     <tr><th>ch</th><th>INSL1_0</th><th>INSL1_1</th></tr>
 *     <tr><td>1</td><td>つま先内側</td><td>つま先内側</td></tr>
 *     <tr><td>2</td><td>母趾球</td><td>母趾球</td></tr>
 *     <tr><td>3</td><td>つま先外側</td><td>つま先外側</td></tr>
 *     <tr><td>4</td><td>中足部中央</td><td>小趾球</td></tr>
 *     <tr><td>5</td><td>中足部外側</td><td>土踏まず外側</td></tr>
 *     <tr><td>6</td><td>踵</td><td>踵</td></tr>
 * </table>
 */
public enum OrpheInsoleHardwareRevision {
    /** 旧配置（ch4: 中足部中央、ch5: 中足部外側）。 */
    INSL1_0("INSL1.0"),
    /** 新配置（ch4: 小趾球、ch5: 土踏まず外側）。 */
    INSL1_1("INSL1.1");

    /** 表示名（{@code INSL1.0} / {@code INSL1.1}）。 */
    @NonNull public final String label;

    OrpheInsoleHardwareRevision(@NonNull final String label) {
        this.label = label;
    }

    /** INSOLEのFWを表すビルド識別子の目印。 */
    private static final String INSOLE_BUILD_ID_MARKER = "INSL";
    /** INSL1.1とみなすFWバージョン（{@code INSL-1-0001}）のmajor。 */
    private static final int INSL1_1_MAJOR = 1;
    /** INSL1.1とみなすFWバージョン（{@code INSL-1-0001}）のminor。 */
    private static final int INSL1_1_MINOR = 1;

    /**
     * バージョンだけではINSL1.0に見えるが、INSL1.1として扱うFW
     * （{@code O-L4R5-35xx-BC-INSL-1-0000-20260622-01}）。
     * 各要素は {major, minor, releaseDate, patch}。
     */
    private static final int[][] INSL1_1_EXCEPTIONS = {
            {1, 0, 20260622, 1},
    };

    /**
     * FW情報からハードウェア版を判定します。
     * {@code INSL-1-0001}と例外の1件がINSL1.1、それ以外とFW不明はINSL1.0です。
     *
     * @param firmware FW情報。読み取れなかった場合はnull。
     * @return ハードウェア版。
     */
    @NonNull
    public static OrpheInsoleHardwareRevision from(@Nullable final OrpheFirmwareInfo firmware) {
        if (firmware == null
                || !firmware.buildId.replace("-", "").contains(INSOLE_BUILD_ID_MARKER)) {
            return INSL1_0;
        }
        if (firmware.major == INSL1_1_MAJOR && firmware.minor == INSL1_1_MINOR) {
            return INSL1_1;
        }
        for (final int[] exception : INSL1_1_EXCEPTIONS) {
            if (firmware.major == exception[0]
                    && firmware.minor == exception[1]
                    && firmware.releaseDate == exception[2]
                    && firmware.patch == exception[3]) {
                return INSL1_1;
            }
        }
        return INSL1_0;
    }

    /**
     * このハードウェア版のch1〜6の呼び名を返します。
     *
     * @return ch1〜6の順の呼び名。
     */
    @NonNull
    public OrpheInsolePressureSensorLabel[] pressureSensorLabels() {
        return OrpheInsolePressureSensorLabel.forRevision(this);
    }
}
