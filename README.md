# Fleet Updater for ExpressLRS

Android app to update ExpressLRS radios, TX modules and receivers one at a time over their own Wi-Fi hotspot.

![First screen, update available, installing, completed](docs/screenshots.png)

Choose an ELRS 4.x version, turn on one device, and the app identifies it, installs the version with the device's own binding and settings, and checks the result. It updates devices running ELRS 3.3.0 or later, and can move between 4.x versions. It cannot go back to 3.x. It can also set a binding phrase on each device. See [docs/design.md](docs/design.md).

Status: experimental. Devices updated so far:

| Device | Chip | Versions |
|---|---|---|
| RadioMaster Pocket internal | ESP32 | 4.0.0 and 4.1.0, both directions |
| HappyModel ES24 Slim Pro | ESP32 | 4.0.0 and 4.1.0, both directions |
| RadioMaster Nomad | ESP32, LR1121 | 4.0.0 and 4.1.0, both directions |
| MATEK R24-D | ESP8285 | 4.0.0 to 4.1.0 |
| BETAFPV PWM | ESP8285 | 3.5.3 to 4.0.0 to 4.1.0 |

Setting a binding phrase is tested on the RadioMaster Pocket only, including the link to an existing receiver.

Test the link, outputs and failsafe without propellers after every update.

Not an official ExpressLRS product. ExpressLRS is a trademark of ExpressLRS LLC.

## Build

Requires JDK 17 or later and the Android SDK (platform 35).

```
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

## Licence

GPL-3.0. See [LICENSE](LICENSE).
