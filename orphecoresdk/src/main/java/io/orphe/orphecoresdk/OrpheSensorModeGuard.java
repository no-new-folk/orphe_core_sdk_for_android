package io.orphe.orphecoresdk;

/**
 * request / fifo受信中に、ORPHE COREがRealtime送信のまま切り替わっていないことを検出する。
 *
 * <p>モード切替コマンド（{13, 2}）にはACKがないため、書き込みが失われても気付けない。
 * 切替後の猶予時間を過ぎてもRealtimeパケット（0x32）が届く場合はモード未反映とみなし、
 * 上限回数までモード切替と受信準備をやり直す。</p>
 *
 * <p>FIFO初期化（stop / clear / start accumulation）のACKが返らない場合も同じ回数枠でやり直す。</p>
 */
final class OrpheSensorModeGuard {
    /** モード切替コマンドを送ってから、0x32を「切替途中の残り」として許容する時間。 */
    static final long GRACE_PERIOD_MILLIS = 1500L;
    /** やり直しの最大回数。 */
    static final int MAX_REAPPLY_COUNT = 5;

    enum Action {
        /** 何もしない（猶予中、または監視対象外）。 */
        none,
        /** モード切替と受信準備をやり直す。 */
        reapply,
        /** やり直し回数の上限に達した。 */
        failed
    }

    private boolean active;
    private boolean failed;
    private int reapplyCount;
    private long graceUntilMillis;

    /** request / fifoへの切替を開始したときに呼ぶ。やり直し回数をリセットする。 */
    void start(final long nowMillis) {
        active = true;
        failed = false;
        reapplyCount = 0;
        graceUntilMillis = nowMillis + GRACE_PERIOD_MILLIS;
    }

    /** Realtime受信に戻したとき、または切断時に呼ぶ。 */
    void stop() {
        active = false;
        failed = false;
        reapplyCount = 0;
        graceUntilMillis = 0L;
    }

    /** モード切替コマンドを（再）送信した時刻を記録する。 */
    void onModeCommandSent(final long nowMillis) {
        graceUntilMillis = nowMillis + GRACE_PERIOD_MILLIS;
    }

    /** request / fifo中に0x32を受信したときに呼ぶ。 */
    Action onRealtimePacket(final long nowMillis) {
        if (!active || failed || nowMillis < graceUntilMillis) {
            return Action.none;
        }
        return nextAction(nowMillis);
    }

    /**
     * request / fifo用のパケット（0x36など）を受信したときに呼ぶ。
     * 切替が反映されたとみなし、やり直し回数をリセットする。
     */
    void onRequestPacket() {
        if (!active) {
            return;
        }
        failed = false;
        reapplyCount = 0;
    }

    /** FIFO初期化がACK待ちで失敗したときに呼ぶ。 */
    Action onInitializationFailed(final long nowMillis) {
        if (!active || failed) {
            return Action.none;
        }
        return nextAction(nowMillis);
    }

    boolean isActive() {
        return active;
    }

    boolean hasFailed() {
        return failed;
    }

    int reapplyCount() {
        return reapplyCount;
    }

    private Action nextAction(final long nowMillis) {
        if (reapplyCount >= MAX_REAPPLY_COUNT) {
            failed = true;
            return Action.failed;
        }
        reapplyCount++;
        // やり直し中に届く0x32で連続して判定しないよう、次の送信まで猶予を延ばす。
        graceUntilMillis = nowMillis + GRACE_PERIOD_MILLIS;
        return Action.reapply;
    }
}
