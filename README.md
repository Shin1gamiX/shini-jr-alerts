<img align="right" width="104" alt="Shini Jr wearing headphones" src="app/src/main/res/drawable-xxxhdpi/dot_blossie.png">

# Shini Jr Alerts

Send a short message, reminder or status update to your Android phone. Tap a notification to read the full message, follow an optional HTTPS link, or browse earlier alerts by day, week and year.

Build the **local** version to try the app without an account. Build the **push** version with your own Firebase project to receive alerts while the app is closed. This repository distributes source code only.

[Screenshots](#screenshots) · [Build and install](#build-and-install) · [Enable push](#enable-push) · [Send an alert](#send-an-alert) · [Integrate a sender](docs/messages.md) · [Optional MCP setup](sender/CONNECT.md)

## Screenshots

These fictional alerts come from the local build of v0.5.1 on an Android 13 emulator. Select an image to view it at full size.

### Notification panel

In **Recent alerts**, a red outline distinguishes [Urgent](#urgent-alarms) from High. In the notification panel, the leak alert starts with `🚨 URGENT ·`. Both screens offer **Stop alarm** while the alarm is active. Android controls grouping and icon colors.

<p align="center">
  <a href="docs/screenshots/recent-alerts.png"><img src="docs/screenshots/recent-alerts.png" width="350" alt="Recent alerts with a red Stop alarm button and an outlined URGENT badge above High, Medium, Low and Info"></a>
  <a href="docs/screenshots/notification-panel.png"><img src="docs/screenshots/notification-panel.png" width="350" alt="Android notification panel with the Urgent kitchen leak, a siren icon and Stop alarm above the other four alert levels"></a>
</p>

### Alert details and Setup

Open the alert to see its send time, full message and optional link. In **Setup**, select **Urgent** to try the alarm locally without configuring Firebase.

<p align="center">
  <a href="docs/screenshots/alert-details.png"><img src="docs/screenshots/alert-details.png" width="350" alt="Kitchen leak details with a red outlined URGENT badge, send time and example sensor link"></a>
  <a href="docs/screenshots/setup.png"><img src="docs/screenshots/setup.png" width="350" alt="Setup with ringing enabled, URGENT selected for the local test and a warning that the alarm can sound"></a>
</p>

## Build and install

You need a JDK (tested with **JDK 21**), Android SDK Platform **36**, Build Tools **36.0.0**, and an Android **8.0+** device or emulator. Android Studio's SDK Manager can install the SDK components. Set `JAVA_HOME` to your JDK and `ANDROID_HOME` to your SDK directory, or let Android Studio configure the SDK location in `local.properties`.

Extract the ZIP from GitHub's **Code** menu or clone the repository.

```sh
git clone https://github.com/Shin1gamiX/shini-jr-alerts.git
cd shini-jr-alerts
```

Run the build commands from the repository root. On the first online build, the wrapper retrieves Gradle 9.9.4 and verifies its SHA-256 checksum. Gradle then resolves the build dependencies. SDK auto-installation is disabled.

**Windows PowerShell**

```powershell
.\gradlew.bat :app:assembleLocalDebug
```

**macOS or Linux**

```sh
# If you extracted a ZIP, run chmod +x gradlew first.
./gradlew :app:assembleLocalDebug
```

1. Transfer `app/build/outputs/apk/local/debug/app-local-debug.apk` to the phone and open it. If prompted, allow that file manager to install unknown apps, then revoke the permission afterwards. With USB debugging enabled and a trusted computer, you can instead run `adb install -r app/build/outputs/apk/local/debug/app-local-debug.apk`.
2. Open **Shini Jr Alerts → Setup**. On Android 13 and later, tap **Allow notifications**. Check **Open notification settings** if a permission or channel is off.
3. Pick a level under **Local test**, then tap **Send local test notification**. Tap the resulting notification to see its details. Tap the month in **Recent alerts** to jump to a date.

> [!IMPORTANT]
> Alerts can show their **full title and body on the lock screen**. Check your device's lock-screen settings before sending personal messages. Keep passwords, access codes and other secrets out of alerts.

## Enable push

Use a phone with Google Play services and an internet connection. You can skip the local build and start here once the build tools are ready.

1. Create your own project in the [Firebase console](https://console.firebase.google.com/). Note its **project ID** for the sender.
2. [Add an Android app](https://firebase.google.com/docs/android/setup) with the exact package name `io.github.shin1gamix.shinijralerts`. If you want your own application ID, first add a line such as `alertsApplicationId=org.example.myalerts` to the root `gradle.properties` and register that value instead. The Kotlin namespace can stay unchanged.
3. Put the Android **client** file at `app/src/push/google-services.json`. Git ignores it. Keep service-account keys and sender credentials outside the checkout and the app.
4. In the project's API settings, enable the **Firebase Cloud Messaging API (HTTP v1)** if needed. Build the push variant with the command for your platform.

```powershell
# Windows PowerShell
.\gradlew.bat -PwithPush=true :app:assemblePushDebug
```

```sh
# macOS or Linux
./gradlew -PwithPush=true :app:assemblePushDebug
```

Install `app/build/outputs/apk/push/debug/app-push-debug.apk` using the same steps as above.

### Register a phone

1. Prepare the sender first. Open **Setup → Register this phone**. If this phone uses a previous version, read the migration note below before confirming.
2. Tap **Register**. When Firebase confirms registration, select **Copy installation ID**. Transfer that ID privately to the sender. The app marks the clipboard content as sensitive and excludes the saved identifier from backups.
3. Update your sender when the ID changes, including after clearing app data or reinstalling. The phone renews registration with Firebase after you opt in. Transferring the ID to your sender is a separate manual step.

> [!WARNING]
> **Upgrading from v0.4 or earlier** — Firebase invalidates the old token on successful registration with a Firebase installation ID (FID). Until each sender has the replacement ID, pushes can fail. A backup of the old token cannot undo this. During migration, older app installations can use the manual sender's `--legacy-token` option or the existing `SHINI_DEVICE_TOKEN` environment variable. Configure just one target. [Firebase migration guide](https://firebase.google.com/docs/cloud-messaging/migrate/tokens-to-fids)

Both builds use the same application ID by default. Keep the **same ID and signing key** to install an update over a previous build. Debug builds are for personal testing. For long-term distribution, [sign your own release](https://developer.android.com/studio/publish/app-signing) and keep the key safe.

## Send an alert

The command-line sender uses **Python 3.12+** and the standard library. Use `python3` or `py -3` in place of `python` if needed. Try this first with sample text. It prints a payload with a dummy installation ID and makes no network request. Keep in mind that message text entered at the command line may remain in shell history.

```sh
python sender/send_alert.py --project example-alerts --title "Garden" --body "Water the basil" --importance low --dry-run
```

For one real push, run the sender on a trusted machine.

1. Use an account with `cloudmessaging.messages.create` on your Firebase project. See the [FCM IAM roles](https://docs.cloud.google.com/iam/docs/roles-permissions/firebasecloudmessaging) and [HTTP v1 authorization guide](https://firebase.google.com/docs/cloud-messaging/send/v1-api).
2. Sign in with the [Google Cloud CLI](https://docs.cloud.google.com/sdk/gcloud/reference/auth/application-default/print-access-token) using `gcloud auth application-default login`. The script asks `gcloud` for a short-lived access token. Alternatively, supply a valid OAuth access token in the sender's `SHINI_FCM_ACCESS_TOKEN` environment variable.
3. Replace `example-alerts` with your **project ID** and run the command below. Paste the installation ID at the hidden prompt. For a non-interactive sender, provide `SHINI_INSTALLATION_ID` through a private environment.

```sh
python sender/send_alert.py --project example-alerts --title "Garden" --body "Water the basil" --importance low
```

**Verify delivery.** Leave the app with Home and lock the phone. Send a new alert from another trusted machine if you want to test with your PC off. Compare the ID printed by the sender with the one in the alert details. An FCM acceptance receipt confirms submission. Only the phone can confirm delivery.

## How it works

```mermaid
flowchart LR
    S[Python sender or MCP tool] -->|Authenticated HTTP v1| F[Firebase Cloud Messaging]
    F -->|Data message| A[Android app]
    L[Local test] --> A
    A --> D[(Recent alerts)]
    A --> N[Android notification]
```

The Kotlin and Jetpack Compose app saves up to **100** alerts in a local SQLite database. It groups them by local calendar day, using the FCM send time when available and receipt time otherwise. Duplicate IDs are ignored while retained. Tapping the notification opens the saved alert. Opening its link takes another tap.

| Level | Default Android channel behavior |
| --- | --- |
| 🔵 Info | Minimized |
| 🟢 Low | Silent |
| 🟠 Medium | Standard notification, the default |
| 🔴 High | May show a heads-up notification |
| 🚨 Urgent | Rings and vibrates for up to 60 seconds, even in Silent mode when alarms are allowed |

Device settings control the final sound, visibility and interruption level. The [message reference](docs/messages.md) covers the payload, retries and troubleshooting.

A sender needs to be running **when it sends**. For unattended alerts, run your own sender on an available host. No public webhook or permanently running PC is required. The optional [MCP connector](sender/CONNECT.md) lets a trusted client send to one configured device over standard input and output.

## Urgent alarms

Look for the bold, red-outlined **URGENT** badge in Recent alerts, alert details and the Setup test menu. High keeps its regular label. The notification prefix leaves the original message title unchanged in the inbox.

Use `urgent` for time-critical messages. **Setup → Ring for urgent alerts** starts enabled. Set a comfortable alarm volume, select **Urgent** in the local test menu and send a local notification. Tap **Stop alarm** in the notification or app, or open that alert to silence it. Turning the switch off stops a current alarm and keeps future urgent alerts visual.

The app uses a short-lived foreground service for alarm audio, vibration and a timed CPU wake lock. It leaves the phone's volume and Do Not Disturb settings unchanged. Keep alarm volume above zero and allow alarms in Do Not Disturb. An urgent alert can arrive silently if the channel is blocked or lowered, [Android restricts background starts](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start), or the push is stale. Test on your own device with the screen locked.

The sender sets a two-minute [FCM lifetime](https://firebase.google.com/docs/cloud-messaging/customize-messages/setting-message-lifespan) for Urgent. Try the payload without ringing a phone.

```sh
python sender/send_alert.py --project example-alerts --title "Freezer door open" --body "Please check the door now." --importance urgent --dry-run
```

## Development

Read the [compatibility notes](docs/compatibility.md) for the sender migration order, rollback limits, dependency choices and maintenance checks.

The build selects one flavor at a time. Use `-PwithPush=true` for every push task, including lint. From the repository root, run these checks with `.\gradlew.bat` in place of `./gradlew` on Windows.

```sh
python -B -m unittest discover -s sender -p "test_send_alert.py" -v
./gradlew --warning-mode=fail :app:assembleLocalDebug :app:lintLocalDebug
./gradlew --warning-mode=fail -PwithPush=true :app:assemblePushDebug :app:lintPushDebug
```

Shared UI, storage and notification logic live in [app/src/main](app/src/main). The [local](app/src/local) and [push](app/src/push) source sets supply different registration behavior. [sender](sender) is an independent Python tool.

## License

Shini Jr Alerts is available under the [MIT License](LICENSE). The Gradle wrapper scripts and JAR retain their [Apache 2.0 license](https://www.apache.org/licenses/LICENSE-2.0), also included in the JAR under `META-INF/LICENSE`. Dependencies retain their respective licenses.
