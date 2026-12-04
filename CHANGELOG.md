# Change Log

## 0.7.0 — 2026-12-04

- **CHORE**: SDK とサンプルアプリのバージョンを 0.7.0 に更新し、`archives/orphecoresdk-release-0.7.0.aar` を追加しました。
- **FEAT**: ORPHE INSOLE の FW を読み取り、INSL1.0 / INSL1.1 の圧力センサー配置を判定します。サンプルアプリの圧力グラフと校正画面は左右それぞれの配置に合わせて ch4・ch5 を表示します。
- **DOCS**: 圧力センサー配置の取得方法と、既存の SDK フィールド・CSV 列・校正キーの対応を README に追記しました。
- **FIX**: ORPHE COREで`fifo` / `request`を指定しても、COREがRealtime送信のまま切り替わらず、欠損回収が一度も行われないことがある問題を修正。COREをrequest送信へ切り替えるコマンド（`{13, 2}`）を1回書き込むだけで、結果を確認していなかったため、直前の時刻同期などGATTの他の操作と重なって書き込みが失敗すると、そのまま気付けませんでした。この状態ではRealtimeパケット（0x32）がFIFOの値として通知され、Realtimeと同じ欠損が発生していました
- **FIX**: `Orphe`のGATT操作（DEVICE_INFORMATION / DATE_TIMEの読み書き、Notify有効化のdescriptor書き込み）を1件ずつ直列に実行するキューを追加。完了コールバックを待ってから次の操作を発行し、BUSYで発行できなかった操作は再試行します。従来は同時に発行した操作が黙って失われることがありました
- **FEAT**: COREの`request` / `fifo`中に、切替後の猶予（1.5秒）を過ぎてもRealtimeパケットが届く場合はモード未反映とみなし、切替と受信準備（FIFOでは蓄積リセットと要求ループ）を最大5回やり直すようにしました。この間のRealtimeパケットはFIFOの値として扱わずに破棄します
- **FEAT**: `OrpheCoreCallback.onReceiveModeError(OrpheSensorReceiveMode, OrpheReceiveModeError)`と`OrpheReceiveModeError`を追加。モード切替をやり直しても切り替わらない場合（`modeChangeFailed`）や、FIFO開始前の蓄積リセットに応答がない場合（`fifoInitializationFailed`）に通知します。従来はログ出力のみでした
- **DOCS**: READMEに、記録した値の`dataPosition`でFIFOが動作しているかを確認する方法を追記

## 2026-11-05

### Changes

---

- **CHORE**: SDK バージョンを 0.6.4 に更新し、`archives/orphecoresdk-release-0.6.4.aar` とサンプルAPK `orphe-core-sdk-sample-0.6.4.apk` を追加
- **FIX**: ORPHE COREのFIFOパケット（0x36）とORPHE INSOLEのFIFO / Realtimeパケット（0x36 / 0x37 / 0x38）の時刻復号を修正。ミリ秒（byte6-7のuint16）を`×1000ns`として読んでいたため、`startTime` / `endTime`のミリ秒が実質0になっていました
- **FIX**: ORPHE COREのFIFOパケット（0x36）で、8時点の時刻がほぼ同じになっていた問題を修正。末尾のサンプルを基準に5msずつ進めます
- **FEAT**: `getCurrentDateTime()`で取得したデバイス時刻を`OrpheCoreCallback` / `OrpheInsoleCallback`の`gotDeviceDateTime(LocalDateTime)`で受け取れるようにしました（ミリ秒は10ms単位）。時刻同期中の読み出しは通知しません
- **FEAT**: DATE_TIMEの7バイトと`LocalDateTime`を相互変換する`OrpheDateTime`を追加
- **CHANGE**: サンプルアプリのCSVの`timestamp`列を、秒（小数3桁）からepochミリ秒の整数に変更。`receivedAt`列と同じ単位になります

## 2026-10-22 (2)

### Changes

---

