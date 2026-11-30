package io.orphe.orphecoresdk;

/**
 * ORPHE INSOLEの圧力センサーのチャンネル。
 *
 * 名前はINSL1.0の配置に由来します。INSL1.1では{@link #center}（ch4）が小趾球、
 * {@link #midOutside}（ch5）が土踏まず外側です。部位名は{@link OrpheInsoleHardwareRevision#pressureSensorLabels()}で取得できます。
 */
public enum OrpheInsoleSensorPosition {
    /** ch1: つま先内側。 */
    toeInside,
    /** ch2: 母趾球。 */
    midInside,
    /** ch3: つま先外側。 */
    toeOutside,
    /** ch4: INSL1.0では中足部中央、INSL1.1では小趾球。 */
    center,
    /** ch5: INSL1.0では中足部外側、INSL1.1では土踏まず外側。 */
    midOutside,
    /** ch6: 踵。 */
    heel;
}
