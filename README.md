# Fleet Updater for ExpressLRS

Android app to update ExpressLRS radios, TX modules and receivers one at a time over their own Wi-Fi hotspot.

![First screen, update available, installing, completed](docs/screenshots.png)

Choose an ELRS 4.x version, turn on one device, and the app identifies it, installs the version with the device's own binding and settings, and checks the result. It updates devices running ELRS 3.3.0 or later, and can move between 4.x versions. It cannot go back to 3.x. It can also set a binding phrase on each device. See [docs/design.md](docs/design.md).

Status: experimental. Test the link, outputs and failsafe without propellers after every update.

Not an official ExpressLRS product. ExpressLRS is a trademark of ExpressLRS LLC.

## Install

Requires Android 10 or later.

1. On the phone, download the APK from the [latest release](https://github.com/endymuhardin/elrs-fleet-updater/releases/latest).
2. Open it. When Android asks, allow installs from unknown sources for the browser or file manager you used.
3. Play Protect may scan the app before it is installed.

Installed this way on a Redmi Note 9 Pro with Android 12.

## Tested on

In every update listed, the app read the new version back and found the binding and settings unchanged. The last column is what was tested beyond that.

| Device | Type | Chip | ELRS versions | Also tested |
|---|---|---|---|---|
| RadioMaster Pocket internal (2 units) | TX | ESP32 | 4.0.0 ↔ 4.1.0, 4.0.1 → 4.1.0 | Setting a binding phrase, link |
| HappyModel ES24 Slim Pro | TX | ESP32 | 4.0.0 ↔ 4.1.0 | |
| RadioMaster Nomad | TX | ESP32, LR1121 | 4.0.0 ↔ 4.1.0 | |
| MATEK R24-D | RX | ESP8285 | 4.0.0 → 4.1.0 | Link, telemetry |
| Generic PWM receiver, identifies as BETAFPV PWM 2.4GHz RX | RX | ESP8285 | 3.5.3 → 4.0.0 → 4.1.0 | |

Not tested yet: ESP32 receivers, and setting a binding phrase on a receiver.

Tested another device? Open a pull request that adds a row to this table, or an issue if the update failed. State the product name the app shows, the versions before and after, and what you tested. Do not post your binding phrase or UID.

## Build

Requires JDK 17 or later and the Android SDK (platform 35).

```
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

## Release

Releases are signed on the maintainer's computer. The key is kept in Bitwarden, not in this repository or in GitHub, and `release.sh` deletes its local copy when it ends.

1. Once only: `./signing-key.sh`, then commit `signing-cert.sha256`.
2. Set `appVersion` in `app/build.gradle.kts`, commit and push. Versions are `year.month.release`, for example `2026.12.1`; release starts at 1 each month.
3. `export BW_SESSION=$(bw unlock --raw)`, then `./release.sh`.

## Licence

GPL-3.0. See [LICENSE](LICENSE).