- **FIX**: サンプルアプリがORPHE COREに接続してもグラフにデータが表示されない問題を修正。従来はCOREもINSOLE用の`OrpheInsole`で接続しており、COREのRealtimeパケット（0x32）が破棄され、FIFOでも蓄積・解析されませんでした。スキャン候補がCOREの場合はCORE用の`Orphe`で接続・受信するように変更し、acc / gyro / quatをグラフ表示・CSV保存します（圧力グラフは「COREには圧力センサーがありません」と表示し、CSVの圧力列は出力しません）
- **FEAT**: `OrpheScanedMeta`に`isCore`を追加。`OrpheInsole`のスキャンで見つかった候補がORPHE COREかどうかを判別できます
- **FIX**: `Orphe.startScan`がサービスUUIDでフィルタしていたため、サービスUUIDをアドバタイズしないORPHE COREが見つからない問題を修正。フィルタせずにアドバタイズ名（`CR-`）で判定し、スキャン設定を`SCAN_MODE_LOW_LATENCY` / `MATCH_MODE_AGGRESSIVE`に変更
- **FIX**: `Orphe.connect`のログがフィールドの`mBluetoothDevice`を参照していたため、`Orphe.startScan`以外で見つけた`BluetoothDevice`を渡すとNPEになる問題を修正
- **FIX**: ORPHE COREのRealtimeパケット（0x32）の時刻復号を修正。ミリ秒（byte6-7のuint16）と各時点の経過ミリ秒を`×1000ns`として読んでいたため、同じパケット内の4時点がほぼ同じ時刻になっていました。シリアル番号も符号なし16bitとして読むように修正
- **FEAT**: `OrpheSensorValue.sidePosition`を公開フィールドに変更
- **FIX**: ORPHE COREのFIFOでデータが1件も取得できない問題を修正。COREのFWはcurrentSerial応答（0x3501）に蓄積件数を含めない（常に0）ため、蓄積件数から初回範囲を決める方式では要求が一度も送られていませんでした。COREでは蓄積件数が0の場合に現在のシリアルを起点とし、以降のシリアルを継続要求します（INSOLEの動作は変更なし）
- **CHORE**: `Orphe`のデバッグモードで、受信パケットとコマンド書き込みをログ出力するようにしました
- **FIX**: サンプルアプリで、反対側に接続中のCOREが接続先の候補に表示されていた問題を修正

## 2026-10-22

### Changes

---

- **DOCS**: 利用方針（`LICENSE.md`、ORPHE Inc. の source-available ポリシー）を追加し、README に要約を掲載。評価・社内検証などの非商用用途は無償、有料アプリ・サービスや第三者への提供など商用利用は別途契約。個別契約がある場合はその契約を優先し、第三者のコンポーネントは各ライセンスに従う。SDKのコード・バージョンは変更なし

## 2026-07-28 (2)

### Changes

---

- **CHORE**: SDK バージョンを 0.6.3 に更新し、`archives/orphecoresdk-release-0.6.3.aar` とサンプルAPK `orphe-core-sdk-sample-0.6.3.apk` を追加
- **FIX**: アドバタイズ名が`INS0…`のINSOLEがスキャンで見つからない不具合を修正。従来はメーカーデータ（Company ID 0）が取得できない時点で判定を打ち切っていたため、アドバタイズ名による判定に到達していませんでした
- **FEAT**: ORPHE INSOLEの判定に**アドバタイズ名の`INS`プレフィックス**を追加（`DeviceNameDefine.ORPHE_INSOLE`）。判定順をアドバタイズ名優先に変更し、メーカーデータを持たない機体も検出できるようにしました
- **FIX**: デバイス名の取得元を`BluetoothDevice.getName()`（キャッシュ由来。未ペアリング機体でnullになりやすい）から`ScanRecord.getDeviceName()`（アドバタイズ由来）優先に変更。CORE側（`Orphe`）も同様
- **FIX**: メーカーデータのシグネチャ判定に必要な長さを15バイトから7バイトに緩和。充電ステータスは15バイト以上の場合のみ読み取ります
- **FIX**: メーカーデータのCompany IDが0以外の機体も判定対象に含めるようにしました（Company ID 0を優先し、無い場合は先頭のエントリを使用）
- **FIX**: ORPHE CORE（`CR-`）の候補に対して、レイアウトの異なるメーカーデータの左右バイトでフィルタしていた問題を修正。左右フィルタはメーカーデータ経路のみに限定したため、**これまで弾かれていたCORE機器が候補に出るようになります**
- **FEAT**: アドバタイズから左右が判別できない機体を「左右不明候補」として左右両方に通知するようにしました。`OrpheScanedMeta`に`side` / `sideIsUnknown()`を追加。`OrpheInsoleScanConfig`と`OrpheInsole.setScanConfig`で無効化できます
- **FEAT**: `OrpheInsoleCallback`に`onScanFailed(int errorCode)`と`onSideMismatch(BluetoothDevice, OrpheSide, OrpheSide)`を追加。従来はスキャン失敗（権限不足・スキャン頻度制限など）が完全に無言だったため、原因の切り分けができませんでした
- **FIX**: スキャンのタイムアウトタイマーを`removeCallbacks`していなかったため、再スキャン時に前回のタイマーが新しいスキャンを停止して誤タイムアウトを通知していた問題を修正
- **FIX**: `OrpheInsole.connect`のログが引数の`device`ではなくフィールドの`mBluetoothDevice`を参照していたため、切断直後に候補リストから再接続するとNPEになる問題を修正
- **CHORE**: スキャン設定を`SCAN_MODE_LOW_LATENCY` / `MATCH_MODE_AGGRESSIVE`に変更。既定の`SCAN_MODE_LOW_POWER`は約5.12秒周期のうち0.512秒しか受信しないため、アドバタイズを取り逃していました
- **CHORE**: スキャン中の再スキャンを行わないようにしました。Androidのスキャン頻度制限（アプリあたり30秒に5回）を無駄に消費し、無言で0件になるのを防ぎます
- **CHORE**: サンプルアプリの`AndroidManifest.xml`で`BLUETOOTH_SCAN`に`android:usesPermissionFlags="neverForLocation"`を付与し、旧権限に`android:maxSdkVersion="30"`を指定。Android 11以下向けに位置情報サービスの有効判定も追加

