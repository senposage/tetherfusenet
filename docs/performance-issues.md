# Performance and connectivity issues

## TrebleDroid Wi-Fi warning persists while the VPN passes traffic

**Status** Open. No behavior change planned during this profile.

On TrebleDroid with GApps, Android 14, join the Pixel’s Wire Guard Tether sharing network and connect the companion VPN. The user reports that internet traffic works through the tunnel while the exclamation mark beside Android’s Wi-Fi icon persists.

Expected behavior is for usable shared internet and the reported connection state to be clear to the user. The Wi-Fi link and the VPN can be observed separately in Android’s connectivity diagnostics. DNS or an internet-validation probe may fail before the tunnel is ready. After connection, an HTTPS check using a hostname returned HTTP 204 and the companion subsequently transferred 50 MB over HTTPS. DNS and internet access worked in that established state. The cause of the persistent warning and whether Android ever revalidates the Wi-Fi link remain open.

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
