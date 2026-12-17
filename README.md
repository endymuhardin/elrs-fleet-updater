# ELRS Deployer

Android app to update ExpressLRS radios, TX modules and receivers one at a time over their own Wi-Fi hotspot.

Choose an ELRS 4.x version, turn on one device, and the app identifies it, installs the version with the device's own binding and settings, and checks the result. See [docs/design.md](docs/design.md).

Status: experimental. Tested on one device, a RadioMaster Pocket internal module (4.0.0 to 4.1.0). Receivers and ESP8285 devices have not been flashed yet.

Not an official ExpressLRS product.

## Build

Requires JDK 17 or later and the Android SDK (platform 35).

```
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

## Licence

GPL-3.0. See [LICENSE](LICENSE).