## 2026-07-28

### Changes

---

- **CHORE**: SDK バージョンを 0.6.2 に更新し、`archives/orphecoresdk-release-0.6.2.aar` とサンプルAPK `orphe-core-sdk-sample-0.6.2.apk` を追加
- **BREAKING**: INSOLEのジャイロ物理値換算を、LSM6DSOXのデータシート感度（±2000dpsで70 mdps/LSB）に基づく`生値 × 感度[dps/LSB]`へ修正。従来の`生値 ÷ 32768 × レンジ`は約12.8%過小だったため、`OrpheInsoleValue`の`gyroX` / `gyroY` / `gyroZ`は約14.7%大きい値になります。旧バージョン（〜0.6.1）で記録した`gyro`列は`× 1.14688`（全レンジ共通）で補正できます
- **BREAKING**: 上記に伴い、INSOLEの`request` / `fifo`（200Hz）でSDKがMadgwick 6軸フィルタにより算出するクオータニオンの値も変化します。`realtime` 100Hzのデバイス算出クオータニオンは影響を受けません
- **NOTE**: 加速度・圧力・`realtime` 100Hzのクオータニオンは影響ありません。CORE（`OrpheSensorValue`）のジャイロ換算はIMUの感度をFWチームに確認中のため今回は据え置きです

## 2026-07-17

### Changes

---

- **CHORE**: SDK バージョンを 0.6.1 に更新し、`archives/orphecoresdk-release-0.6.1.aar` とサンプルAPK `orphe-core-sdk-sample-0.6.1.apk` を追加
- **BREAKING**: CORE / INSOLEのEuler角計算を一時停止し、`OrpheSensorValue` / `OrpheInsoleValue`から`eulerYaw`・`eulerPitch`・`eulerRoll`公開フィールドを削除
- **FIX**: サンプルアプリのCSV出力で、クオータニオン4列をRealtime 100Hzの場合だけ出力し、Request / FIFOおよびRealtime 200Hzではヘッダーごと除外。Euler角3列は全モードから削除

## 2026-07-14

### Changes

---

- **FEAT**: CORE / INSOLE 共通の受信方式として `realtime` / `request` / `fifo` を追加
- **BREAKING**: 受信方式名をFIFOへ完全変更し、公開APIを`OrpheSensorReceiveMode.fifo`、`OrpheFifoConfig`、`getFifoValues()`へ統一（旧名称の互換APIは提供しない）
- **FEAT**: `request`を手動要求専用とし、開始シリアル番号と件数を指定する公開APIをCORE / INSOLE双方に追加
- **FEAT**: `fifo`をCORE / INSOLE共通でPython版ところてんと同じcarry-over方式へ変更。BLEタイムアウトは固定回数で打ち切らず次回要求へ持ち越し、FWの`noData`・carry-over 100件超過・リングバッファ1,500件超過で再同期する仕様に統一
- **DEPRECATED**: `OrpheFifoConfig.maxRetryCount`と4引数コンストラクタを非推奨化（ソース互換のため維持し、新方式では固定リトライ回数として使用しない）
- **FIX**: INSOLEの`fifo`で欠損回収待ちがリアルタイム表示を停止しないよう、受信差分を即時通知する経路と全体値のシリアル順マージを分離
- **FIX**: Android版`fifo`は応答を1件以上受信した後、250ms無通信なら5秒の総タイムアウトを待たず未着シリアルをcarry-overし、左右同時取得時のリングバッファ超過を抑止
- **FIX**: INSOLEの`request` / `fifo`はFW蓄積形式の0x36（200Hz）だけを受理し、`hz100`指定時はSDKで0ms / 10msの2点へ間引くよう修正
- **FEAT**: `OrpheInsoleValueUpdate`を追加し、更新コールバックから今回の差分と、その更新時点までの欠損回収済み全値を取得可能に変更
- **FEAT**: CORE / INSOLEの`request` / `fifo`で、`orphe_insole`準拠のMadgwick 6軸フィルタにより加速度・ジャイロからクオータニオンを算出。欠損回収時は回収位置以降を時系列順に再計算
- **FEAT**: COREにも`OrpheSensorValueUpdate`と`getFifoValues()`を追加し、既存配列コールバックとの互換性を維持しながら差分と再計算済み全値を取得可能に変更
- **FEAT**: サンプルアプリの選択肢を通常利用向けの `realtime` / `fifo` に整理（SDKの手動 `request` APIは継続提供）
- **FIX**: サンプルアプリはFIFO選択時に200Hzへ固定し、Quaternionグラフを非表示。Quaternionグラフはrealtime 100Hz選択時だけ表示
- **FEAT**: サンプルアプリにINSOLEの6点別圧力補正設定UIを追加し、デバイスID別の保存・接続時自動適用・既定値リセットに対応
- **FEAT**: INSOLEの6点別圧力補正で`coefficient2`と`threshold`も設定可能にし、サンプルアプリの入力・保存・再接続時適用を4値すべてに拡張（従来の2引数APIと保存データは互換維持）

