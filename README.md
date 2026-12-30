<!-- Modified for Wire Guard Tether. -->
# Wire Guard Tether

Share an Android phone’s internet connection over Wi-Fi Direct. Wire Guard Tether supports
WireGuard tunnels for TCP and UDP, HTTP and SOCKS proxy modes, and optional Bluetooth automation.
It is based on **TetherFuseNet by pyamsoft**.

## Download Wire Guard Tether 1.0.0

- [Phone APK](https://github.com/senposage/wire-guard-tether/releases/download/v1.0.0/wire-guard-tether-phone.apk) for the Android device sharing its connection.
- [Companion APK](https://github.com/senposage/wire-guard-tether/releases/download/v1.0.0/wire-guard-tether-companion.apk) for Android devices that will connect. A standard WireGuard client also works with an exported profile.
- [Release notes and checksums](https://github.com/senposage/wire-guard-tether/releases/tag/v1.0.0)

The v1 apps install alongside the previews. Pair again once or export a fresh WireGuard
profile. Follow the [quick start](docs/quick-start.md) to connect.

## WireGuard tethering

On the main **Status** screen, enable **WireGuard tethering** to share through WireGuard.
HTTP and SOCKS are disabled while WireGuard is selected. Your proxy settings are reused when
you turn WireGuard off.
The phone forwards TCP and UDP from the encrypted tunnel using its existing internet connection.
The WireGuard listener starts and stops with the sharing service.

### Companion setup

1. Install **Wire Guard Tether Companion** on the Android device. Join the phone’s sharing Wi-Fi and set
   its Wi-Fi proxy to **None**.
2. On the phone, select **Companion**, then **Pair device** while WireGuard tethering is running.
   Enter the eight-digit PIN in Companion, choose **Pair and connect**, and approve Android's VPN
   prompt. If automatic discovery fails, enter the phone IP address shown under **Companion**.
   Repeat with a fresh PIN for each additional device. Both apps exchange Android device names
   during pairing. The phone shows each companion by name and fills the lowest available
   display slot when you add a device.
3. In Companion, choose **Open Android VPN settings**, select **Wire Guard Tether Companion**, then turn
   on **Always-on VPN**. Leave **Block connections without VPN** off if the device should be able
   to use other Wi-Fi networks when the phone is away.
   You can also connect manually with Always-on VPN turned off.

Companion keeps its private key on the Android device. It discovers the paired phone on Wi-Fi each time
it connects, including when the Wi-Fi Direct address changes. If the device suspends its network
stack during sleep, Companion checks the connection and rebuilds the tunnel on wake. Android's
Always-on setting lets the system relaunch the service if it stops.
Paired companions can connect at the same time. Use **Remove** next to the selected companion on
the phone to revoke just that pairing. The first v1 install uses new package IDs and needs fresh
pairing. Subsequent updates under these package IDs preserve pairings.

### Manual WireGuard clients

Select **WireGuard client**, then **Export .conf profile** on the phone. You can export before you
start sharing. The endpoint defaults to the phone’s last Wi-Fi Direct address or `192.168.49.1`
and can be edited before export. Import the file in a
[WireGuard client](https://www.wireguard.com/install/) and join the phone’s sharing Wi-Fi with its proxy set to **None**. Delete the exported copy after importing because it contains the
client's private key. Update the endpoint in the client if the Wi-Fi Direct address changes.

## Bluetooth automation

On Android 14 and later, open **Settings** and add one or more paired devices under **Bluetooth automation**. A connection
from any selected device can start sharing. When the active Bluetooth device disconnects,
sharing stops and restarts if another selected device is still connected. The polling interval
is configurable. New setups use **System events only**, which reacts to Android Bluetooth
connect and disconnect events without a polling wake lock. Existing monitoring choices are
preserved. On Android 14 and 15, a one-time audio-profile check can recover an already
connected classic Bluetooth audio device at startup. Other devices may need to reconnect after
the phone's first unlock. On these versions, optional polling can also detect an established
classic audio connection. Live connect and disconnect events come from Android.

## Proxy sharing

With WireGuard tethering off, you can use the HTTP and SOCKS proxy modes.
The [proxy setup guide](HELP.md#proxy-setup)
explains how to configure a client. Some apps may ignore the system proxy or need UDP.

## Development

See the [contribution rules](CONTRIBUTING.md), [release guide](docs/releasing.md), and
[performance profile](docs/performance-profile.md).

Report issues and propose changes in the
[Wire Guard Tether repository](https://github.com/senposage/wire-guard-tether/issues).

APK builds require Go 1.26.3 or later on `PATH` and Android NDK `28.2.13676358`.
Build the phone with `:app:assembleFdroidDebug` and the companion with `:companion:assembleDebug`.
Run `go test ./...` from `wireguard/native` to exercise the userspace gateway with a WireGuard peer.

## License

Apache 2.0. See the [license](LICENSE) and [attribution notices](NOTICE).

```
Copyright 2026 pyamsoft

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

   http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
