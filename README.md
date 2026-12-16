# Nothing-Island

Nothing-Island is an Android app that draws an iOS-style Dynamic Island pill over the camera cutout. It shows live activity for media, calls, messages and system events, and it includes a companion setup screen for modules, calibration and permissions.

## Features

- **Media player**: album art, title, artist, play/pause, next/previous, seek bar, favourite and audio output switch.
- **Calls**: incoming call cards with accept and decline, minimise to ignore a ringing call, ongoing call controls (mute, speaker, hang up, expand and collapse).
- **Messages**: WhatsApp and Instagram message pop-ups, reply from the island, message count, open chat.
- **Charging and Bluetooth**: battery level while charging, Bluetooth device connection cards.
- **Timers and clocks**: clock timer, stopwatch, ringing alarms, workouts.
- **Live activities**: screen recording timer with stop, file transfer progress, torch with brightness levels, hotspot, Maps navigation cards with actions, rides and deliveries, sports scores and flights, Shazam music recognition, pinned note, system glimpses.
- **Privacy dots**: green camera and orange microphone indicators (read from the system camera and audio recording callbacks, no microphone permission needed).
- **Quick calls**: bar of up to four favourite contacts, with WhatsApp call support.
- **Design and calibration**: pill position (x/y offset), compact width and height, Android or iOS gesture style, per-module on/off switches, smart hide in landscape for video and game apps.
- **Placement**: top centre over the camera cutout in portrait, beside the cutout (centred on it) in landscape.

## Requirements

- Android 11 (API 30) or newer.
- Android SDK Platform 35 and Android Gradle Plugin 8.7.3 (the Gradle wrapper uses Gradle 8.9).
- JDK 17.
- Android Studio (recommended) or the command line with `ANDROID_HOME` set.

## Required permissions

The app asks for these permissions on the first run from the **Permissions** section of the setup screen.

| Permission | Why it is needed |
| --- | --- |
| **Accessibility service** (`IslandService`) | Draws the overlay pill over other apps and reads window state to detect the foreground app, the keyboard, the notification shade and smart hide. |
| **Notification listener** (`MediaListenerService`) | Reads active media sessions, calls, messages, timers, alarms, navigation, downloads, screen recording and other live notifications. |
| **Bluetooth** (`BLUETOOTH_CONNECT`) | Shows connected Bluetooth devices and battery level. |
| **Phone and contacts** (`READ_PHONE_STATE`, `ANSWER_PHONE_CALLS`, `CALL_PHONE`, `READ_CONTACTS`) | Detects calls, shows caller names from contacts, and answers, declines or hangs up calls, including quick calls. |
| **Camera** (`CAMERA`) | Turns the torch on and off from the island. |
| **Audio settings** (`MODIFY_AUDIO_SETTINGS`) | Switches call audio between earpiece, speaker and Bluetooth. |
| **Network state** (`ACCESS_WIFI_STATE`, `ACCESS_NETWORK_STATE`) | Shows hotspot and network related activity. |
| **Ignore battery optimisations** (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) | Requests the system keep the accessibility service alive. The app does not run in the background on its own; it only reacts to notifications and window events. |

The app does not use any analytics, ads or third-party SDKs, and it does not have Internet permission. All settings and quick contacts stay on the device in local app storage.

### Enable the services after install

1. Open the app and go to **Permissions**.
2. Turn on **Accessibility** for Nothing-Island (Settings > Accessibility > Installed apps > Nothing-Island).
3. Turn on **Notification access** for Nothing-Island (Settings > Notifications > Device & app notifications, or Special app access > Notification access).
4. Grant the runtime phone, contacts, Bluetooth and camera permissions when asked.

## Install (sideload)

1. Build or download the debug APK (`app/build/outputs/apk/debug/app-debug.apk`).
2. Copy the APK to the phone, or install it over USB with:
   ```
   adb install -r app-debug.apk
   ```
3. If Android blocks the install, allow installs from unknown sources for the app you use to open the APK (for example Files or the browser): Settings > Apps > Special app access > Install unknown apps.
4. If Android shows **Restricted setting** and blocks the Accessibility or Notification access switch, open Settings > Apps > Nothing-Island, tap the three-dot menu, and choose **Allow restricted settings**. Then return and turn the service on.
5. On some phones (Xiaomi/HyperOS, Oppo/ColorOS, Vivo, Samsung), also turn off battery optimisation for Nothing-Island and allow auto-start so the service stays on.

## Build

1. Clone the repository.
2. Open the project in Android Studio (Ladybug or newer), or create `local.properties` with your SDK path:
   ```
   sdk.dir=/path/to/Android/Sdk
   ```
   `local.properties` is ignored by Git and must not be committed.
3. Build a debug APK:
   ```
   ./gradlew assembleDebug
   ```
   On Windows use `gradlew.bat assembleDebug`.
4. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
5. To install it on a connected phone:
   ```
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

The project uses only the AndroidX dynamic animation library (`androidx.dynamicanimation:dynamicanimation:1.0.0`). No API keys or signing keys are needed for debug builds.

## Disclaimer

This project is unofficial and is not affiliated with, endorsed by, or sponsored by Nothing Technology Limited or Apple Inc.