## 2026-07-13

### Changes

---

- **BREAKING**: INSOLEの圧力補正仕様をdemo010に統一し、センサー別に設定可能な係数をcoefficient1とcoefficient3のみに変更
- **FIX**: coefficient2を0.00235、閾値を240mVの固定値に変更し、負の計算結果と異常値を0Nに補正
- **FEAT**: `OrpheInsolePressureCalibration`と`OrpheInsolePressureCoefficient`を追加し、6点それぞれの補正値を`setPressureCalibration`で一括指定可能に変更（従来の`setCoefficient`も継続利用可能）
- **BREAKING**: `OrpheInsoleValue` / `OrpheSensorValue` に `receivedAt`（SDK受信時刻・epochミリ秒）を追加。両クラスのコンストラクタと `fromBytes` シグネチャに `long receivedAt` 引数が追加され、後方互換なし
- **FEAT**: サンプルアプリのインソールCSV出力に `receivedAt` 列を追加

## 2025-07-18

### Changes

---

- **FEAT**: OrpheInsoleCoefficientにthresholdを追加

## 2025-07-01

### Changes

---

- **FEAT**: setCoefficientメソッドで変換係数を設定可能

## 2025-06-30

### Changes

---

- **FIX**: インソールのAD-N変換の計算式の調整

## 2025-06-27

### Changes

---

- **FEAT**: 充電の状態をスキャン時に取得可能にした
- **FIX**: インソールのAD-N変換の計算式の調整

## 2025-03-２５

### Changes

---

- **FIX**: インソールIDを16進数でパースするようにした。

## 2025-03-13

### Changes

---

- **FIX**: スキャンがタイムアウトした場合、コールバックの前に強制的にステータスをnoneにするようにした。

## 2025-03-03

### Changes

---

- **FEAT**: スキャンデータに`OrpheScanedMeta`に変更し、デバイスIDを取得可能にした。

## 2025-01-10

### Changes

---

- **FIX**: 圧力の値の取得方法を修正

## 2024-12-20

### Changes

---

- **FEAT**: リアルタイム送信切り替え機能を追加

## 2024-12-16

### Changes

---

- **FIX**: データのリクエスト時の不具合を修正

## 2024-11-28

### Changes

---

- **FEAT**: ログの表示機能を追加
- **FIX**: キャラクタリスティックの書き込み方式をWRITE_TYPE_NO_RESPONSEに変更

## 2024-11-19

### Changes

---

- **FIX**: 圧力の位置を変更

## 2024-11-14

### Changes

---

- **FIX**: N計算の不具合修正

## 2024-11-13

### Changes

---

- **FIX**: GetCurrentSerialNumberにてデータも取得できてしまう不具合を修正
- **FIX**: 取得できない場合のコールバックを追加

## 2024-11-12

### Changes

---

- **FIX**: ニュートンに変換するための補正を追加
- **FIX**: インソールの左右情報を判別して接続
- **FIX**: インソールの値の名前を修正

## 2024-10-25

### Changes

---

- **FEAT**: リクエストによるセンサーデータの送信機能を追加
- **FIX**: 切断時connectingのステータスになる不具合を修正

## 2024-07-01

### Changes

---

 - **FIX**: 切断時にエラーが出る不具合を修正
 - **FEAT**: OrpheInsoleのクラスを利用可能にしインソールと接続可能な実装を追加
