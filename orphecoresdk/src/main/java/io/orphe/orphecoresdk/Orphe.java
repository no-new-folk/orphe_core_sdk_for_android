package io.orphe.orphecoresdk;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * ORPHE COREを管理します。
 * インスタンス化したあと[startScan]で対応しているORPHE COREを探し、[connect]で接続します。
 * [disconnect]で切断します。
 */
public class Orphe {
    private static final String TAG = Orphe.class.getSimpleName();
    private static final long SCAN_PERIOD = 20000; // スキャンの期間（ミリ秒）
    private static final int SYNC_DATE_TIME_TRY_COUNT = 3;
    private static final long SYNC_DATE_TIME_WAIT_MS = 100;
    private static final long SENSOR_COMMAND_INTERVAL_MS = 100L;
    private final Context mContext;
    private final OrpheCoreCallback mOrpheCallback;
    private BluetoothLeScanner mBluetoothLeScanner;
    private BluetoothDevice mBluetoothDevice;
    private BluetoothGatt mBluetoothGatt;
    private final Handler mHandler = new Handler();
    public final OrpheSidePosition sidePosition;

    private OrpheSensorValue mLatestValue;

    private int mLatestSerialNumber;
    private LocalDateTime mLatestSerialNumberTime;
    private boolean mSyncDateTimeInProgress;
    private int mSyncDateTimeReadCount;
    private long mSyncDateTimeTotalRttMillis;
    private long mSyncDateTimeReadStartMillis;
    private BluetoothGattCharacteristic mSyncDateTimeCharacteristic;

    private boolean mDebugMode;
    private OrpheCoreSensorConfig mSensorConfig;
    private OrpheFifoRequester<OrpheSensorValue[]> mFifoRequester;
    private OrpheFifoInitializer mFifoInitializer;
    private OrpheSensorValueAccumulator mFifoValues =
            new OrpheSensorValueAccumulator();
    private final OrpheQuaternionTimeline<OrpheSensorValue> mQuaternionTimeline =
            OrpheQuaternionTimelines.forCore();
    private boolean mRequestLoopStarted;
    private boolean mClosed;
    private final OrpheSensorModeGuard mModeGuard = new OrpheSensorModeGuard();
    private final OrpheGattOperationQueue mGattQueue = new OrpheGattOperationQueue(
            (operation, reason) -> {
                Log.w(TAG, "Dropped GATT operation " + operation.describe() + ": " + reason);
                if (operation instanceof GattOperation) {
                    ((GattOperation) operation).onDropped();
                }
            }
    );
    private final Runnable mGattQueueRunnable = new Runnable() {
        @Override
        public void run() {
            mGattQueue.tick(System.currentTimeMillis());
            scheduleGattQueueTick();
        }
    };

    /** {@link OrpheGattOperationQueue}に載せるGATT操作。 */
    private abstract static class GattOperation implements OrpheGattOperationQueue.Operation {
        @NonNull private final String description;

        GattOperation(@NonNull final String description) {
            this.description = description;
        }

        @NonNull
        @Override
        public String describe() {
            return description;
        }

