# SignalHunt — Android
Native one-screen Bluetooth hunter. No Internet permission, server, browser, pairing, or location/GPS collection. Android requires precise location permission for proximity estimation; the app only uses Bluetooth RSSI.

## Get the APK via GitHub (no Android Studio needed)
1. Extract this ZIP. In GitHub, create a new repository (private is fine).
2. Upload **all files and folders** inside the extracted directory to its root. Include **.github/workflows/build-apk.yml** (hidden on some machines). The root must contain settings.gradle, build.gradle and app/.
3. Click Actions > Build SignalHunt APK > Run workflow, or push to main to trigger it automatically. Wait for the green check. If Actions is disabled, enable it in repository settings.
4. Open the successful run and download the **SignalHunt-APK** artifact. Extract its ZIP; the APK is named app-debug.apk.
5. Transfer the APK to your Android device and open it. Android may ask permission for that trusted file installation source; allow installation only for the APK you built, then revoke that source's permission afterwards.
6. Launch SignalHunt and tap Start scan. Approve Nearby devices and precise Location as requested. Keep Bluetooth and Location enabled and the app open.
7. Tap any row to lock it; tap Ignore to remove clutter. Long-press for manufacturer data, address, Bluetooth class, TX power, UUIDs and raw packet. Toggle Show ignored to restore exclusions.

## Local build
Install Android Studio with Android SDK platform 35, JDK 17 and Gradle 8.7. Open the extracted directory, sync Gradle, then Build > Build APK(s), or use `gradle :app:assembleDebug`. The output is app/build/outputs/apk/debug/app-debug.apk.
Run `bash tests/run.sh` to check signal-math logic. The GitHub workflow also runs these tests before attempting the build.

## Behaviours and limitations
- Unfiltered BLE advertisements are scanned continuously while the activity is visible. Classic discovery repeats after each inquiry. Android can deliver inquiry results more slowly than BLE and may throttle or interrupt discovery; its inquiry scan can also find BLE devices. No promise of simultaneous fresh samples.
- Rows are identified by reported Bluetooth address (random/private addresses can change). Cached paired devices are shown as known only until an actual detection; unknown names remain visible.
- Manufacturer company identifiers/advertisement bytes are shown as advertised, not a guessed brand. Device type comes from Bluetooth class where available.
- Default proximity model: -59 dBm at one metre and path-loss exponent 2.5. This is an estimate; focus on stronger signal rather than absolute distance. BLE readings become stale after 15 s; inquiry readings after 45 s. Raw RSSI and smoothed signal are separate.
- A device that is neither advertising BLE nor discoverable via Classic cannot reliably be located. Device names can be withheld. There are no attempts to connect, pair, bypass privacy settings or transmit custom messages.
- Ignore preferences and the timer persist locally; readings are held in the current activity, not uploaded. Scanning stops when the app leaves the foreground.
- Source provided for personal use; this environment has no Android SDK or physical Bluetooth adapter, so APK compilation and hardware behaviour have not been verified here. The included workflow performs the build on GitHub.
