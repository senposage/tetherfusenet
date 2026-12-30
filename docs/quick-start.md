# Wire Guard Tether quick start

Install **Wire Guard Tether** on the phone that will share its internet connection. Install
**Wire Guard Tether Companion** on each Android device that will use it, or use a standard
WireGuard client.

The v1 APKs have new Android package IDs. They install alongside the preview apps. Pair the
new apps once or export a fresh WireGuard profile, and stop sharing or disconnect the VPN in
the preview apps before testing v1.

## Connect a companion

1. On the phone, open **Status**, turn on **WireGuard tethering**, and tap **Start Hotspot**.
   Grant Android’s requested permissions. Use the Wi-Fi name and password shown on the phone
   to join from the other device. Set that Wi-Fi network's proxy to **None**.
2. On the phone, choose **Companion** and tap **Pair device**. On the other device, open
   Companion, enter the eight-digit PIN, and tap **Pair and connect**. If discovery fails,
   enter the phone IP shown under **Companion**. An address on its own uses pairing port
   51821. For a custom TCP pairing port, enter the address followed by the port, for example
   `192.168.49.1:51821`. Approve Android’s VPN prompt.
3. When Companion shows **WireGuard connected**, open a site on the connected device.
   Repeat with a fresh PIN for each additional companion. Each device can connect at the
   same time.

For automatic VPN recovery, go to **Open Android VPN settings** in Companion, open the app's
VPN settings, and enable **Always-on VPN**. Leave **Block connections without VPN** off if this
device needs to use other networks while away from the phone.

## Use a standard WireGuard client

On the phone, turn on **WireGuard tethering**, select **WireGuard client**, and tap
**Export .conf profile**. The profile can be exported before starting the hotspot. Import it
in your WireGuard client. The profile includes the client's private key, so keep it private
and delete the exported file after import. Start the phone’s hotspot, join its sharing Wi-Fi
with the proxy set to **None**, then activate the imported tunnel.

## Start sharing with Bluetooth

On Android 14 or newer, pair the Bluetooth devices in Android Settings first. Open
**Settings → Bluetooth automation → Add device** in Wire Guard Tether. The app requests
missing Nearby devices permissions for Bluetooth and Wi-Fi sharing, plus Local network
access on Android 17 or later. After you grant them, choose a paired device and confirm
Android's association prompt. Repeat to add more devices.

New setups use Android's connection events. After a reboot, unlock the phone once. On
Android 14 and 15, a device that connected before unlock may need to reconnect, unless
Android reports its existing classic Bluetooth audio connection. The optional polling
setting can also recover an already connected classic audio device on those releases.

## Copy diagnostics

On the phone, open **Settings → Diagnostics**. In Companion, tap **Diagnostics** on the
main screen. Review the report and tap **Copy diagnostics** to copy it for an issue report.
The reports include app and connection state and omit pairing and network credentials,
device names, and network addresses.
