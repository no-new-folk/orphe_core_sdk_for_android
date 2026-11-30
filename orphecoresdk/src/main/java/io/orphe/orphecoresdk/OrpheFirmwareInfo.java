package io.orphe.orphecoresdk;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * GET_FW_NAMEキャラクタリスティックから読み取ったファームウェア情報。
 *
 * ペイロードは23バイト固定で、先頭15バイトがビルド識別子のASCII、
 * 残りがバージョンとビルド日付の数値（ビッグエンディアン）です。
 */
public final class OrpheFirmwareInfo {
    /** GET_FW_NAMEのペイロード長[byte]。 */
    public static final int BYTE_LENGTH = 23;

    private static final int BUILD_ID_LENGTH = 15;

    /** ビルド識別子（機種・用途を表す文字列部分。例: {@code OL4R535xxBCINSL}）。 */
    @NonNull public final String buildId;
    /** メインバージョン。 */
    public final int major;
    /** サブバージョン。 */
    public final int minor;
    /** パッチ番号。 */
    public final int patch;
    /** リリース日を{@code YYYYMMDD}の整数にしたもの（例: {@code 20260622}）。 */
    public final int releaseDate;
    /** 表示・ログ用のビルド名（例: {@code OL4R535xxBCINSL-1-0001-20261005-01}）。 */
    @NonNull public final String name;

    public OrpheFirmwareInfo(
            @NonNull final String buildId,
            final int major,
            final int minor,
            final int releaseDate,
            final int patch
    ) {
        this.buildId = buildId;
        this.major = major;
        this.minor = minor;
        this.releaseDate = releaseDate;
        this.patch = patch;
        this.name = String.format(
                Locale.US, "%s-%d-%04d-%08d-%02d", buildId, major, minor, releaseDate, patch);
    }

    /**
     * GET_FW_NAMEのペイロードをデコードします。
     *
     * @param bytes 読み取ったペイロード。
     * @return デコード結果。長さ不足や日付が不正な場合（未書き込み・別形式）はnull。
     */
    @Nullable
    public static OrpheFirmwareInfo fromBytes(@Nullable final byte[] bytes) {
        if (bytes == null || bytes.length < BYTE_LENGTH) {
            return null;
        }
        final int year = uint16(bytes, 18);
        final int month = uint8(bytes, 20);
        final int day = uint8(bytes, 21);
        if (year < 2000 || year > 2199 || month < 1 || month > 12 || day < 1 || day > 31) {
            return null;
        }
        final StringBuilder buildId = new StringBuilder();
        for (int i = 0; i < BUILD_ID_LENGTH; i++) {
            final int code = uint8(bytes, i);
            if (code < 0x20 || code > 0x7e) {
                break;
            }
            buildId.append((char) code);
        }
        return new OrpheFirmwareInfo(
                buildId.toString(),
                uint8(bytes, 15),
                uint16(bytes, 16),
                year * 10000 + month * 100 + day,
                uint8(bytes, 22)
        );
    }

    @NonNull
    @Override
    public String toString() {
        return name;
    }

    private static int uint8(final byte[] bytes, final int index) {
        return bytes[index] & 0xff;
    }

    private static int uint16(final byte[] bytes, final int index) {
        return (uint8(bytes, index) << 8) | uint8(bytes, index + 1);
    }
}
