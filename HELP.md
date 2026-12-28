# Wire Guard Tether help

The phone shares its internet connection through a Wi-Fi Direct network. Join the Wi-Fi
network shown on the phone, then configure the connecting device for the sharing mode
you selected.

## Proxy setup

1. On the phone, leave **WireGuard tethering** off. Enable the proxy you want and start sharing.
2. On the connecting device, join the Wi-Fi network using the name and password shown in the app.
3. For HTTP proxy mode, edit the Wi-Fi network or the device’s proxy settings. Select a manual
   proxy and enter the proxy address and port shown on the phone. For SOCKS mode, enter the
   address and SOCKS port in a client that supports SOCKS.
4. Clear those proxy settings if you switch to WireGuard tethering.

## App compatibility

Some apps ignore the system proxy, and HTTP proxy mode cannot carry arbitrary UDP traffic.
For apps that require UDP, try [WireGuard tethering](README.md#wireguard-tethering).
Some games and services may still require a particular NAT type or incoming connections.

## Slow connections

Check the phone’s internet connection first. Bring the devices closer together and reconnect.
If the app offers a Wi-Fi band setting and both devices support 5 GHz, try it at short range.
Try 2.4 GHz if the devices are farther apart or the connecting device cannot see the network.

For help with a specific device or app, [open an issue](https://github.com/senposage/wire-guard-tether/issues).

## Attribution

Wire Guard Tether is based on TetherFuseNet by pyamsoft and uses the PYDroid Android library by pyamsoft. See the [project license](LICENSE) and the open-source licenses in the app.
