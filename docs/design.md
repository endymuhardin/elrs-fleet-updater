# Fleet Updater for ExpressLRS: design

Android app that updates ExpressLRS radios, TX modules and receivers one at a time over their own Wi-Fi hotspot.

## Scope

Release 1:

- Android 10 or later. Reference phone: Redmi Note 9 Pro, Android 12.
- Devices reached through their default access point only (`ExpressLRS RX` / `ExpressLRS TX`, `10.0.0.1`).
- ESP-based unified targets running ELRS 3.3.0 or later. Only 4.x is installed.

Later, on request: devices joined to a home Wi-Fi network; USB cable updates.

Not included: Lua scripts, Backpacks, STM32, forced flashing, profiles, settings editing, device inventory.

## Workflow

Start (needs internet): user chooses a stable ELRS 4.x version (newest first, none preselected), then the app downloads firmware and hardware layouts.

Loop, one device at a time:

| Step | App | User |
|---|---|---|
| 1. Scan | Waits for an ELRS hotspot | Powers on one device and starts its Wi-Fi |
| 2. Join | Joins the hotspot | Approves the Android prompt if shown |
| 3. Review | Builds the image, shows product, current version, new version | Taps Install |
| 4. Upload | Shows progress | Keeps the device powered |
| 5. Check | Rejoins, reads version and settings | Starts Wi-Fi again if needed, taps Check update, approves the Android prompt |
| 6. Result | Shows the result | Next device or Quit |

Starting Wi-Fi:

- Receiver: keep radios off and wait for the auto-on interval (typically 60 s), or use Enable Rx WiFi in the ELRS Lua script while linked.
- Radio or TX module: Enable WiFi in the ELRS Lua script. Needed again for step 5, because a module that detects the handset does not start Wi-Fi by itself.

## Results

| Result | Meaning |
|---|---|
| Completed | New version read back, settings match |
| Already up to date | Device already runs the selected version |
| Updated, settings differ | New version read back, changed settings listed |
| Not confirmed | File sent, but the device was not read back or does not run the new image. Check again or skip |
| Not supported | Nothing changed, reason shown |

## Rules

1. Keep the active binding, regulatory domain, baud rate, saved Wi-Fi and every other option the device reports.
2. Compare those options after the update, plus PWM settings on receivers.
3. No default values. If a required value is missing, stop before uploading and show the error.
4. Not supported: unknown product name, custom hardware layout, STM32, firmware older than 3.3.0, no matching firmware, a version outside the product's `min_version`/`max_version`, a receiver with a temporary binding (Loaned or Volatile).
5. Check the target in the app. ELRS skips its own target check for gzip uploads.
6. Persist only the downloaded firmware.

## Device interface

| Request | Use |
|---|---|
| `GET /config` | Options, UID, PWM, and product, target and version under `settings` (4.x only) |
| `GET /target` | Product, version, target and region of a 3.x device |
| `GET /hardware.json` | Active hardware layout |
| `POST /update` | Multipart upload with `X-FileSize` header |

## Versions

- The new version must be 4.x. The installed version can be 3.3.0 or later.
- 3.x to 4.x: ELRS converts stored receiver settings (format 7 and 9 to 11) and transmitter settings (7 to 8). It erases the file system, which holds the options edited on the device, so they must be in the image. The check afterwards converts the old PWM values before comparing them.
- 3.x devices left unchanged: before 3.3.0 (the active receiver binding is not reported), LR1121 (only one of two regions is reported), and edited pin layouts (`customised` in `/hardware.json`).
- 4.x does not connect to 3.x, so both ends must be updated.
- Going from 4.x back to 3.x is not supported: ELRS resets stored settings (transmitter model settings, receiver settings including PWM) when their format is newer than the firmware.
- Moving between 4.0.0, 4.0.1 and 4.1.0 in either direction keeps the format (TX 8, RX 11). Check the format version for each new release, then raise `NEWEST_WITH_KNOWN_FORMAT`. Going back from a newer release than that is refused.

## Binding

- Transmitter: the UID comes from `options.uid`. If absent, the module derives it from its MAC address, so the image must also omit it.
- Receiver: flashing an image with a UID replaces the active binding. The image must carry the active UID from `config.uid`, which can differ from `options.uid` if the receiver was rebound after its last flash.

## Image

Same layout as the Web Flasher's `configure.js`: firmware, product name (128 bytes), Lua name (16), options JSON (512), hardware layout JSON (2048), logo.

- Firmware: `firmware.zip` of the release, folder `LBT` if the device reports `CE_LBT`, otherwise `FCC`.
- Targets, layouts and logos: the shared `hardware.zip`, as the Web Flasher does.
- ESP8285 uploads are gzip files; ESP32 uploads are not.
- The check after an update recognises the device by this image's `flash-discriminator`.
- Options: as reported by the device, with a new `flash-discriminator` and without `customised`.

`WebFlasherComparisonTest` summarises the image of each case in `ELRS_COMPARE_DIR/cases.json` for comparison with `configure.js`.

## Binding phrase

Optional, on the first screen. Empty keeps each device's own binding.

- UID: first 6 bytes of the MD5 of `-DMY_BINDING_PHRASE="<phrase>"`, UTF-8.
- The UID goes into the image, so setting a phrase is an install, also when the device already runs the chosen version. There is no separate settings request.
- The check afterwards expects the new UID and every other setting unchanged.
- A device that already has the UID is treated as if no phrase was given.
- The phrase applies to every device scanned until it is cleared. It is not stored or logged.
- A phrase that starts or ends with a space is refused, because phone keyboards add them.

## Build order

1. Read only: join, show product, version and settings. Run on every device.
2. Build images and compare with the official Web Flasher output. No flashing.
3. Flash one RadioMaster Pocket (recoverable over USB with EdgeTX passthrough).
4. Complete the loop.

## Licence

GPL-3.0, to allow reuse of ExpressLRS and ELRS Mobile code.
