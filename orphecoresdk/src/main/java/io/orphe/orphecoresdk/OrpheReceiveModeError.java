package io.orphe.orphecoresdk;

/**
 * request / fifo受信の準備に失敗した理由。
 * {@link OrpheCoreCallback#onReceiveModeError(OrpheSensorReceiveMode, OrpheReceiveModeError)}で通知されます。
 */
public enum OrpheReceiveModeError {
    /**
     * モード切替を繰り返してもORPHE COREがRealtime送信のまま切り替わりませんでした。
     * この状態ではFIFOの欠損回収は行われません。ファームウェアがrequestモードに対応しているか確認してください。
     */
    modeChangeFailed,

    /**
     * FIFO開始前の蓄積リセット（stop / clear / start accumulation）に応答がありませんでした。
     */
    fifoInitializationFailed
}
