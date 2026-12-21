# Compatibility notes for v0.5.1

Reviewed 21 December 2026. These notes describe the versions used for this release. Check current release notes and advisories again before updating a build or a sender.

## Upgrading from v0.5.0

Install the new build over the previous app with the same application ID and signing key. An already registered installation needs no new sender configuration. This update changes the presentation of Urgent alerts. It keeps the wire value `urgent`, existing channels, stored titles, alarm settings and database schema.

The badge uses [Compose Foundation 1.11.4](https://developer.android.com/jetpack/androidx/releases/compose-foundation#1.11.4) and [bold text](https://developer.android.com/reference/kotlin/androidx/compose/ui/text/font/FontWeight). Android controls the [notification template](https://developer.android.com/develop/ui/views/notifications/custom-notification). A siren and an uppercase label in the title identify the level even if the device hides the [accent color](https://developer.android.com/reference/android/app/Notification.Builder).

## Migrating older registration tokens

1. Deploy support for both target types to **every sender**. Keep the existing registration token available for installations still on the old version.
2. Install the update with the same application ID and signing key. Keep your sender ready when you confirm registration in Setup.
3. Transfer the registered Firebase installation ID (FID) privately to each sender. Use `message.fid` for this installation. The Android app has no registration endpoint and cannot confirm the sender's state.
4. Send one test from each source. Confirm the notification and message ID on the phone. Repeat the handoff if Setup reports an ID change.

FCM stops accepting the previous registration token once FID registration succeeds. A sender that still targets it can get `404 UNREGISTERED`. Restoring a saved copy of that token cannot restore delivery. Keep FID support in a rollback. Remove the legacy sender path after all devices you support have migrated. See [Firebase's migration guide](https://firebase.google.com/docs/cloud-messaging/migrate/tokens-to-fids) and the [message example](messages.md).

## Android

- **Build tools** use JDK 21 and [Gradle 9.9.4](https://docs.gradle.org/9.9.4/release-notes.html). The wrapper pins the [published distribution checksum](https://gradle.org/release-checksums/). The earlier 9.3.1 pin predates fixes for [local daemon connections](https://github.com/gradle/gradle/security/advisories/GHSA-xwqc-3h47-hg64) and [daemon registry permissions](https://github.com/gradle/gradle/security/advisories/GHSA-35pj-rg5r-8rpv). The wrapper runs on the build host and stays out of the APK.
- **Compiler plugins** use [Android Gradle Plugin 9.5.3](https://developer.android.com/build/releases/agp-9-5-0-release-notes) and [Kotlin 2.5.0](https://kotlinlang.org/docs/releases.html). The top-level Compose compiler plugin [aligns built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin#choose-kgp-version) to 2.5.0. This pair removes the Gradle deprecations we traced to project dependencies and `Configuration.setVisible`.
- **Lifecycle** comes through Activity and Compose. A constraint selects [Lifecycle 2.10.0](https://developer.android.com/jetpack/androidx/releases/lifecycle#2.10.0), which also brings [SavedState 1.4.0](https://developer.android.com/jetpack/androidx/releases/savedstate#1.4.0). The 2.9.4 checks for `RepeatOnLifecycleWrongUsage` and `UnsafeLifecycleWhenUsage` were skipped by the newer analyzer. With 2.10.0 both checks passed on the app and flagged deliberately incorrect code in an isolated test. Revisit the constraint when the UI dependencies select a compatible version on their own.
- **Messaging** uses [Firebase Messaging 26.0.3](https://firebase.google.com/support/release-notes/android) with the [Google Services plugin 4.6.0](https://firebase.google.com/docs/android/setup). Setup calls `register()`. Only `onRegistered` confirms the ID. Auto-initialization is off until registration, then enabled for renewal. The ID stays in private app preferences and is excluded from backup. The app uses the main module following the [Firebase Kotlin migration](https://firebase.google.com/docs/android/kotlin-migration).
- **Compatibility** spans API 26 and later, with compile and target SDK 36. [Core 1.18.0](https://developer.android.com/jetpack/androidx/releases/core), [Activity Compose 1.13.1](https://developer.android.com/jetpack/androidx/releases/activity), [Compose UI 1.11.4](https://developer.android.com/jetpack/androidx/releases/compose-ui), [Material 3 1.4.0](https://developer.android.com/jetpack/androidx/releases/compose-material3) and [coroutines 1.11.0](https://github.com/Kotlin/kotlinx.coroutines/releases/tag/1.11.0) were reviewed together. Newer UI releases exist. [Compose 1.12 and later require compile SDK 37](https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler). Upgrade the SDK, plugin and UI family together and retest the inbox, notification shade and alarm.
- **Vibration** uses [VibrationAttributes on Android 13 and later](https://developer.android.com/reference/android/os/Vibrator). The older overload is isolated to API 26–32. Remove it when the minimum API reaches 33. The notification permission check also handles revocation during delivery.
- **Firebase lint** in AGP 9.5.3 still expects the deprecated `onNewToken` callback. The messaging service suppresses only `MissingFirebaseInstanceTokenRefresh`. Remove that suppression when lint recognizes `onRegistered`.
- **Transitive libraries** include `legacy-support-core-utils:1.0.0` via DynamicAnimation and Play services stats. Its unused [LocalBroadcastManager](https://developer.android.com/jetpack/androidx/releases/localbroadcastmanager) dependency is deprecated. The build removes only this edge for that specific parent version. Recheck resolved classes and metadata before changing it. The Firebase SDK still brings its own `firebase-iid-interop` interface. Keep SDK internals under SDK control.

### Build verification and limits

Both variants passed offline assembly and lint with `--warning-mode=fail`. This flag catches [Gradle deprecations](https://docs.gradle.org/9.9.4/userguide/upgrading_version_9.html). Android lint reports its own results separately.

The pins exceed [JetBrains’ fully supported range for Kotlin 2.5.0](https://kotlinlang.org/docs/gradle-configure-project.html#apply-the-plugin), which ends at Gradle 9.8.1 and AGP 9.4.1. [Gradle’s compatibility table](https://docs.gradle.org/current/userguide/compatibility.html) lists tested Android plugins through 9.5.0-alpha10 at the time of review. We kept the patched Gradle release and tested this combination on JDK 21 with SDK 36. Repeat the checks when changing any of these tools.

Android lint reported zero errors. The local report recommended newer compile and target SDKs. The push report also recommended updates to Core, Compose UI, Foundation, Runtime and Material 3. Review those together with SDK 37. Debug builds may retain symbols in bundled native libraries when strip tools are unavailable.

## Optional sender

The CLI uses Python 3.12+ and the standard library. The optional stdio connector uses [google-auth 2.63.7](https://github.com/googleapis/google-cloud-python/releases/tag/google-auth-v2.63.7) and [MCP 1.30.0](https://pypi.org/project/mcp/1.30.0/). The 1.x maintenance line keeps the current tool schema and covers the [session retention fix](https://github.com/modelcontextprotocol/python-sdk/security/advisories/GHSA-84m7-p3x7-pcfv). Treat the SDK 2.x migration as a separate compatibility change. Test discovery and invocation with the actual client before switching. Keep the transport private.

## Checks for maintainers

Run the [build and lint checks](../README.md#development) and [sender tests](../sender/CONNECT.md#offline-tests). For each Android flavor, inspect the resolved runtime graph. After installing the optional connector in its own virtual environment, inspect the Python packages there.

```sh
./gradlew :app:dependencies --configuration localDebugRuntimeClasspath
./gradlew -PwithPush=true :app:dependencies --configuration pushDebugRuntimeClasspath
./gradlew -PwithPush=true :app:dependencyInsight --configuration pushDebugRuntimeClasspath --dependency localbroadcastmanager
python -m pip check
python -m pip list
```

Check the [Firebase SDK advisories](https://github.com/firebase/firebase-android-sdk/security), [Gradle advisories](https://github.com/gradle/gradle/security/advisories), [MCP advisories](https://github.com/modelcontextprotocol/python-sdk/security/advisories) and the actual HTTP libraries resolved in your environment, including [urllib3](https://github.com/urllib3/urllib3/security/advisories). The optional requirements pin the direct dependencies. Transitive versions can change between installations.

An offline emulator can check the local demo, upgrade behavior, alarms, notification taps and error handling. It cannot establish remote delivery. Test a real registration, a locked phone with the app backgrounded and an ID change using your own project before relying on alerts.
