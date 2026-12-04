package io.orphe.orphecoresdk;

import androidx.annotation.NonNull;

import java.util.ArrayDeque;

/**
 * GATTのread/write/descriptor writeを1件ずつ直列に実行する。
 *
 * <p>AndroidのBluetoothGattは同時に1つの操作しか受け付けず、実行中に次の操作を発行すると
 * BUSYで黙って失敗する。時刻同期とモード切替のように連続して書き込むと、後の書き込みが
 * 失われてORPHE COREがRealtime送信のままになることがあるため、完了コールバックを待ってから
 * 次の操作を発行する。</p>
 *
 * <p>Handlerに依存しないよう、時刻は呼び出し側から渡す。すべてのメソッドは同じスレッドから
 * 呼び出すこと。</p>
 */
final class OrpheGattOperationQueue {
    /** 完了コールバックが来ない場合に次の操作へ進むまでの時間。 */
    static final long OPERATION_TIMEOUT_MILLIS = 1000L;
    /** 発行に失敗（BUSYなど）した操作を再発行する間隔。 */
    static final long RETRY_INTERVAL_MILLIS = 50L;
    /** 発行に失敗した操作を諦めるまでの試行回数。 */
    static final int MAX_ATTEMPTS = 10;
    /** 未処理の操作がこの件数を超えたら古いものから破棄する。 */
    static final int MAX_PENDING_OPERATIONS = 64;

    interface Operation {
        /**
         * GATT操作を発行する。
         *
         * @return 発行できた場合はtrue。BUSYなどで発行できなかった場合はfalse。
         */
        boolean execute();

        /** ログ用の説明。 */
        @NonNull
        String describe();
    }

    interface Listener {
        /** 操作を諦めた（発行失敗が続いた、またはキューあふれ）ときに呼ばれる。 */
        void onDropped(@NonNull Operation operation, @NonNull String reason);
    }

    @NonNull private final Listener listener;
    private final ArrayDeque<Operation> pending = new ArrayDeque<>();

    private Operation current;
    private boolean currentIssued;
    private int currentAttempts;
    private long currentDeadlineMillis;
    private long nextAttemptAtMillis;

    OrpheGattOperationQueue(@NonNull final Listener listener) {
        this.listener = listener;
    }

    /** 操作を末尾に追加し、実行中の操作がなければすぐに発行する。 */
    void enqueue(@NonNull final Operation operation, final long nowMillis) {
        pending.addLast(operation);
        while (pending.size() > MAX_PENDING_OPERATIONS) {
            listener.onDropped(pending.removeFirst(), "queue overflow");
        }
        if (current == null) {
            advance(nowMillis);
        }
    }

    /** 実行中の操作の完了コールバック（成否を問わない）を受けて次へ進む。 */
    void onOperationComplete(final long nowMillis) {
        if (current == null || !currentIssued) {
            return;
        }
        current = null;
        advance(nowMillis);
    }

    /** 再発行とタイムアウトを処理する。 */
    void tick(final long nowMillis) {
        if (current == null) {
            return;
        }
        if (currentIssued) {
            if (nowMillis >= currentDeadlineMillis) {
                // 完了コールバックが来ない場合も止まらないように次へ進む。
                current = null;
                advance(nowMillis);
            }
            return;
        }
        if (nowMillis >= nextAttemptAtMillis) {
            issue(nowMillis);
        }
    }

    /**
     * 次にtickが必要になるまでの時間。何も実行していなければ-1。
     */
    long nextTickDelayMillis(final long nowMillis) {
        if (current == null) {
            return -1L;
        }
        final long target = currentIssued ? currentDeadlineMillis : nextAttemptAtMillis;
        return Math.max(1L, target - nowMillis);
    }

    boolean isIdle() {
        return current == null && pending.isEmpty();
    }

    int pendingCount() {
        return pending.size() + (current != null ? 1 : 0);
    }

    /** 接続断などで全操作を破棄する。 */
    void clear() {
        pending.clear();
        current = null;
        currentIssued = false;
        currentAttempts = 0;
    }

    private void advance(final long nowMillis) {
        while (current == null && !pending.isEmpty()) {
            current = pending.removeFirst();
            currentIssued = false;
            currentAttempts = 0;
            issue(nowMillis);
        }
    }

    private void issue(final long nowMillis) {
        final Operation operation = current;
        currentAttempts++;
        boolean issued;
        try {
            issued = operation.execute();
        } catch (RuntimeException e) {
            issued = false;
        }
        if (current != operation) {
            // execute内でclearされた場合など。
            return;
        }
        if (issued) {
            currentIssued = true;
            currentDeadlineMillis = nowMillis + OPERATION_TIMEOUT_MILLIS;
            return;
        }
        if (currentAttempts >= MAX_ATTEMPTS) {
            current = null;
            listener.onDropped(operation, "failed to issue " + currentAttempts + " times");
            advance(nowMillis);
            return;
        }
        nextAttemptAtMillis = nowMillis + RETRY_INTERVAL_MILLIS;
    }
}
