# SignalHunt V4
## Install on Android from the existing flat GitHub repository
1. Extract the separate V4 Android flat-update ZIP. Upload **all** its contents except build-apk.yml to the main repository root. Keep existing files. Replace same-name files.
2. Open the existing `.github/workflows/build-apk.yml` in GitHub, choose Edit, replace its entire content with the supplied build-apk.yml, and commit. Do not leave the workflow at the root only.
3. Under Actions, select Build SignalHunt V4 APK, Run workflow, main. Download the SignalHunt-V4-APK artifact after a successful run; extract app-debug.apk.
4. Install it on your Android device. V4 uses com.signalhunt.locator.v4 and installs beside V3. Allow Nearby devices and precise Location when scanning.
5. Swipe the navigation bar horizontally if Audit or Packets is off-screen.
For a structured repository, use the full source ZIP retaining folders, including .github, then run the same workflow. Do not flatten the full source ZIP.

## Windows
Open windows/Start-SignalHunt.bat in the full source ZIP. Python 3 and optional Bleak (Install-Bluetooth.bat) are required; Wireshark/Npcap is required for existing own-host capture. Windows CI builds a portable EXE when run from the complete source layout.
Audit accepts a decoded UTF-8 AndroidManifest.xml. Android Audit accepts XML or a selected standalone APK (up to 128 MiB). Windows currently does not decode binary APK manifests directly.

## What changed
- Network pane shows observed DNS-SD IPs, local addresses, gateway and DNS on Android. Windows shows OS addresses and neighbor cache. Wi-Fi survey shows observed radio identifiers, not an invented IP.
- Local Bluetooth, network, imported packet metadata and DNS results are visible; exports still redact identifiers by default. Packet and network identifiers may be present on-screen. Export redaction is not network anonymity.
- Bluetooth only reveals its own address and advertised clues; no guaranteed IP for BLE devices or Wi-Fi SSIDs. Network discovery is not a complete host inventory. Do not interpret a missing address as a device being absent.
- Battery and GATT buttons now explain missing pairing/permissions; paired BLE reads no longer require redaction off. An explicit confirmation, progress dialog, cancel action, timeout and status messages are provided. Only compatible paired devices expose readable battery/service data.
- Unnamed device labels are inferred only from advertised appearance, service UUIDs, Bluetooth class or company ID. Labels are clues, not verified model or owner identity.
- Audit contains APK declaration review (Android), decoded manifest review (both), own-device diagnostics (Android), a synthetic permission simulation (Android), and help. Review hints are not proof of a vulnerability.
- Device assessment dialog summarizes observed metadata and provides existing paired read-only actions. It does not send control commands to unknown devices.
- This retains V3 packet metadata import, proximity tracking, Wi-Fi survey, report export and lab utilities. Android live IP capture, remote privilege bypass, private account discovery, screen access and device takeover are not implemented.

## Validation
Windows pure-Python capture and manifest tests, Python syntax checks, XML and workflow checks can be run locally. GitHub CI compiles Android and runs existing Java tests. Actual Android runtime, BLE hardware and Windows UI have not been verified in the development environment.
