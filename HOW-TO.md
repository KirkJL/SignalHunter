# SignalHunt V3 | Wireless diagnostics workstation
**Matrix-inspired black / neon green interface. Local-first. Build and use only for your own hardware or authorized university labs.**

## 1. What you receive
- Android: V2 preserved, V3 source + GitHub APK workflow. Native BLE/Classic discovery, Hunter, Wi-Fi survey, DNS-SD service inventory, GATT metadata explorer, PCAP/PCAPNG/HCI/JSON import, local reports, DNS and subnet lab, hash tools.
- Windows: Python desktop workstation, live local-IP capture using Wireshark's dumpcap/Npcap, imported captures, BLE via optional Bleak, GATT service metadata, local neighbor cache, Wi-Fi survey, DNS/subnet/hash tools, CSV/JSON. The full repository includes an optional GitHub Windows workflow to produce a portable .exe.
- Shared synthetic capture fixtures: documentation-only IPs (192.0.2.10 and 198.51.100.20). No actual captured traffic.
- Matching PNG and ICO icons.

## 2. Android — easiest update for your current GitHub repository
1. Extract **SignalHunt-V3-Android-Flat-Update.zip**.
2. In your existing SignalHunter repo, upload all the Java source and test files, AndroidManifest.xml and **signalhunt_icon.png** at repository root. Replace matching names when GitHub asks. Do not delete index.html or the old app source.
3. Edit **.github/workflows/build-apk.yml** and replace its entire contents with the included build-apk.yml. Do not merely upload the workflow file to the root.
4. Commit. Open Actions > Build SignalHunt V3 APK > latest run. Wait for the green check, download the SignalHunt-V3-APK artifact and extract app-debug.apk.
5. Open the APK on Android. Grant install permission for that trusted installer source if prompted; turn that permission back off afterward. V3 has a distinct application ID, so your installed V1/V2 stay intact. Debug signing keys can differ between GitHub runs; if updating V3 fails due to signature mismatch, export reports before removing the old V3.
6. Grant Nearby Devices and precise Location for Bluetooth. Keep Bluetooth/Location enabled. Press Start scan.

For a conventional project, extract the full source and upload it with folder structure preserved, including root .github/workflows. Or open android/ in Android Studio (JDK 17, Android SDK 35, Gradle 8.7). Build :app:assembleDebug. The root GitHub workflows detect the android/ project.

## 3. Windows — run the workstation
1. Extract **SignalHunt-V3-Windows.zip** into a folder.
2. Install Python 3.10+ from https://www.python.org/downloads/windows/ (include Tcl/Tk; standard installer does by default). Verify with py -3 --version. If Python's launcher is absent, Start-SignalHunt.bat falls back to python.
3. Double-click Start-SignalHunt.bat. Imports, Lab, reports and offline packet parsing work without Wireshark or Bleak.
4. For live capture, install Wireshark from https://www.wireshark.org/download.html including Npcap. Use the official installer and only the normal authorized adapter access. SignalHunt does not install drivers or elevate itself. If dumpcap has insufficient capture permission, follow your institution's approved access policy.
5. For Windows BLE, run Install-Bluetooth.bat once to install the optional Bleak package from PyPI; reopen SignalHunt.
6. For a portable EXE, upload the **full source** preserving the root structure and run Actions > Validate Windows workstation. The artifact includes SignalHunt-V3.exe. Npcap/dumpcap is still a separate requirement for live capture. No EXE was compiled or run on Windows in the build workspace.

## 4. Packet analysis in both versions
- Android: Packets > Import capture. Choose synthetic-tcp.pcap, synthetic-tcp.pcapng, synthetic-hci.log, an authorized lab capture, or a SignalHunt packet JSON report. The file selector grants access to only that file.
- Windows: Packets > Import PCAP / PCAPNG / HCI. The same sample files and JSON reports work.
- Verify synthetic TCP shows 192.0.2.10:12345 to 198.51.100.20:443, TCP SYN, 54 bytes (aliases appear with redaction enabled).
- Filter by protocol or displayed identifier. See protocol counts, address/port/direction (HCI), bytes, TCP header flags. Export JSON or CSV. Transfer exported JSON manually to the other app and import it; no background sync, server or account.
- Decoders support classic PCAP, PCAPNG enhanced/simple packet blocks, Ethernet/VLAN, raw IP, Linux cooked frames, loopback, IPv4/IPv6 and a bounded HCI snoop summary. Other link types appear as Other. No application-layer payloads are displayed. Import caps: 20,000 packets and 16 MB per block. JSON caps at 8 MB. UI shows most recent 2,000. No TLS decryption or credential extraction.
- For Android's own Bluetooth HCI, use your device's developer options / bug report export (availability varies), then import the HCI snoop log obtained through authorized system debugging. SignalHunt cannot directly access protected system logs.

