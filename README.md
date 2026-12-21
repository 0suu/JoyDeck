# JoyDeck

Joy-Con 2をXREAL AURAのマウスとして使うAndroidアプリです。\
机の上で動かす光学モード、手首で動かすジャイロモードに対応。

JoyDeck is an Android app that lets you use a Joy-Con 2 as a mouse for XREAL AURA.\
Slide the Joy-Con across a desk in optical mode, or move your wrist in gyro mode.

[英語版はこちら / Read in English](README.en.md)

https://github.com/user-attachments/assets/63f849d5-1b16-491b-af2d-e89370f5aed2

## 使い方

最初にアプリをインストールしてJoy-Con 2を登録し、その後「カーソル操作を設定」でAURAホームのカーソルを準備します。Joy-Conを登録しただけではAURAホームのカーソルは動きません。詳しい手順は[カーソル操作の初回準備](#auraホームでカーソルを使うための初回準備)を参照してください。

### 前提機器とインストール

Android 14（API 34）以降のXREAL AURAと、左右いずれか1本のJoy-Con 2が必要です。

GitHubの[Releases](https://github.com/0suu/JoyDeck/releases)にAPKが公開されていれば、ダウンロードしてAURAにインストールします。APKがない場合は、下の「ビルドとリリース」に記載した開発環境を用意します。AURAをUSBでPCに接続し、リポジトリのルートで次のコマンドを実行してください。

```sh
./tools/build.sh
adb install -r Builds/JoyDeck.apk
```

### Joy-Conの登録と再接続

初回接続では、画面の「付近のデバイスを許可」を押し、Androidの許可ダイアログで許可します。許可済みなら「Joy-Conに接続」を押してください。Joy-Conを探し始めたら、接続するJoy-Con 2のSYNCボタンを長押しします。以前のダイアログで許可しなかった場合は、「アプリの設定を開く」から「付近のデバイス」を許可してください。

Joy-Conの登録情報は複数台分を保存できます。同時に接続して使えるJoy-Conは1台です。登録済みのJoy-Conとの接続が切れたら、使うJoy-ConのSYNCボタンを、ランプが流れるように点滅するまで長押しします。JoyDeckを一度開くと、AURAが起きていてJoy-Conが未接続の間は省電力で待ち受けます。AURAがスリープすると待ち受けを休止し、起きると再開します。

Joy-Conを追加登録するには、「Joy-Conを探しています」の横にある「新規Joy-Conを追加」を押し、追加するJoy-ConのSYNCボタンを長押しします。

通知を許可すると、接続状態の確認と切断を通知から行えます。「切断」はJoy-Conの登録を残し、現在の端末起動中の自動接続を一時停止します。「待ち受けを再開」を選ぶか端末を再起動すると自動接続を再開できます。保存した登録を削除するには、「接続・設定」で「Joy-Conの登録を解除」を押し、対象のJoy-Conを選びます。

### 操作と校正

「操作」で「光学マウス」「ジャイロ」「オフ」から選び、感度を調整できます。「ボタン割り当て」ではクリック、スクロール、最近使ったアプリなどの操作を設定できます。初期設定では、R／Lが左クリック、ZR／ZLが右クリックです。HOMEでアプリ一覧、Cで最近使ったアプリを開きます。＋を押すたびに「光学 → ジャイロ → オフ → 光学」の順で切り替わります。「ボタン割り当て」では、各モードへ直接切り替える操作も設定できます。スティックは短押しでカーソルを中央に戻し、上下でスクロールします。左Joy-ConではHOMEの代わりにキャプチャー、＋の代わりに−を使います。

「ボタン割り当て」で「感度を上げる」「感度を下げる」を設定すると、押すたびに使用中の光学マウスまたはジャイロの感度が20ポイントずつ変わります。たとえばジャイロ感度が300%なら、1回上げると320%になります。感度はすぐに反映されます。値が変わったときだけ、最後の感度ボタン操作から約0.4秒後に最新の値を表示します。他のアプリの使用中はAndroidの制限により表示されない場合があります。オフ時は変更されません。

「オフ」はJoy-Conの接続を維持し、光学・ジャイロによるカーソル移動だけを止めます。ボタンとスティックの割り当ては引き続き使えます。モードを切り替えるとJoy-Conが振動します。光学は短く1回、ジャイロは短く2回、オフは長めに1回です。

ジャイロの校正値は登録したJoy-Conと軸設定の組み合わせごとに保存され、保存済みなら再接続やモード切り替え後に使われます。校正値がない場合はジャイロの使用開始時に校正します。画面に「Joy-Conを1秒ほど静止してください」と表示されたら、校正が終わるまでJoy-Conを静止させてください。スティックの長押し、または「操作」の「ジャイロを再校正」で再校正できます。再校正が完了すると、そのJoy-Conと軸設定の保存値が更新されます。

パッケージ名が `com.suu.joydeck` の旧版から `jp.suu.joydeck` へは上書き更新できません。新版をインストールしたら、Joy-Con 2 の登録、ワイヤレスデバッグのペアリング、ボタン割り当てなどを設定し直してください。

### AURAホームでカーソルを使うための初回準備

Joy-Conを登録しただけではAURAホームのカーソルは動きません。初回は次の手順でカーソル操作を準備してください。Wi-Fiとワイヤレスデバッグはこの準備に使います。準備後のカーソル操作は端末内で完結します。

1. AURAをWi-Fiに接続し、JoyDeckの「接続・設定 → カーソル操作を設定」を開きます。
2. 「開発者メニューを開く」を押して「ワイヤレス デバッグ」をオンにします。Wi-Fiの確認画面が出たら「許可」を選びます。今後も使う信頼できるWi-Fiなら「このネットワークで常に許可する」も選べます。「ペア設定コードによるデバイスのペア設定」を開いたまま、JoyDeckに6桁のコードを入力します。
3. ペアリング後、必要に応じて「再起動後もJoy-Conで操作しますか？」で自動復旧を選びます。初期状態はオフです。後から「接続・設定」で変更できます。

#### 再起動後もカーソル操作を使う

AURAの起動時にワイヤレスデバッグもオンにするには、ペアリング後の質問で「ワイヤレスデバッグも復帰する」を選びます。後からは「接続・設定」で「再起動後の自動復旧」をオンにし、「起動時のデバッグ復帰」を開きます。権限が必要な場合は「権限を付与してオン」を選びます。JoyDeckは端末内のペアリング済み接続を使って、自分に設定変更権限を付与します。

次の起動時、ペアリングとJoy-Conの登録を済ませていて、許可済みのWi-Fiに接続していれば、JoyDeckがその起動につき一度だけワイヤレスデバッグをオンにします。初めて使うWi-Fiでは、そのWi-Fiでの許可を端末で行ってください。処理後に自分でオフにした設定は、その起動中は維持されます。

「起動時のデバッグ復帰」をオフにすると、端末設定の自動変更が止まります。「自動準備を停止」はオフラインでも使え、マウスの自動準備と起動時の設定復帰を両方オフにします。付与した権限自体を取り消すには、許可したADBシェルで `pm revoke jp.suu.joydeck android.permission.WRITE_SECURE_SETTINGS` を実行します。

AURAの自動準備は、ユーザーがペアリングを許可した端末内の無線ADBに接続し、同梱のマウス補助をADBシェル権限で起動します。動作中に補助との接続が途切れた場合は、自動準備の設定に応じて再試行します。更新後に古い補助が動作中でつながらない場合は、AURAを再起動してカーソル操作を準備してください。

## ビルドとリリース

JDK 17、Android SDK Platform 35、Build Tools 35.0.0、NDK 27.2.12479018を用意します。ADBでインストールする場合は、Android SDK Platform-Toolsも用意して `adb` コマンドを実行できる状態にします。SDKとNDKは `ANDROID_HOME` と `ANDROID_NDK_HOME` で指定できます。

```sh
./tools/check.sh
```

テストを実行し、開発署名の `Builds/JoyDeck.apk` を作ります。APKだけを作る場合は `./tools/build.sh` を使います。

GitHubの「Actions → Release APK → Run workflow」で `main` を選び、バージョンとビルド番号を入力します。`1.0.0` と `00` を指定すると、署名済みAPKが `v1.0.0` のReleaseに添付されます。署名には同じPKCS#12キー（エイリアス `joydeck`）を使い続けます。Actionsの `JOYDECK_RELEASE_KEYSTORE` にBase64化したキーストア、`JOYDECK_RELEASE_PASSWORD` にそのパスワードを設定します。

APKとPlay用AABは同じ規則で `versionCode` を計算します。メジャー番号の後に、マイナー・パッチ・ビルドを各2桁で並べます。`1.0.0` のビルド `00` は `1000000`、`1.2.3` のビルド `00` は `1020300` です。同じバージョンを再配布するときはビルド番号を増やします。`-rc.1` などの接尾辞はプレリリースを示し、番号の計算には含まれません。たとえば `1.2.3-rc.1` を `00` で配った後は、正式版の `1.2.3` に `01` を指定します。この場合、コードは `1020301`、GitHubのタグは `v1.2.3+build.01` です。

### Google Play の Android XR 専用トラック

Play 向けには arm64 の署名済み `Builds/JoyDeck.aab` を作ります。アプリは Home Space で開きます。AAB は Android XR の spatial 機能と BLE を必須とします。本番公開前に Play Console のデバイスカタログで AURA を対象にし、他の機種を除外してください。

ローカルでは JDK 17 を使い、`JOYDECK_KEYSTORE` に Play アップロード鍵のパス、`JOYDECK_STORE_PASSWORD` にパスワードを設定します。エイリアスが `joydeck` 以外の場合は `JOYDECK_KEY_ALIAS`、鍵のパスワードが異なる場合は `JOYDECK_KEY_PASSWORD` も指定します。次の例の末尾はバージョン名とバージョンコードです。コードは過去の Play 提出版より大きい整数を選んでください。

```sh
./tools/check.sh --bundle 1.0.0 1000000
```

このビルドは固定バージョンの bundletool と AAPT2 を取得し、AAB の署名、Android 14 arm64 用の分割 APK、ネイティブライブラリの 16 KB ページ対応を検証します。GitHub Actions の「Build Play App Bundle」でも同じ操作ができます。アップロード鍵は APK 配布用と別に、Secrets の `JOYDECK_PLAY_UPLOAD_KEYSTORE`（Base64）と `JOYDECK_PLAY_UPLOAD_STORE_PASSWORD` に登録します。必要に応じて Secret `JOYDECK_PLAY_UPLOAD_KEY_PASSWORD` と Variable `JOYDECK_PLAY_UPLOAD_KEY_ALIAS` を設定します。Actions の成果物から AAB を取得し、最初に Android XR の内部テストで確認してください。

ストア掲載では、AURA と Joy-Con 2 が必要なこと、カーソルの準備に Wi-Fi とワイヤレスデバッグを使うこと、任天堂の公式アプリではないことを案内します。[ストア用アイコン](store/joydeck-icon.png)を登録し、アプリ内と同じ[日本語のプライバシーポリシー](app/assets/privacy-ja.txt)・[英語のプライバシーポリシー](app/assets/privacy-en.txt)をログイン不要の公開 URL に掲載します。Play Console では、プライバシーポリシーの URL、開発者連絡先、データセーフティ、フォアグラウンドサービス `connectedDevice` の利用目的とデモ動画を提出します。上書き更新には端末上の APK と同じアプリ署名が必要です。

## ライセンス

JoyDeck本体は [MIT License](LICENSE) です。APKの `assets/third_party_licenses/` に依存ライブラリのライセンスと通知文を収録しています。

| APK同梱ライブラリ | バージョン・ライセンス |
| --- | --- |
| [LibADB Android](https://github.com/MuntashirAkon/libadb-android/tree/3.1.1) | 3.1.1。Apache-2.0を選択。同梱コードの追加ライセンスはAPK内に収録 |
| [SPAKE2 Java/Android](https://github.com/MuntashirAkon/spake2-java/tree/2.2.1) | 2.2.1。LGPL-3.0。Android JNI用のCソースも含む |
| [Bouncy Castle](https://github.com/bcgit/bc-java/tree/r1rv81) | 1.81。Bouncy Castle License |
| [Conscrypt](https://github.com/google/conscrypt/tree/2.5.3) | 2.5.3。Apache-2.0。BoringSSLのライセンスもAPK内に収録 |

SPAKE2の対応ソースはAPK内の `spake2-java-2.2.1-source.tar.gz` と `spake2-c-source.tar.gz` です。[上流の2.2.1をサブモジュール込みで取得](https://github.com/MuntashirAkon/spake2-java/tree/2.2.1)して変更することもできます。上流のGradleで `./gradlew :android:assembleRelease` を実行し、生成したAARを `JOYDECK_SPAKE2_AAR=/path/to/modified.aar ./tools/build.sh` で差し替えると、手元の署名で再ビルドできます。

Joy-Con 2の通信は[公開プロトコル資料](https://github.com/JoeGeC/joycon2android/blob/main/docs/protocol.md)を、振動パケットは[linux-switch2のプロトコル資料](https://github.com/novakpetya/linux-switch2/blob/main/PROTOCOL.md#44-rumble--haptics)を参照しています。端末内のアプリと補助の間は[マウス補助の通信仕様](docs/mouse-bridge.md)を参照してください。