        /** 発行できずに破棄されたときに呼ばれる。 */
        void onDropped() {
        }
    }
    private final Runnable mRequestLoopRunnable = () -> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestLatestSensorValueForFifoMode();
        }
    };
    private final Runnable mFifoInitializationRunnable = new Runnable() {
        @Override
        public void run() {
            if (mFifoInitializer == null || !mFifoInitializer.isRunning()) {
                return;
            }
            mFifoInitializer.tick(System.currentTimeMillis());
            mHandler.postDelayed(this, SENSOR_COMMAND_INTERVAL_MS);
        }
    };

    /**
     * 加速度レンジ
     */
    public final OrpheAccRange accRange;

    /**
     * ジャイロレンジ
     */
    public final OrpheGyroRange gyroRange;

    /**
     * 現在の接続ステータスを返します。
     *
     * @return 現在の接続ステータス
     */
    public OrpheCoreStatus status(){
        return mStatus;
    }

    @NonNull
    private OrpheCoreStatus mStatus = OrpheCoreStatus.none;

    /**
     * 対応する[BluetoothDevice]を返します。
     *
     * @return 対応する[BluetoothDevice]
     */
    public BluetoothDevice device() { return mBluetoothDevice; }

    /**
     * 最新の[OrpheSensorValue]を返します。
     *
     * @return 最新の[OrpheSensorValue]
     */
    public OrpheSensorValue getLatestValue() {
        return mLatestValue;
    }

    /** 現在のfifoセッションで取得した、姿勢再計算済みの全値を返します。 */
    @NonNull
    public OrpheSensorValue[] getFifoValues() {
        return mFifoValues.snapshot();
    }

    /**
     * 最新のシリアルナンバーを取得します。
     *
     * @return 最新のシリアルナンバー
     */
    public int getLatestSerialNumber() { return mLatestSerialNumber; }

    /**
     * 最新のシリアルナンバーを取得した日時を取得します。
     *
     * @return 最新のシリアルナンバーを取得した日時
     */
    public LocalDateTime getLatestSerialNumberTime() { return mLatestSerialNumberTime; }

    /**
     * 現在のDeviceInfoを返します。
     *
     * @return 現在のDeviceInfo。
     */
    public DeviceInfoValue deviceInfo() { return mDeviceInfo; }

    private DeviceInfoValue mDeviceInfo = new DeviceInfoValue(
            OrpheBatteryStatus.unknown,
            OrpheSidePosition.both,
            OrpheLogRecordingMode.stop,
            false,
            OrpheLedBrightness.off,
            60,
            OrpheAccRange.range16,
            OrpheGyroRange.range2000
    );


    /**
     * ORPHE COREを管理します。
     * インスタンス化したあと[startScan]で対応しているORPHE COREを探し、[connect]で接続します。
     * [disconnect]で切断します。
     *
     * @param context コンテキスト
     * @param orpheCallback コールバック引数
     * @param sidePosition この[Orphe]に対応する取り付け位置
     * @param accRange 加速度レンジの設定
     * @param gyroRange ジャイロレンジの設定
     * @param debugMode デバッグモード
     */
    public Orphe(@NonNull final Context context, @NonNull final OrpheCoreCallback orpheCallback, @NonNull final OrpheSidePosition sidePosition, @NonNull final OrpheAccRange accRange, @NonNull final OrpheGyroRange gyroRange, boolean debugMode) {
        this(context, orpheCallback, sidePosition, accRange, gyroRange, debugMode, OrpheCoreSensorConfig.DEFAULT);
    }

    public Orphe(
            @NonNull final Context context,
            @NonNull final OrpheCoreCallback orpheCallback,
            @NonNull final OrpheSidePosition sidePosition,
            @NonNull final OrpheAccRange accRange,
            @NonNull final OrpheGyroRange gyroRange,
            boolean debugMode,
            @NonNull final OrpheCoreSensorConfig sensorConfig
    ) {
        mContext = context;
        mOrpheCallback = orpheCallback;
        this.sidePosition = sidePosition;
        this.accRange = accRange;
        this.gyroRange = gyroRange;
        mDebugMode = debugMode;
        mSensorConfig = sensorConfig;
        createFifoInitializer();
        createFifoRequester();
        BluetoothAdapter bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        if (bluetoothAdapter == null) {
            Log.e(TAG, "Unable to obtain a BluetoothAdapter.");
        } else {
            mBluetoothLeScanner = bluetoothAdapter.getBluetoothLeScanner();
            if (mBluetoothLeScanner == null) {
                Log.e(TAG, "Unable to obtain a BluetoothLeScanner.");
            }
        }
        mBluetoothDevice = null;
    }

    public Orphe(
            @NonNull final Context context,
            @NonNull final OrpheCoreCallback orpheCallback,
            @NonNull final OrpheSidePosition sidePosition,
            @NonNull final OrpheCoreSensorConfig sensorConfig
    ) {
        this(
                context,
                orpheCallback,
                sidePosition,
                OrpheAccRange.range16,
                OrpheGyroRange.range2000,
                false,
                sensorConfig
        );
    }

    /** センサー値受信設定を変更します。接続中の場合は直ちに反映します。 */
    public void setSensorConfig(@NonNull final OrpheCoreSensorConfig sensorConfig) {
        final OrpheSensorReceiveMode previousMode = mSensorConfig.receiveMode;
        stopRequestLoop();
        mQuaternionTimeline.clear();
        mSensorConfig = sensorConfig;
        createFifoRequester();
        if (mStatus == OrpheCoreStatus.connected) {
            cancelRequestingSensorDataInternal();
            if (previousMode != OrpheSensorReceiveMode.realtime
                    && sensorConfig.receiveMode == OrpheSensorReceiveMode.realtime) {
                stopAccumulation();
            }
            applySensorConfigAfterNotificationStarted();
        }
    }

    /**
     * ORPHE COREを管理します。
     * インスタンス化したあと[startScan]で対応しているORPHE COREを探し、[connect]で接続します。
     * [disconnect]で切断します。
     *
     * @param context コンテキスト
     * @param orpheCallback コールバック引数
     * @param sidePosition この[Orphe]に対応する取り付け位置
     * @param accRange 加速度レンジの設定
     * @param gyroRange ジャイロレンジの設定
     */
    public Orphe(@NonNull final Context context, @NonNull final OrpheCoreCallback orpheCallback, @NonNull final OrpheSidePosition sidePosition, @NonNull final OrpheAccRange accRange, @NonNull final OrpheGyroRange gyroRange) {
        this(context, orpheCallback, sidePosition, accRange, gyroRange, false);
    }

    /**
     * ORPHE COREを管理します。
     * インスタンス化したあと[startScan]で対応しているORPHE COREを探し、[connect]で接続します。
     * [disconnect]で切断します。
     *
     * @param context コンテキスト
     * @param orpheCallback コールバック引数
     * @param sidePosition この[Orphe]に対応する取り付け位置
     */
    public Orphe(@NonNull final Context context, @NonNull final OrpheCoreCallback orpheCallback, @NonNull final OrpheSidePosition sidePosition) {
        this(context, orpheCallback, sidePosition, OrpheAccRange.range16, OrpheGyroRange.range2000);
    }

    /**
     * ORPHE COREのスキャンを開始します。
     * 見つかった場合は[OrpheCallback.onScan]に対応する[BluetoothDevice]が渡されます。
     */
    @SuppressLint("MissingPermission")
    public void startScan() {
        if (mClosed || mBluetoothLeScanner == null) {
            return;
        }
        if(mStatus == OrpheCoreStatus.disconnecting || mStatus == OrpheCoreStatus.connected || mStatus == OrpheCoreStatus.connecting){
            return;
        }
        if (mStatus == OrpheCoreStatus.scanned) {
            mBluetoothLeScanner.stopScan(scanCallback);
            mStatus = OrpheCoreStatus.none;
        }
        // if (mBluetoothDevice != null) {
        //    mOrpheCallback.onScan(mBluetoothDevice);
        //    connect(mBluetoothDevice);
        //    return;
        // }
        mHandler.postDelayed(() -> {
            if (mStatus == OrpheCoreStatus.scanned) {
                mBluetoothLeScanner.stopScan(scanCallback);
                mStatus = OrpheCoreStatus.none;
                mOrpheCallback.onScan(null, null);
            }
        }, SCAN_PERIOD);

        Log.d(TAG, "begin startScan");
        mStatus = OrpheCoreStatus.scanned;
        // ORPHE COREはアドバタイズにサービスUUIDを含めないため、UUIDでフィルタすると見つかりません。
        // フィルタせずにスキャンし、アドバタイズ名（CR-）で判定します。
        final ScanSettings scanSettings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .build();
        mBluetoothLeScanner.startScan(null, scanSettings, scanCallback);
    }

    /**
     * ORPHE COREのスキャンを停止します。
     */
    @SuppressLint("MissingPermission")
    public void stopScan() {
        if(mStatus == OrpheCoreStatus.none){
            return;
        }
        if (mBluetoothGatt != null) {
            mBluetoothGatt.disconnect();
        }
        mBluetoothDevice = null;
        if (mStatus == OrpheCoreStatus.scanned) {
            mBluetoothLeScanner.stopScan(scanCallback);
            mStatus = OrpheCoreStatus.none;
        }
    }


    /**
     * ORPHE COREを切断します。
     */
    @SuppressLint("MissingPermission")
    public void disconnect() {
        if(mStatus != OrpheCoreStatus.connected){
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && mSensorConfig.receiveMode != OrpheSensorReceiveMode.realtime) {
            stopAccumulation();
        }
        stopRequestLoop();
        mModeGuard.stop();
        mQuaternionTimeline.clear();
        mStatus = OrpheCoreStatus.disconnecting;
        if (mBluetoothGatt != null) {
            mBluetoothGatt.disconnect();
        }
        mBluetoothDevice = null;
    }

    /**
     * 接続する[BluetoothDevice]を渡してORPHE CORE接続します。
     *
     * @param device [OrpheCallback.onScan]で渡された[BluetoothDevice]
     */
    @SuppressLint("MissingPermission")
    public void connect(BluetoothDevice device) {
        if (mClosed || device == null || mBluetoothLeScanner == null) {
            return;
        }
        if(mStatus == OrpheCoreStatus.connected || mStatus == OrpheCoreStatus.connecting || mStatus == OrpheCoreStatus.disconnecting){
            return;
        }
        mBluetoothLeScanner.stopScan(scanCallback);
        if (mBluetoothGatt != null && mBluetoothGatt.getDevice().equals(device)) {
            Log.d(TAG, "BluetoothGatt already exists, try to connect");
            mStatus = OrpheCoreStatus.connecting;
            mBluetoothGatt.connect();
        } else {
            try {
                // connect to the GATT server on the device
                Log.d(TAG, "connect try to connect:" + device.getAddress());
                mBluetoothDevice = device;
                mStatus = OrpheCoreStatus.connecting;
                mBluetoothGatt = device.connectGatt(mContext, true, mBluetoothGattCallback);
            } catch (IllegalArgumentException e) {
                Log.w(TAG, "Device not found with provided address.");
            }
        }
    }

    /** BLEリソースとSDK内の遅延処理を解放します。このインスタンスは再利用できません。 */
    @SuppressLint("MissingPermission")
    public void close() {
        mClosed = true;
        mHandler.removeCallbacksAndMessages(null);
        stopRequestLoop();
        mModeGuard.stop();
        mGattQueue.clear();
        mQuaternionTimeline.clear();
        if (mBluetoothLeScanner != null && mStatus == OrpheCoreStatus.scanned) {
            mBluetoothLeScanner.stopScan(scanCallback);
        }
        if (mBluetoothGatt != null) {
            mBluetoothGatt.disconnect();
            mBluetoothGatt.close();
            mBluetoothGatt = null;
        }
        mBluetoothDevice = null;
        mStatus = OrpheCoreStatus.none;
    }

    /**
     * デバイスの設定情報を読み取ります。
     */
    @SuppressLint("MissingPermission")
    public void getDeviceInfo() {
        if (mStatus != OrpheCoreStatus.connected || mBluetoothGatt == null) {
            return;
        }
        BluetoothGattService service = mBluetoothGatt.getService(GattUUIDDefine.UUID_SERVICE_ORPHE_INFORMATION);
        if (service == null) {
            Log.d(TAG, "Could not get service: " + GattUUIDDefine.UUID_SERVICE_ORPHE_INFORMATION.toString());
            return;
        }
        BluetoothGattCharacteristic characteristic = service.getCharacteristic(GattUUIDDefine.UUID_CHAR_ORPHE_DEVICE_INFORMATION);
        if (characteristic == null) {
            Log.d(TAG, "Could not get characteristic: " + GattUUIDDefine.UUID_CHAR_ORPHE_DEVICE_INFORMATION.toString());
            return;
        }
        enqueueRead(characteristic, "read DEVICE_INFORMATION", null, null);
    }

    private void setDeviceInfo(byte[] value) {
        setDeviceInfo(value, null);
    }

    /**
     * DEVICE_INFORMATIONへ書き込みます。
     *
     * @param onIssued 書き込みを実際に発行できた直後に呼ばれる処理。
     */
    @SuppressLint("MissingPermission")
    private void setDeviceInfo(byte[] value, final Runnable onIssued) {
        if (mStatus != OrpheCoreStatus.connected || mBluetoothGatt == null) {
            return;
        }
        BluetoothGattService service = mBluetoothGatt.getService(GattUUIDDefine.UUID_SERVICE_ORPHE_INFORMATION);
        if (service == null) {
            Log.d(TAG, "Could not get service: " + GattUUIDDefine.UUID_SERVICE_ORPHE_INFORMATION.toString());
            return;
        }
        BluetoothGattCharacteristic characteristic = service.getCharacteristic(GattUUIDDefine.UUID_CHAR_ORPHE_DEVICE_INFORMATION);
        if (characteristic == null) {
            Log.d(TAG, "Could not get characteristic: " + GattUUIDDefine.UUID_CHAR_ORPHE_DEVICE_INFORMATION.toString());
            return;
        }
        enqueueWrite(characteristic, value, "setDeviceInfo:" + OrpheInsole.bytesToHex(value), onIssued);
    }

    /**
     * GATT操作をキューへ追加します。BLEのコールバックスレッドから呼ばれた場合も
     * {@link #mHandler}のスレッドで処理します。
     */
    private void enqueueGattOperation(@NonNull final GattOperation operation) {
        if (mHandler.getLooper() != Looper.myLooper()) {
            mHandler.post(() -> enqueueGattOperation(operation));
            return;
        }
        if (mClosed) {
            return;
        }
        mGattQueue.enqueue(operation, System.currentTimeMillis());
        scheduleGattQueueTick();
    }

    /** GATT操作の完了コールバック（成否を問わない）を受けて次の操作へ進めます。 */
    private void onGattOperationComplete() {
        mHandler.post(() -> {
            mGattQueue.onOperationComplete(System.currentTimeMillis());
            scheduleGattQueueTick();
        });
    }

    private void scheduleGattQueueTick() {
        mHandler.removeCallbacks(mGattQueueRunnable);
        final long delay = mGattQueue.nextTickDelayMillis(System.currentTimeMillis());
        if (delay >= 0L) {
            mHandler.postDelayed(mGattQueueRunnable, delay);
        }
    }

    private void clearGattQueue() {
        if (mHandler.getLooper() != Looper.myLooper()) {
            mHandler.post(this::clearGattQueue);
            return;
        }
        mHandler.removeCallbacks(mGattQueueRunnable);
        mGattQueue.clear();
    }

    @SuppressLint("MissingPermission")
    private void enqueueWrite(
            @NonNull final BluetoothGattCharacteristic characteristic,
            @NonNull final byte[] value,
            @NonNull final String description,
            final Runnable onIssued
    ) {
        enqueueGattOperation(new GattOperation(description) {
            @Override
            public boolean execute() {
                final BluetoothGatt gatt = mBluetoothGatt;
                if (mStatus != OrpheCoreStatus.connected || gatt == null) {
                    // 切断済みの操作は破棄して次へ進む。
                    return false;
                }
                final boolean issued;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    final int result = gatt.writeCharacteristic(
                            characteristic, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                    issued = result == BluetoothStatusCodes.SUCCESS;
                    if (mDebugMode) {
                        Log.d(TAG, description + " result=" + result);
                    }
                } else {
                    characteristic.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                    characteristic.setValue(value);
                    issued = gatt.writeCharacteristic(characteristic);
                    if (mDebugMode) {
                        Log.d(TAG, description + " result=" + issued);
                    }
                }
                if (issued && onIssued != null) {
                    onIssued.run();
                }
                return issued;
            }
        });
    }

    @SuppressLint("MissingPermission")
    private void enqueueRead(
            @NonNull final BluetoothGattCharacteristic characteristic,
            @NonNull final String description,
            final Runnable onIssued,
            final Runnable onDropped
    ) {
        enqueueGattOperation(new GattOperation(description) {
            @Override
            public boolean execute() {
                final BluetoothGatt gatt = mBluetoothGatt;
                if (mStatus != OrpheCoreStatus.connected || gatt == null) {
                    return false;
                }
                final boolean issued = gatt.readCharacteristic(characteristic);
                if (mDebugMode) {
                    Log.d(TAG, description + " result=" + issued);
                }
                if (issued && onIssued != null) {
                    onIssued.run();
                }
                return issued;
            }

            @Override
            void onDropped() {
                if (onDropped != null) {
                    onDropped.run();
                }
            }
        });
    }

    /**
     * デバイスの時間をアプリと同期します。
     */
    @RequiresApi(api = Build.VERSION_CODES.O)
    @SuppressLint("MissingPermission")
    public void syncDateTime(){
        if (mStatus != OrpheCoreStatus.connected || mBluetoothGatt == null) {
            return;
        }
        BluetoothGattService service = mBluetoothGatt.getService(GattUUIDDefine.UUID_SERVICE_ORPHE_INFORMATION);
        if (service == null) {
            Log.d(TAG, "Could not get service: " + GattUUIDDefine.UUID_SERVICE_ORPHE_INFORMATION.toString());
            return;
        }
        BluetoothGattCharacteristic characteristic = service.getCharacteristic(GattUUIDDefine.UUID_CHAR_ORPHE_DATE_TIME);
        if (characteristic == null) {
            Log.d(TAG, "Could not get characteristic: " + GattUUIDDefine.UUID_CHAR_ORPHE_DATE_TIME.toString());
            return;
        }
        mSyncDateTimeInProgress = true;
        mSyncDateTimeReadCount = 0;
        mSyncDateTimeTotalRttMillis = 0;
        mSyncDateTimeCharacteristic = characteristic;
        readDateTimeForSync();
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    @SuppressLint("MissingPermission")
    private void readDateTimeForSync() {
        if (!mSyncDateTimeInProgress || mStatus != OrpheCoreStatus.connected || mBluetoothGatt == null || mSyncDateTimeCharacteristic == null) {
            finishSyncDateTime();
            return;
        }
        enqueueRead(
                mSyncDateTimeCharacteristic,
                "read DATE_TIME for sync",
                () -> mSyncDateTimeReadStartMillis = System.currentTimeMillis(),
                () -> {
                    Log.d(TAG, "Could not read characteristic: " + GattUUIDDefine.UUID_CHAR_ORPHE_DATE_TIME.toString());
                    finishSyncDateTime();
                }
        );
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    private void handleSyncDateTimeRead() {
        if (!mSyncDateTimeInProgress) {
            return;
        }
        mSyncDateTimeTotalRttMillis += Math.max(0, System.currentTimeMillis() - mSyncDateTimeReadStartMillis);
        mSyncDateTimeReadCount++;
        if (mSyncDateTimeReadCount >= SYNC_DATE_TIME_TRY_COUNT) {
            finishSyncDateTime();
            return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(this::readDateTimeForSync, SYNC_DATE_TIME_WAIT_MS);
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    @SuppressLint("MissingPermission")
    private void finishSyncDateTime() {
        final BluetoothGattCharacteristic characteristic = mSyncDateTimeCharacteristic;
        final long offsetMillis = mSyncDateTimeReadCount > 0
                ? mSyncDateTimeTotalRttMillis / (mSyncDateTimeReadCount * 2L)
                : 0;
        mSyncDateTimeInProgress = false;
        mSyncDateTimeReadCount = 0;
        mSyncDateTimeTotalRttMillis = 0;
        mSyncDateTimeReadStartMillis = 0;
        mSyncDateTimeCharacteristic = null;
        if (mStatus != OrpheCoreStatus.connected || mBluetoothGatt == null || characteristic == null) {
            return;
        }
        final LocalDateTime now = LocalDateTime.now().plusNanos(offsetMillis * 1_000_000L);
        final byte[] value = OrpheDateTime.toBytes(now);
        enqueueWrite(characteristic, value, "write DATE_TIME", null);
    }

    /**
     * デバイスの時間を取得します。
     * 取得結果はコールバックの{@code gotDeviceDateTime}で通知されます。
     */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    @SuppressLint("MissingPermission")
    public void getCurrentDateTime(){
        if (mStatus != OrpheCoreStatus.connected || mBluetoothGatt == null) {
            return;
        }
        Log.d(TAG, "SyncTime: ");
        BluetoothGattService service = mBluetoothGatt.getService(GattUUIDDefine.UUID_SERVICE_ORPHE_INFORMATION);
        if (service == null) {
            Log.d(TAG, "Could not get service: " + GattUUIDDefine.UUID_SERVICE_ORPHE_INFORMATION.toString());
            return;
        }
        BluetoothGattCharacteristic characteristic = service.getCharacteristic(GattUUIDDefine.UUID_CHAR_ORPHE_DATE_TIME);
        if (characteristic == null) {
            Log.d(TAG, "Could not get characteristic: " + GattUUIDDefine.UUID_CHAR_ORPHE_DATE_TIME.toString());
            return;
        }
        enqueueRead(characteristic, "read DATE_TIME", null, null);
    }

    /**
     * センサーの取得モードを設定します。
     *
     * @param mode センサーの取得モード
     */
    public void setSensorRequestMode(OrpheSensorRequestMode mode) {
        if (mode == null) {
            return;
        }
        setDeviceInfo(new byte[]{13, (byte) mode.value});
    }

    private void applySensorConfigAfterNotificationStarted() {
        if (mSensorConfig.receiveMode != OrpheSensorReceiveMode.realtime) {
            mQuaternionTimeline.clear();
        }
        if (mSensorConfig.receiveMode == OrpheSensorReceiveMode.fifo) {
            mFifoValues = new OrpheSensorValueAccumulator();
        }
        mHandler.postDelayed(() -> {
            if (mClosed || mStatus != OrpheCoreStatus.connected) {
                return;
            }
            if (mSensorConfig.receiveMode == OrpheSensorReceiveMode.realtime) {
                mModeGuard.stop();
                setSensorRequestMode(OrpheSensorRequestMode.realtime);
                stopRequestLoop();
                return;
            }
            mModeGuard.start(System.currentTimeMillis());
            applyNonRealtimeMode();
        }, mSensorConfig.modeChangeDelayMillis);
    }

    /**
     * ORPHE COREをrequest送信へ切り替え、fifoなら蓄積のリセットと要求ループを、
     * requestなら蓄積を開始します。モード未反映を検出した場合のやり直しにも使います。
     */
    private void applyNonRealtimeMode() {
        setDeviceInfo(
                new byte[]{13, (byte) OrpheSensorRequestMode.request.value},
                () -> mModeGuard.onModeCommandSent(System.currentTimeMillis())
        );
        mHandler.postDelayed(() -> {
            if (mClosed
                    || mStatus != OrpheCoreStatus.connected
                    || mSensorConfig.receiveMode == OrpheSensorReceiveMode.realtime) {
                return;
            }
            if (mSensorConfig.receiveMode == OrpheSensorReceiveMode.fifo) {
                startFifoInitialization();
            } else {
                startAccumulation();
            }
        }, SENSOR_COMMAND_INTERVAL_MS);
    }

    /**
     * request / fifo中にRealtimeパケットを受信した、またはFIFO初期化に失敗したときの処理。
     */
    private void handleModeGuardAction(
            @NonNull final OrpheSensorModeGuard.Action action,
            @NonNull final OrpheReceiveModeError error
    ) {
        switch (action) {
            case reapply:
                Log.w(TAG, "ORPHE CORE is not in request mode (" + error
                        + "). Re-applying " + mSensorConfig.receiveMode
                        + " mode. attempt=" + mModeGuard.reapplyCount());
                stopRequestLoop();
                mQuaternionTimeline.clear();
                applyNonRealtimeMode();
                break;
            case failed:
                Log.e(TAG, "Failed to switch ORPHE CORE to " + mSensorConfig.receiveMode
                        + " mode: " + error);
                stopRequestLoop();
                mOrpheCallback.onReceiveModeError(mSensorConfig.receiveMode, error);
                break;
            case none:
            default:
                break;
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    private void startRequestLoop() {
        if (mRequestLoopStarted
                || mClosed
                || mStatus != OrpheCoreStatus.connected
                || mSensorConfig.receiveMode != OrpheSensorReceiveMode.fifo) {
            return;
        }
        mRequestLoopStarted = true;
        mFifoRequester.start();
        requestLatestSensorValueForFifoMode();
    }

    private void stopRequestLoop() {
        mRequestLoopStarted = false;
        mHandler.removeCallbacks(mRequestLoopRunnable);
        mHandler.removeCallbacks(mFifoInitializationRunnable);
        if (mFifoInitializer != null) {
            mFifoInitializer.stop();
        }
        if (mFifoRequester != null) {
            mFifoRequester.stop();
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    private void requestLatestSensorValueForFifoMode() {
        if (!mRequestLoopStarted
                || mStatus != OrpheCoreStatus.connected
                || mSensorConfig.receiveMode != OrpheSensorReceiveMode.fifo) {
            return;
        }
        final long nowMillis = System.currentTimeMillis();
        mFifoRequester.tick(nowMillis);
        mHandler.postDelayed(
                mRequestLoopRunnable,
                mFifoRequester.nextTickDelayMillis(
                        nowMillis,
                        mSensorConfig.fifoConfig.requestIntervalMillis
                )
        );
    }

    private void startFifoInitialization() {
        mHandler.removeCallbacks(mFifoInitializationRunnable);
        mFifoInitializer.start(System.currentTimeMillis());
        mHandler.postDelayed(
                mFifoInitializationRunnable,
                SENSOR_COMMAND_INTERVAL_MS
        );
    }

    private void createFifoInitializer() {
        mFifoInitializer = new OrpheFifoInitializer(
                new OrpheFifoInitializer.Listener() {
                    @Override
                    public void onCommand(int command) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            setDeviceInfo(new byte[]{11, (byte) command});
                        }
                    }

                    @Override
                    public void onComplete() {
                        mHandler.removeCallbacks(mFifoInitializationRunnable);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            startRequestLoop();
                        }
                    }

                    @Override
                    public void onFailure(int command) {
                        mHandler.removeCallbacks(mFifoInitializationRunnable);
                        Log.e(TAG, "FIFO initialization failed. command=" + command);
                        handleModeGuardAction(
                                mModeGuard.onInitializationFailed(System.currentTimeMillis()),
                                OrpheReceiveModeError.fifoInitializationFailed
                        );
                    }
                }
        );
    }

    private void createFifoRequester() {
        mFifoRequester = new OrpheFifoRequester<>(
                40L,
                mSensorConfig.fifoConfig,
                new OrpheFifoRequester.Listener<OrpheSensorValue[]>() {
                    @Override
                    public void onCurrentStateRequest() {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            setDeviceInfo(new byte[]{11, 1});
                        }
                    }

                    @Override
                    public void onRequest(@NonNull OrpheValueRequest[] requests) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            writeSensorValueRequest(requests);
                        }
                    }

                    @Override
                    public void onValue(@NonNull OrpheSensorValue[] values) {
                        // 表示通知は受信直後に行う。要求器は欠損回収の進行だけを担当する。
                    }

                    @Override
                    public void onMissing(int serialNumber) {
                        mOrpheCallback.sensorValueIsNotFound(serialNumber);
                    }
                },
                // CORE FWのcurrentSerial応答は蓄積件数を含まない（常に0）。
                true
        );
    }
    
    /**
     * 現在の生データのシリアルナンバーを取得します。
     */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    public void getCurrentSerialNumber() {
        setDeviceInfo(new byte[]{11, 1});
    }

    /**
     * 最新の[OrpheSensorValue]の取得をリクエストします。
     *
     * @param length 取得する数（あくまで目安）
     */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    public void requestLatestSensorValue(int length) {
        if (!canSendManualRequest()) {
            return;
        }
        if (mLatestSerialNumberTime == null) {
            getCurrentSerialNumber();
            return;
        }
        final long now = LocalDateTime.now().toInstant(ZoneOffset.UTC).toEpochMilli();
        final long prev = mLatestSerialNumberTime.toInstant(ZoneOffset.UTC).toEpochMilli();
        int serialNumber = mLatestSerialNumber;
        if (serialNumber >= 256 * 256 - 1) {
            serialNumber = 0;
        } else {
            serialNumber++;
        }
        if (length > 0) {
            final long startTime = now - length * 40;
            serialNumber = serialNumber + (int) Math.ceil((startTime - prev) / 40);
            serialNumber = OrpheFifoRequester.normalizeSerialNumber(serialNumber);
            requestSensorValue(new OrpheValueRequest[]{
                    new OrpheValueRequest(serialNumber, length)
            });
        } else {
            if(now > prev){
                final int l = (int) Math.ceil((now - prev) / 40);
                requestSensorValue(new OrpheValueRequest[]{
                        new OrpheValueRequest(serialNumber, l)
                });
            } else {
                requestSensorValue(new OrpheValueRequest[]{
                        new OrpheValueRequest(serialNumber, 40)
                });
            }
        }
    }

    /**
     * 最新の[OrpheSensorValue]の取得をリクエストします。
     */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    public void requestLatestSensorValue() {
        requestLatestSensorValue(100);
    }

    /**
     * [OrpheSensorValue]の取得をリクエストします。
     *
     * @param requests リクエスト情報を渡します。
     */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    public void requestSensorValue(OrpheValueRequest[] requests) {
        if (!canSendManualRequest() || !validateRequests(requests)) {
            return;
        }
        mQuaternionTimeline.clear();
        writeSensorValueRequest(requests);
    }

    /** 手動requestモードで1つのシリアル範囲を要求します。 */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    public void requestSensorValue(int startSerialNumber, int length) {
        requestSensorValue(new OrpheValueRequest[]{
                new OrpheValueRequest(startSerialNumber, length)
        });
    }

    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    private void writeSensorValueRequest(OrpheValueRequest[] requests) {
        int i = 0;
        final byte[] byteList = new byte[122];
        for(int j = 0; j < 122; j++) {
            byteList[j] = 0;
        }
        byteList[i] = 11;
        i++;
        byteList[i] = 2;
        i++;
        for (OrpheValueRequest request : requests) {
            final int start = request.startSerialNumber;
            final int length = request.length;
            byteList[i] = (byte) (start >> 8);
            i++;
            byteList[i] = (byte) start;
            i++;
            byteList[i] = (byte) (length >> 8);
            i++;
            byteList[i] = (byte) length;
            i++;
        }
        setDeviceInfo(byteList);
    }

    /**
     * 現在のリクエストをキャンセルします。
     */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    public void cancelRequestingSensorData() {
        if (mSensorConfig.receiveMode != OrpheSensorReceiveMode.request) {
            Log.w(TAG, "cancelRequestingSensorData is available only in request mode.");
            return;
        }
        cancelRequestingSensorDataInternal();
    }

    private void cancelRequestingSensorDataInternal() {
        setDeviceInfo(new byte[]{11, 7});
    }

    private boolean canSendManualRequest() {
        if (mStatus != OrpheCoreStatus.connected) {
            Log.w(TAG, "A sensor request requires a connected device.");
            return false;
        }
        if (mSensorConfig.receiveMode != OrpheSensorReceiveMode.request) {
            Log.w(TAG, "Manual sensor requests are available only in request mode.");
            return false;
        }
        return true;
    }

    private boolean validateRequests(OrpheValueRequest[] requests) {
        if (requests == null || requests.length < 1) {
            Log.e(TAG, "A minimum of one request is required.");
            return false;
        }
        if (requests.length > 30) {
            Log.e(TAG, "You cannot send more than 30 requests.");
            return false;
        }
        for (OrpheValueRequest request : requests) {
            if (request == null
                    || request.startSerialNumber < 0
                    || request.startSerialNumber >= OrpheFifoRequester.SERIAL_NUMBER_MODULUS
                    || request.length < 1
                    || request.length >= OrpheFifoRequester.SERIAL_NUMBER_MODULUS) {
                Log.e(TAG, "A request contains an invalid serial number or length.");
                return false;
            }
        }
        return true;
    }

    /**
     * 生データの蓄積を開始します。
     */
    public void startAccumulation() {
        setDeviceInfo(new byte[]{11, 4});
    }

    /**
     * 生データの蓄積を停止します。
     */
    public void stopAccumulation() {
        setDeviceInfo(new byte[]{11, 6});
    }

    /**
     * 蓄積された生データをすべてクリアします。
     */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    public void clearAccumulation() {
        setDeviceInfo(new byte[]{11, 3});
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            final BluetoothDevice device = result.getDevice();
            if(device == null){
                return;
            }
            final ScanRecord record = result.getScanRecord();
            // アドバタイズ由来の名前を優先します。device.getName()はキャッシュ由来で、
            // 未ペアリングの機体ではnullになることがあります。
            final String deviceName = record != null && record.getDeviceName() != null
                    ? record.getDeviceName()
                    : device.getName();
            Log.d(TAG, "onScanResult:" + deviceName);
            if(deviceName == null){
                return;
            }
            if (deviceName.contains(DeviceNameDefine.ORPHE_CORE)) {
                mBluetoothDevice = device;
                mOrpheCallback.onScan(device, new OrpheScanedMeta(deviceName, null, null, true));
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            // 6:SCANNING_TOO_FREQUENTLYなどはログを出さないと無言で0件になるため必ず出力します。
            Log.e(TAG, "onScanFailed errorCode=" + errorCode);
        }
    };

    private final BluetoothGattCallback mBluetoothGattCallback = new BluetoothGattCallback() {
        @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
        @SuppressLint("MissingPermission")
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            Log.d(TAG, "onConnectionStateChange:" + status + " " + newState);
            if (mClosed) {
                gatt.close();
                return;
            }
            final Handler mainHandler = new Handler(Looper.getMainLooper());
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                Log.d(TAG, "connected");
                gatt.discoverServices();
                mainHandler.post(
                    () -> {
                        if (mClosed) {
                            return;
                        }
                        mStatus = OrpheCoreStatus.connected;
                        mOrpheCallback.onConnect(gatt.getDevice());
                    }
                );
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                stopRequestLoop();
                mModeGuard.stop();
                clearGattQueue();
                mainHandler.post(
                        () -> {
                            if (mClosed) {
                                gatt.close();
                                return;
                            }
                            mStatus = OrpheCoreStatus.none;
                            mBluetoothDevice = null;
                            mOrpheCallback.onDisconnect(gatt.getDevice());
                            startScan();
                        }
                );
            }
        }

        @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                outputGattServicesToLog(gatt.getServices());
                setCharacteristicNotification(gatt, GattUUIDDefine.UUID_SERVICE_ORPHE_OTHER_SERVICE,
                        GattUUIDDefine.UUID_CHAR_ORPHE_SENSOR_VALUES, true);
                getDeviceInfo();
            } else {
                Log.w(TAG, "onServicesDiscovered received: " + status);
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
            if (mDebugMode || status != BluetoothGatt.GATT_SUCCESS) {
                Log.d(TAG, "onCharacteristicWrite UUID:" + characteristic.getUuid()
                        + ", status:" + status);
            }
            onGattOperationComplete();
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
            Log.d(TAG, "onDescriptorWrite Desc UUID:" + descriptor.getUuid().toString()
                    + ", status:" + status);
            onGattOperationComplete();
        }

        // API33以上では値付き版だけ、未満では値なし版だけが呼ばれます。
        @RequiresApi(api = Build.VERSION_CODES.O)
        @Override
        public void onCharacteristicRead(@NonNull BluetoothGatt gatt, @NonNull BluetoothGattCharacteristic characteristic, @NonNull byte[] value, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                onRead(gatt, characteristic, value);
            }
            onGattOperationComplete();
        }

        @RequiresApi(api = Build.VERSION_CODES.O)
        @Override
        public void onCharacteristicRead(@NonNull BluetoothGatt gatt, @NonNull BluetoothGattCharacteristic characteristic, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                onRead(gatt, characteristic, characteristic.getValue());
            }
            onGattOperationComplete();
        }

        @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
        @Override
        public void onCharacteristicChanged(@NonNull BluetoothGatt gatt, @NonNull BluetoothGattCharacteristic characteristic, @NonNull byte[] value) {
            onNotified(gatt, characteristic, value);
        }

        @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            onNotified(gatt, characteristic, characteristic.getValue());
        }

        private void outputGattServicesToLog(final List<BluetoothGattService> gattServices) {
            if (gattServices == null){
                return;
            }
            if (!gattServices.isEmpty()) {
                Log.d(TAG, "Services:");
                for (BluetoothGattService gattService : gattServices) {
                    Log.d(TAG, gattService.getUuid().toString());
                    List<BluetoothGattCharacteristic> gattCharacteristics
                            = gattService.getCharacteristics();
                    if (!gattCharacteristics.isEmpty()) {
                        Log.d(TAG, "    Characteristics:");
                        for (BluetoothGattCharacteristic characteristic : gattCharacteristics) {
                            Log.d(TAG, "    " + characteristic.getUuid().toString());
                            final byte[] data = characteristic.getValue();
                            List<BluetoothGattDescriptor> descriptors
                                    = characteristic.getDescriptors();
                            if (!descriptors.isEmpty()) {
                                Log.d(TAG, "        Descriptors:");
                                for (BluetoothGattDescriptor descriptor : descriptors) {
                                    Log.d(TAG, "        " + descriptor.getUuid().toString());
                                }
                            }
                        }
                    }
                }
            }
        }

        @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
        private void setCharacteristicNotification(@NonNull BluetoothGatt gatt,
                                                   UUID serviceUUID, UUID characteristicUUID, boolean enable) {
            Log.d(TAG, "setCharacteristicNotification");
            BluetoothGattService service = gatt.getService(serviceUUID);
            if (service == null) {
                Log.d(TAG, "Could not get service: " + serviceUUID.toString());
                return;
            }
            BluetoothGattCharacteristic characteristic = service.getCharacteristic(characteristicUUID);
            if (characteristic == null) {
                Log.d(TAG, "Could not get characteristic: " + characteristicUUID.toString());
                return;
            }
            int properties = characteristic.getProperties();
            if ((properties & BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0) {
                Log.d(TAG, "Characteristic does not support notification");
                return;
            }
            Log.d(TAG, "setCharacteristicNotification to " + enable);
            @SuppressLint("MissingPermission") boolean result = gatt.setCharacteristicNotification(characteristic, enable);
            Log.d(TAG, "setCharacteristicNotification " + (result ? "success" : "fail"));
            BluetoothGattDescriptor descriptor = characteristic.getDescriptor(GattUUIDDefine.UUID_DESC_CLIENT_CHAR_CONFIG);
            if (descriptor == null) {
                Log.d(TAG, "could not get descriptor:" + GattUUIDDefine.UUID_DESC_CLIENT_CHAR_CONFIG.toString());
                return;
            }
            final byte[] descriptorValue = enable
                    ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    : BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE;
            enqueueGattOperation(new GattOperation("write CCCD " + characteristicUUID) {
                @SuppressLint("MissingPermission")
                @Override
                public boolean execute() {
                    boolean setResult = descriptor.setValue(descriptorValue);
                    Log.d(TAG, "descriptor setresult:" + setResult);
                    boolean writeResult = gatt.writeDescriptor(descriptor);
                    Log.d(TAG, "descriptor writeresult:" + writeResult);
                    return writeResult;
                }
            });
            if (enable) {
                mOrpheCallback.onStartNotify(characteristicUUID);
                Handler handler = new Handler(Looper.getMainLooper());
                handler.postDelayed(() -> {
                    syncDateTime();
                    handler.postDelayed(() -> {
                        applySensorConfigAfterNotificationStarted();
                    }, 500);
                }, 500);
            } else {
                mOrpheCallback.onStopNotify(characteristicUUID);
            }
        }
        @RequiresApi(api = Build.VERSION_CODES.O)
        private void onRead(@NonNull BluetoothGatt gatt, @NonNull BluetoothGattCharacteristic characteristic, @NonNull byte[] value) {
            final Handler mainHandler = new Handler(Looper.getMainLooper());
            // DeviceInfo
            if(GattUUIDDefine.UUID_CHAR_ORPHE_DEVICE_INFORMATION.equals(characteristic.getUuid())) {
                // Data
                mainHandler.post(
                        () -> {
                            try {
                                final DeviceInfoValue deviceInfo =  DeviceInfoValue.fromBytes(value);
                                mDeviceInfo = deviceInfo;
                                mOrpheCallback.gotDeviceInfo(deviceInfo);
                            } catch (Exception e) {
                                throw new RuntimeException(e);
                            }
                        }
                );
            }
            // DateTime
            if (GattUUIDDefine.UUID_CHAR_ORPHE_DATE_TIME.equals(characteristic.getUuid())) {
                // Data
                mainHandler.post(
                        () -> {
                            try {
                                final LocalDateTime dateTime = OrpheDateTime.fromBytes(value);
                                Log.d(TAG, "DateTime: " + dateTime);
                                if (mSyncDateTimeInProgress) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        handleSyncDateTimeRead();
                                    }
                                } else {
                                    mOrpheCallback.gotDeviceDateTime(dateTime);
                                }
                            } catch (Exception e) {
                                throw new RuntimeException(e);
                            }
                        }
                );
            }
        }

        @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
        private void onNotified(@NonNull BluetoothGatt gatt, @NonNull BluetoothGattCharacteristic characteristic, @NonNull byte[] value) {
            final long receivedAt = System.currentTimeMillis();
            final Handler mainHandler = new Handler(Looper.getMainLooper());
            if (mDebugMode) {
                Log.d(TAG, "onNotified:" + characteristic.getUuid().toString() + " " + OrpheInsole.bytesToHex(value));
            }
            // 歩容解析
            // if (GattUUIDDefine.UUID_CHAR_ORPHE_STEP_ANALYSIS.equals(characteristic.getUuid())) {
            //    mOrpheCallback.gotData(value);
            // }
            // 生データ
            if (GattUUIDDefine.UUID_CHAR_ORPHE_SENSOR_VALUES.equals(characteristic.getUuid())) {
                // Data
                mainHandler.post(
                        () -> {
                            try {
                                if (value.length == 0) {
                                    Log.w(TAG, "Ignored empty sensor notification.");
                                    return;
                                }
                                switch ((byte) value[0]) {
                                    case 53:
                                        if (value.length < 2) {
                                            Log.w(TAG, "Ignored short request response. length=" + value.length);
                                            return;
                                        }
                                        switch ((byte) value[1]) {
                                            case 1:
                                                if (value.length < 4) {
                                                    Log.w(TAG, "Ignored short serial response. length=" + value.length);
                                                    return;
                                                }
                                                final int currentSerialNumber = (int) (((value[2] & 0xFF) << 8) | (value[3] & 0xFF));
                                                mLatestSerialNumber = currentSerialNumber;
                                                mLatestSerialNumberTime = LocalDateTime.now();
                                                mOrpheCallback.gotCurrentSerialNumber(currentSerialNumber);
                                                if (mSensorConfig.receiveMode == OrpheSensorReceiveMode.fifo) {
                                                    if (value.length < 7) {
                                                        Log.w(TAG, "Ignored short FIFO current-state response. length="
                                                                + value.length);
                                                        return;
                                                    }
                                                    final int accumulatedCount = (int) (
                                                            ((value[5] & 0xFF) << 8)
                                                                    | (value[6] & 0xFF)
                                                    );
                                                    mFifoRequester.onCurrentState(
                                                            currentSerialNumber,
                                                            accumulatedCount,
                                                            System.currentTimeMillis()
                                                    );
                                                }
                                                break;
                                            case 2:
                                                if (value.length < 6) {
                                                    Log.w(TAG, "Ignored short missing-data response. length=" + value.length);
                                                    return;
                                                }
                                                final int serialNumber = (int) (((value[2] & 0xFF) << 8) | (value[3] & 0xFF));
                                                final int length = (int) (((value[4] & 0xFF) << 8) | (value[5] & 0xFF));
                                                if (mSensorConfig.receiveMode == OrpheSensorReceiveMode.fifo) {
                                                    mFifoRequester.onNotFound(
                                                            serialNumber,
                                                            length,
                                                            System.currentTimeMillis()
                                                    );
                                                } else {
                                                    for (int i = 0; i < length; i++) {
                                                        mOrpheCallback.sensorValueIsNotFound(
                                                                OrpheFifoRequester.normalizeSerialNumber(serialNumber + i)
                                                        );
                                                    }
                                                }
                                                break;
                                            case 3:
                                            case 4:
                                            case 6:
                                                if (mSensorConfig.receiveMode
                                                        == OrpheSensorReceiveMode.fifo) {
                                                    mFifoInitializer.onAcknowledged(
                                                            value[1] & 0xFF,
                                                            System.currentTimeMillis()
                                                    );
                                                }
                                                break;
                                        }
                                        break;
                                    case 50:
                                    case 54:
                                    case 55:
                                    case 56:
                                        if (mSensorConfig.receiveMode
                                                != OrpheSensorReceiveMode.realtime) {
                                            if ((value[0] & 0xFF) == 50) {
                                                // request / fifo中のRealtimeパケットはCOREのモード未反映を示す。
                                                // fifoの値として扱うと欠損回収されない値が混ざるため破棄する。
                                                if (mDebugMode) {
                                                    Log.d(TAG, "Ignored realtime packet in "
                                                            + mSensorConfig.receiveMode + " mode.");
                                                }
                                                handleModeGuardAction(
                                                        mModeGuard.onRealtimePacket(
                                                                System.currentTimeMillis()
                                                        ),
                                                        OrpheReceiveModeError.modeChangeFailed
                                                );
                                                return;
                                            }
                                            mModeGuard.onRequestPacket();
                                        }
                                        OrpheSensorValue[] values = OrpheSensorValue.fromBytes(
                                                value,
                                                sidePosition,
                                                accRange,
                                                gyroRange,
                                                receivedAt
                                        );
                                        OrpheQuaternionTimeline.Result<OrpheSensorValue>
                                                quaternionResult = null;
                                        if (mSensorConfig.receiveMode
                                                != OrpheSensorReceiveMode.realtime
                                                && (value[0] & 0xFF) == 54) {
                                            quaternionResult = mQuaternionTimeline.add(values);
                                            values = quaternionResult.receivedValues;
                                        }
                                        if (values.length > 0) {
                                            mLatestValue = values[values.length - 1];
                                            mLatestSerialNumber = mLatestValue.serialNumber;
                                            mLatestSerialNumberTime = LocalDateTime.now();
                                            if (mSensorConfig.receiveMode == OrpheSensorReceiveMode.fifo) {
                                                final ArrayList<OrpheSensorValue[]>
                                                        recalculatedPackets = new ArrayList<>();
                                                if (quaternionResult != null) {
                                                    recalculatedPackets.addAll(
                                                            quaternionResult.recalculatedPackets
                                                    );
                                                }
                                                final OrpheSensorValueUpdate update =
                                                        mFifoValues.add(
                                                                values,
                                                                recalculatedPackets
                                                        );
                                                if (update != null) {
                                                    mOrpheCallback.gotSensorValues(update);
                                                }
                                                mFifoRequester.onValue(
                                                        mLatestSerialNumber,
                                                        values,
                                                        System.currentTimeMillis()
                                                );
                                            } else {
                                                mOrpheCallback.gotSensorValues(values);
                                            }
                                        }
                                        break;
                                }
                            } catch (Exception e) {
                                Log.e(TAG, "Ignored invalid sensor notification. type="
                                        + (value[0] & 0xFF) + ", length=" + value.length, e);
                            }
                        }
                );
            }
        }
    };
}
