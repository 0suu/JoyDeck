# JoyDeck

JoyDeck is an Android app that lets you use a Joy-Con 2 as a mouse for XREAL AURA.\
Slide the Joy-Con across a desk in optical mode, or move your wrist in gyro mode.

Joy-Con 2をXREAL AURAのマウスとして使うAndroidアプリです。\
机の上で動かす光学モード、手首で動かすジャイロモードに対応。

[日本語版はこちら / Read in Japanese](README.md)

https://github.com/user-attachments/assets/63f849d5-1b16-491b-af2d-e89370f5aed2

## Getting started

Install JoyDeck and register a Joy-Con 2. To use the cursor on the AURA home screen, open **Set up cursor control** and complete the [first-time cursor setup](#first-time-cursor-setup-for-the-aura-home-screen).

### Requirements and installation

You need an XREAL AURA running Android 14 (API 34) or later and one left or right Joy-Con 2.

If an APK is available on [GitHub Releases](https://github.com/0suu/JoyDeck/releases), download it and install it on AURA. To build the APK yourself, install the tools listed under [Build and release](#build-and-release), connect AURA to your computer over USB, and run these commands from the repository root.

```sh
./tools/build.sh
adb install -r Builds/JoyDeck.apk
```

### Registering and reconnecting a Joy-Con

Select **Allow Nearby devices** and grant the permission when Android asks. If you have already granted it, select **Connect Joy-Con**. Once JoyDeck starts searching, hold the SYNC button on the Joy-Con you want to use. If you previously denied the permission, select **Open app settings** and allow **Nearby devices**.

You can register several controllers and use one at a time. After you open JoyDeck, it listens in low-power mode whenever AURA is awake and no Joy-Con is connected. It pauses when AURA sleeps and resumes when AURA wakes. To reconnect a registered Joy-Con, hold its SYNC button until the player LEDs flash in sequence.

To register another controller, select **Add a new Joy-Con** next to **Searching for a Joy-Con**, then hold SYNC on the new controller.

If you allow notifications, you can check the connection status and select **Disconnect** from the notification. This keeps the registration and pauses automatic reconnection until you select **Resume waiting** or restart AURA. To remove a registration, open **Settings**, select **Forget Joy-Con**, and choose the controller.

### Controls and gyro calibration

Under **Controls**, choose **Optical**, **Gyro**, or **Off** and adjust the sensitivity. Under **Button mapping**, you can assign clicks, scrolling, recent apps, or a shortcut to a specific pointer mode.

Assign **Increase sensitivity** or **Decrease sensitivity** under **Button mapping**. Each press adjusts the active optical or gyro sensitivity by 20 percentage points (for example, from 300% to 320%). Changes take effect immediately. If the value changed, a brief message shows the latest value about 0.4 seconds after the last sensitivity button press. Android may suppress this message while another app is in front. These actions have no effect in Off mode.

| Default control | Action |
| --- | --- |
| R (right Joy-Con) or L (left) | Left-click |
| ZR (right) or ZL (left) | Right-click |
| HOME (right) or Capture (left) | Open the app list |
| C (right) | Open recent apps |
| + (right) or − (left) | Cycle through Optical → Gyro → Off → Optical |
| Press the stick | Center the cursor |
| Hold the stick in Gyro mode | Recalibrate the gyro |
| Move the stick up or down | Scroll |

**Off** stops cursor movement from the optical sensor and gyro. The controller stays connected, and its button and stick mappings still work. The Joy-Con vibrates when you switch modes. One short pulse indicates Optical, two short pulses indicate Gyro, and one longer pulse indicates Off.

JoyDeck saves gyro calibration separately for each Joy-Con and axis setting. It reuses the saved values when you reconnect or switch back to Gyro mode. If there are no saved values, calibration starts when you first use Gyro mode. When the screen says **Hold the Joy-Con still for about one second**, keep it still until calibration finishes. To update the saved values, hold the stick or select **Recalibrate gyro** under **Controls**.

If you installed the older `com.suu.joydeck` package, install `jp.suu.joydeck` as a separate app. Register your Joy-Con controllers, pair Wireless debugging again, and reapply your button mappings and other settings in the new app.

### First-time cursor setup for the AURA home screen

After registering your Joy-Con, use Wi-Fi and Wireless debugging to set up cursor control. Once setup is complete, cursor input is processed on AURA.

1. Connect AURA to Wi-Fi. In JoyDeck, open **Settings → Set up cursor control**.
2. Select **Open developer options** and turn on **Wireless debugging**. If Android asks you to authorize the Wi-Fi network, select **Allow**. For a trusted network you plan to use again, you can select **Always allow on this network**. Open **Pair device with pairing code** and leave it open while you enter the six-digit code in JoyDeck.
3. After pairing, the **Use your Joy-Con after a restart?** prompt lets you enable automatic recovery. It is off by default. You can change it later in **Settings**.

#### Using the cursor after a restart

To have JoyDeck turn on Wireless debugging when AURA starts, select **Restore Wireless debugging too** after pairing. To enable it later, open **Settings**, turn on **Automatic recovery after restart**, and open **Restore debugging at boot**. If permission is required, select **Grant permission and turn on**. JoyDeck uses the paired ADB connection on AURA to grant itself permission to change this setting.

Once pairing and Joy-Con registration are complete, JoyDeck turns Wireless debugging on once per boot when AURA connects to an authorized Wi-Fi network. Authorize each new network on AURA first. If you then turn debugging off yourself, it stays off for the rest of that boot.

Turn off **Restore debugging at boot** to stop JoyDeck from changing the device setting. **Turn off automatic recovery** works offline and disables both automatic mouse setup and restoration of Wireless debugging at boot. To revoke the settings permission itself, run `pm revoke jp.suu.joydeck android.permission.WRITE_SECURE_SETTINGS` in an authorized ADB shell.

Automatic setup uses the wireless ADB connection you authorized on AURA to start the bundled mouse helper with ADB shell privileges. If the connection to the helper drops, JoyDeck retries according to your recovery settings. If an older helper is still running after an update and JoyDeck cannot connect, restart AURA and set up cursor control again.

## Build and release

Install JDK 17, Android SDK Platform 35, Build Tools 35.0.0, and NDK 27.2.12479018. To install the APK with ADB, also install Android SDK Platform-Tools and make the `adb` command available. Set `ANDROID_HOME` and `ANDROID_NDK_HOME` to specify the SDK and NDK locations.

```sh
./tools/check.sh
```

This runs the tests and builds a debug-signed `Builds/JoyDeck.apk`. To build only the APK, run `./tools/build.sh`.

On GitHub, open **Actions → Release APK → Run workflow**, select `main`, and enter the version and build number. For version `1.0.0` and build `00`, the workflow attaches a signed APK to the `v1.0.0` release. Keep using the same PKCS#12 key with the alias `joydeck`. Configure the key as Base64-encoded `JOYDECK_RELEASE_KEYSTORE` and its password as `JOYDECK_RELEASE_PASSWORD` in GitHub Actions secrets.

The APK and Play AAB workflows use the same `versionCode`. The major version is followed by two digits each for the minor version, patch, and build. Version `1.0.0`, build `00`, gives `1000000`. Version `1.2.3`, build `00`, gives `1020300`. Increase the build number when distributing another build of the same version. A suffix such as `-rc.1` marks a prerelease and does not change the code. For example, if you distribute `1.2.3-rc.1` as build `00`, use build `01` for the final `1.2.3` release. Its code is `1020301` and its GitHub tag is `v1.2.3+build.01`.

### Android XR track on Google Play

For Google Play, build a signed arm64 `Builds/JoyDeck.aab`. The app opens in Home Space. The AAB requires Android XR spatial capabilities and Bluetooth Low Energy (BLE). Before a production release, target XREAL AURA in the Play Console device catalog and exclude other devices.

For a local build, use JDK 17 and set `JOYDECK_KEYSTORE` to the path of the Play upload key and `JOYDECK_STORE_PASSWORD` to its password. If the key alias is not `joydeck`, set `JOYDECK_KEY_ALIAS`. If the key password differs from the store password, also set `JOYDECK_KEY_PASSWORD`. In the command below, the last two arguments are the version name and version code. Choose an integer version code greater than every version code previously uploaded to Play.

```sh
./tools/check.sh --bundle 1.0.0 1000000
```

The build downloads pinned versions of bundletool and AAPT2, then checks the AAB signature, Android 14 arm64 split APKs, and native-library compatibility with 16 KB pages. The **Build Play App Bundle** GitHub Actions workflow runs the same checks. Use a separate upload key from the APK release key. Configure the Base64-encoded key as the `JOYDECK_PLAY_UPLOAD_KEYSTORE` secret and its password as `JOYDECK_PLAY_UPLOAD_STORE_PASSWORD`. If needed, set the `JOYDECK_PLAY_UPLOAD_KEY_PASSWORD` secret and the `JOYDECK_PLAY_UPLOAD_KEY_ALIAS` variable. Download the AAB from the workflow artifact and test it first in an Android XR internal testing track.

The store listing should explain that JoyDeck requires XREAL AURA and Joy-Con 2, uses Wi-Fi and Wireless debugging for initial cursor setup, and is not an official Nintendo app. Add the [store icon](store/joydeck-icon.png), and publish the same [Japanese privacy policy](app/assets/privacy-ja.txt) and [English privacy policy](app/assets/privacy-en.txt) used in the app at publicly accessible URLs that do not require a sign-in. In Play Console, provide the privacy-policy URL, developer contact details, the Data safety form, the purpose of the `connectedDevice` foreground service, and a demo video. To update an existing installation, sign the APK with the same app-signing key as the installed APK.

## License

JoyDeck itself is licensed under the [MIT License](LICENSE). The APK includes third-party license texts and notices in `assets/third_party_licenses/`.

| Library included in the APK | Version and license |
| --- | --- |
| [LibADB Android](https://github.com/MuntashirAkon/libadb-android/tree/3.1.1) | 3.1.1. Apache-2.0 is selected. Additional licenses for included code are in the APK. |
| [SPAKE2 Java/Android](https://github.com/MuntashirAkon/spake2-java/tree/2.2.1) | 2.2.1. LGPL-3.0. Includes C source for Android JNI. |
| [Bouncy Castle](https://github.com/bcgit/bc-java/tree/r1rv81) | 1.81. Bouncy Castle License. |
| [Conscrypt](https://github.com/google/conscrypt/tree/2.5.3) | 2.5.3. Apache-2.0. The BoringSSL license is also included in the APK. |

The APK contains the corresponding SPAKE2 source archives, `spake2-java-2.2.1-source.tar.gz` and `spake2-c-source.tar.gz`. You can also [get upstream version 2.2.1 with its submodules](https://github.com/MuntashirAkon/spake2-java/tree/2.2.1) and modify it. Build it with the upstream Gradle command `./gradlew :android:assembleRelease`, then replace the AAR in a local build with `JOYDECK_SPAKE2_AAR=/path/to/modified.aar ./tools/build.sh`. The resulting build uses your local signing key.

For Joy-Con 2 communication, see the [public protocol notes](https://github.com/JoeGeC/joycon2android/blob/main/docs/protocol.md). The rumble packets are based on the [linux-switch2 protocol notes](https://github.com/novakpetya/linux-switch2/blob/main/PROTOCOL.md#44-rumble--haptics). The [mouse helper protocol](docs/mouse-bridge.md) describes communication between the app and its helper on the device.
