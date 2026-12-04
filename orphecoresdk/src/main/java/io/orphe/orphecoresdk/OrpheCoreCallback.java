package io.orphe.orphecoresdk;

import android.bluetooth.BluetoothDevice;

import androidx.annotation.NonNull;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * ORPHE COREに対するコールバックを指定します。これを定義してOrpheオブジェクトを作成するときに渡します。
 */
public abstract class OrpheCoreCallback implements OrpheCallback {

    /**
     * センサーの値がNotifyで取得されたときのコールバック。
     *
     * @param sensorValues １回のNotifyで送られたセンサー値が入ります。（１度に複数送信されることもあります）
      */
    public void gotSensorValues(OrpheSensorValue[] sensorValues) {

    }

    /**
     * fifo受信中に値が更新された直後のコールバック。
     * 既存実装との互換性のため、既定では今回差分を配列版へ転送します。
     *
     * @param update 今回差分とSDK内で再計算・マージ済みの全値
     */
    public void gotSensorValues(@NonNull OrpheSensorValueUpdate update) {
        gotSensorValues(update.getDeltaValues());
    }

    /**
     * 現在のシリアルナンバーの値がNotifyで取得されたときのコールバック。
     *
     * @param currentSerialNumber 現在のシリアルナンバー。
     */
    public void gotCurrentSerialNumber(int currentSerialNumber) {

    }

    /**
     * 特定のシリアルナンバーが見つからなかった場合のコールバック
     *
     * @param serialNumber 見つからなかったシリアルナンバー
     */
    public void sensorValueIsNotFound(int serialNumber){

    }

    /**
     * request / fifo受信の準備に失敗したときのコールバック。
     * SDKはモード切替と受信準備を自動でやり直しますが、上限回数を超えても切り替わらない場合に呼ばれます。
     * この状態ではfifoの欠損回収は行われず、Realtimeパケットは破棄されます。
     *
     * @param receiveMode 設定されている受信方式
     * @param error 失敗の理由
     */
    public void onReceiveModeError(
            @NonNull OrpheSensorReceiveMode receiveMode,
            @NonNull OrpheReceiveModeError error
    ) {

    }

    /**
     * ORPHE COREのDeviceInfoが取得されたときのコールバック。
     * DeviceInfo中にバッテリーの情報が含まれます。
     *
     * @param deviceInfo 取得されたDeviceInfoの値。
     */
    public void gotDeviceInfo(DeviceInfoValue deviceInfo) {

    }

    /**
     * {@link Orphe#getCurrentDateTime()}でデバイスの時刻が取得されたときのコールバック。
     * ミリ秒は10ms単位です。
     *
     * @param dateTime デバイスの時刻。
     */
    public void gotDeviceDateTime(LocalDateTime dateTime) {

    }

    /**
     * スキャンされたときのコールバック。
     *
     * @param bluetoothDevice スキャンされたBluetoothDeviceが渡されます。
     * @param meta スキャンされたメタデータが渡されます。
     */
    public void onScan(BluetoothDevice bluetoothDevice, OrpheScanedMeta meta) {
    }

    /**
     * 接続されたときのコールバック。
     *
     * @param bluetoothDevice 接続されたBluetoothDeviceが渡されます。
     */
    public void onConnect(BluetoothDevice bluetoothDevice) {
    }

    /**
     * 切断されたときのコールバック。
     *
     * @param bluetoothDevice 切断されたBluetoothDeviceが渡されます。
     */
    public void onDisconnect(BluetoothDevice bluetoothDevice) {

    }

    /**
     * Notifyの取得が開始されたときのコールバック。
     *
     * @param characteristicUuid 対応するNotifyのキャラクタリスティックUUID。
     */
    public void onStartNotify(UUID characteristicUuid) {

    }

    /**
     * Notifyの取得が終了したときのコールバック。
     *
     * @param characteristicUuid 対応するNotifyのキャラクタリスティックUUID。
     */
    public void onStopNotify(UUID characteristicUuid) {

    }
}
