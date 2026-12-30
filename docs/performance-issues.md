# Performance and connectivity issues

## TrebleDroid Wi-Fi warning persists while the VPN passes traffic

**Status** Diagnosed on TrebleDroid with GApps, Android 14. The Wi-Fi badge remains visible.

Join the phone’s sharing Wi-Fi and wait for the companion to show **WireGuard connected**. The tablet can show an exclamation mark beside Wi-Fi even though apps can reach the internet.

A live ADB capture while the warning was visible showed two network records.

| Tablet network | Android validation | Observed reachability |
|---|---|---|
| Sharing Wi-Fi on `wlan0` | Unvalidated | NetworkMonitor repeatedly timed out resolving its public validation hosts through the DHCP-provided DNS server. HTTP and HTTPS probes then failed with `UnknownHostException`. |
| Companion tunnel on `tun0` | Validated | An HTTPS probe to the same public validation hostname returned HTTP 204. DNS lookup took 0.308 seconds. |

Both validation states were present before and after the successful probe and in a later capture on the same connection. In the tablet's local time, the Wi-Fi network appeared at 23:48:34.113 and the VPN at 23:48:34.971. Android recorded VPN validation at about 23:48:35.259. The Wi-Fi DNS checks still failed at 23:48:35.714, 23:48:37.774, 23:48:41.862, and 23:48:50.153. The Wi-Fi validation probe uses the DNS configuration of the network it is checking. On this join the Wi-Fi DNS server was the phone's local Wi-Fi address, while the VPN had separate resolvers. [Android NetworkMonitor DNS probes](https://android.googlesource.com/platform/packages/modules/NetworkStack/+/refs/heads/master/src/com/android/server/connectivity/NetworkMonitor.java)

Previous logs showed the sharing Wi-Fi failing retries and the tablet’s regular Wi-Fi returning HTTP 204 and validating normally. The warning describes the underlying Wi-Fi link on this tablet, where the app creates a local Wi-Fi Direct network. Public internet access for companion traffic is provided through the VPN. [Android network validation](https://developer.android.com/reference/android/net/NetworkCapabilities#NET_CAPABILITY_VALIDATED)

To reproduce the trace, leave the companion connected and compare the `wlan0` and `tun0` records in `adb shell dumpsys connectivity`. Inspect the underlying Wi-Fi's validation log in `adb shell dumpsys network_stack`, then run an HTTPS probe from the tablet while both network records are present. The local capture is under `build/reports/trebledroid-wifi-warning`.

## DNS routing check on the established companion tunnel

**Status** Both VPN DNS paths passed on the tested connection.

After waking and reconnecting TrebleDroid, the active tunnel advertised IPv4 DNS at `1.1.1.1` and IPv6 DNS at `2606:4700:4700::1111`. Direct UDP queries explicitly bound to the WireGuard network returned both A and AAAA answers from each server, with reply times between 217 and 358 ms. Android’s normal resolver also returned both address families, and three hostname-based HTTPS checks succeeded.

A control UDP query bound to the underlying Wi-Fi and sent to its DHCP DNS server at `192.168.49.1` received DNS `REFUSED` (response code 5). That result describes the Wi-Fi-only path. The preceding NetworkMonitor capture showed timeouts on that path. The direct probes did not change any network settings.

The observer first saw the tablet with the tunnel interface already present. These samples verify steady-state DNS after reconnect and do not measure how long DNS is unavailable while the VPN starts. The local probe results are in `build/reports/trebledroid-wifi-warning/dns-routing-probes.json`.

## Bluetooth settings actions looked like labels

**Status** Fixed in the phone settings.

The monitoring choice and device actions previously appeared as unboxed text. The monitoring choice now has a filled surface and an arrow. Device management and battery actions have outlines, and the Bluetooth polling permission action has a filled surface.

## Polling permission was denied despite a saved interval

**Status** Fallback handling corrected and both idle conditions measured after the user granted Nearby devices.

The Pixel retained a selected device and a 10-second interval, but Android reported `BLUETOOTH_CONNECT` denied and the UID app-op set to ignore. The polling service briefly started and previously acquired and released its wake lock. The system-delivered connect and disconnect events still controlled sharing.

The app now checks the permission before acquiring the polling wake lock and keeps system-event observation available when polling cannot run. A later APK update with Nearby devices granted restored the scheduled polling service and its wake lock. The separate case of revoking the permission during an active sharing session remains open for a physical-device regression test.

## Native Android hot-path attribution

**Status** Open.

Perfetto measured the app CPU cost of real Android TCP and UDP traffic, but the symbol-level traces in this profile are from the Windows Go harness. Collect native Android stack samples during the same traffic runs before choosing a forwarder or buffer implementation to rewrite.

## Local LAN benchmark target timed out

**Status** Logged as a test routing limitation.

The companion reached a public HTTPS endpoint but had no response from the PC’s private LAN HTTP endpoint in the same session. The gateway’s upstream network selection may affect visibility of that address. The verified UDP run therefore used a controlled endpoint on the phone itself. Confirm the configured preferred upstream and routing before treating LAN reachability as a product regression.

## Remaining Android lint warnings

**Status** Logged. The phone's lint gate passes with zero errors and seven warnings.

The warnings cover the intentional wake lock in polling mode, two strings lint flags as plural candidates, the dependency attribution resource overlay, the launcher icon resource configuration and its monochrome layer, and an available build-plugin update. System-events-only mode does not acquire the polling wake lock.

## Manual companion pairing address truncated the port

**Status** Fixed in the v1 candidate.

With valid Wi-Fi and an eight-digit PIN, entering an IPv4 address followed by a port in the
optional Companion address field truncated the entry after 15 characters. The parser also
accepted IPv4 alone. The field now preserves the input, validates explicit TCP pairing
ports from 1 to 65535, and remembers the accepted port for reconnects. An IP alone and
earlier pairing records use TCP port 51821.

## Manual companion pairing used an Android 13 API

**Status** Fixed in the v1 candidate.

Companion lint reported a call to the Android 13 `IpPrefix` constructor inside the manual
IPv4 address lookup. On Android 8 through 12L the method was outside the supported API
surface. Companion now compares IPv4 prefix bits directly. Unit tests cover same-subnet and
different-subnet addresses, byte and bit boundaries, and exclusion of IPv6 links.

## Companion Android lint warnings

**Status** Logged. `:companion:lintDebug` reports zero errors and five warnings.

The warnings cover the action check on the non-exported boot receiver, Android backup rules,
two adaptive icon resource issues, and a dependency declaration outside the version catalog.

## Phone release R8 service metadata warning

**Status** Logged in the v1 candidate build.

`:app:minifyFdroidReleaseWithR8` reports an unresolved service class in the
`reactor.blockhound.integration.BlockHoundIntegration` service descriptor in merged Java
resources. Phone startup on the signed candidate is part of the device smoke test.

## Bluetooth automation was disabled on Android 14 and 15

**Status** Backport implemented in the v1 candidate.

On an Android 14 or 15 host, the previous candidate omitted Bluetooth automation from
Settings and registered only the Android 16 companion-presence path. Android 14 and 15
now act on protected Bluetooth ACL connection events for selected device associations.
The tests cover connect, disconnect, dual transports, handoff, and a stale startup snapshot.
The first-unlock snapshot can detect already-connected classic Bluetooth audio devices.
The Android 14 and 15 APIs used here cannot snapshot every pre-existing Bluetooth link. A
live reconnection provides the normal trigger. [Android broadcast exceptions](https://developer.android.com/develop/background-work/background-tasks/broadcasts/broadcast-exceptions)

## Automation setup could save a device without Wi-Fi sharing permission

**Status** Fixed in the v1 candidate.

On a fresh host install, go straight to **Settings → Bluetooth automation → Add device**.
Previously, granting Bluetooth access could let the user select a device while the Wi-Fi
sharing permission was still missing. Add and Change now request the missing Bluetooth
and sharing permissions together and continue after approval. The setup test covers a
partial grant, the retry, and automatic continuation.

The existing manual hotspot permission flow requests sharing permissions from the hotspot
blocker and retries the start after approval. The audit moved its Android permission
launcher to the UI thread. Companion requests local-network access on Android 17 before
pairing or connecting, and Android VPN consent before starting a new VPN. Always-on VPN
and notification permission are optional. [Android local-network permission](https://developer.android.com/privacy-and-security/local-network-permission)

## Bluetooth tethering link dropped during the Android 14 test

**Status** Reproduced with Wire Guard Tether force-stopped on the Android 14 test tablet.

Connect the tablet to a bonded Android phone with Bluetooth tethering enabled. In both
runs, Android's PAN profile briefly reached the connected state and immediately closed.
The underlying Bluetooth link disconnected about four seconds later. With Wire Guard
Tether running in the background, the system granted its foreground sharing start under
the companion-device exemption. Wi-Fi Direct created a group, and the app took down
the group about two seconds after the Bluetooth link disconnected. The control run
reproduced the short Bluetooth link while the app was force-stopped.

The fresh install held both Bluetooth and Wi-Fi Nearby devices permissions, and the
selected association was retained across an APK update. The tester subsequently confirmed
that the Android 14 tunnel started and stopped with the screen on, with the screen off,
and after a cold boot.