## 5. Live Windows packet capture
1. Packets > Refresh interfaces.
2. Select the adapter on your own PC (e.g., Wi-Fi or Ethernet) AND an IP currently assigned to your device.
3. Set duration 1–300 seconds. Press Start live capture, confirm authorized scope.
4. Generate normal test traffic from your own PC. The table updates as headers arrive.
5. Stop or wait for time/20,000 packet cap. Export CSV or JSON if needed.
The Npcap filter is restricted to the selected local host, promiscuous and monitor modes are not enabled, and the app rechecks source/destination. The capture process uses a 96-byte snapshot streamed to the decoder without persisting raw captures; a short header may include some unused payload bytes. Only metadata is retained. It does not intercept other users' traffic or write a PCAP from live capture.
If no packets appear: verify the adapter/IP correspond, generate traffic on that adapter, and confirm Npcap access. Loopback and virtual adapters may have different link types.
**Android live IP capture is not implemented.** A reliable live VPN implementation requires OS user consent, a audited TCP/UDP forwarding engine and compatibility testing; merely starting a VPN to read packets without forwarding would disrupt connectivity. Android imports PCAP/PCAPNG/HCI and packet JSON, not an invisible handset packet tap.

## 6. Bluetooth / Hunter / Wi-Fi
Android: tap a device to lock Hunter, hold a row for packet inspector. Devices must advertise BLE or respond to Classic inquiry. RSSI is approximate. The inspector decodes AD types, flags, appearance, solicitation and vendor/service bytes, PHY, connectability and timing when exposed. GATT and battery reads require a paired compatible BLE device, explicit ownership authorization and redaction off. Discovery stops before a GATT connection; press Start again afterward.
Windows: optional Bleak BLE discovery, target lock, estimated distance and tone; select a row > Inspect. GATT inventory requires redaction off, stopped discovery and authorization. Windows supports BLE via WinRT/Bleak, not the same Classic inquiry engine or Android's calibrated Hunter graph.
Wi-Fi: Android Network > Wi-Fi survey shows OS-cached APs, BSSID, frequency, RSSI and security capabilities; request refresh if stale (Android may throttle). Network > Discover services resolves mDNS/DNS-SD on active Wi-Fi. Windows Network > Refresh local inventory reads your local IP, DNS, default routes and existing OS neighbor cache; Wi-Fi survey displays OS-reported networks. Neighbor cache and DNS-SD are not exhaustive host lists, and advertised service ports are not verified open. There is no network exploit, port sweep or traffic redirection.

## 7. Privacy and security
Redaction is ON by default: session aliases in packet view/reports and network identifiers; Windows also masks Bluetooth labels and suppresses raw vendor data in redacted exports. Android deliberately keeps Bluetooth names visible in the live finder and inspector so you can identify the missing device, but redacts reports and packet/network identifiers. Raw Bluetooth packet fields and search spots are omitted from redacted Android reports. Aliases reset on app restart, are not encryption, and timestamps/ports/signal can still be identifying. Review exports before sharing. Existing unredacted snapshots require switching redaction off to view or re-export.
**Redaction does not hide your device from networks or Bluetooth peers.** Your OS, access point, DNS resolver and devices may see addresses or activity. SignalHunt has no backend, analytics, telemetry, automatic uploads, MAC spoofing, stealth mode, credential capture or traffic manipulation. DNS queries and discovery use standard OS APIs only when requested. Device connection is explicit. The Android INTERNET permission enables local discovery and requested DNS; it is not a promise of device anonymity.

## 8. Build validation and limitations
Pure Python decoders compiled and tests for PCAP, PCAPNG, HCI, TCP/VLAN and malformed files passed. Java syntax parsed; proximity, hash and packet reader tests ran with JDK compiler. GitHub flat layout reconstruction is tested locally. Android SDK, Windows adapter/Npcap/Bleak and actual Bluetooth hardware are unavailable in the workspace; APK build/Windows runtime/UI and hardware testing remain unverified. No claim of identical platform capabilities is made. Android and Windows are separate native OS implementations with a shared visual style and report format.
Reference docs: Wireshark dumpcap manual https://www.wireshark.org/docs/man-pages/dumpcap.html ; Android Wi-Fi scanning https://developer.android.com/develop/connectivity/wifi/wifi-scan ; Android BLE record https://developer.android.com/reference/android/bluetooth/le/ScanRecord ; Android HCI logs https://source.android.com/docs/core/connect/bluetooth/verifying_debugging ; Android VPN API https://developer.android.com/reference/android/net/VpnService .
