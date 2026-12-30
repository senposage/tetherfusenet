# End-to-end performance profile

## Setup

The Pixel 7 on Android 17 hosted the WireGuard gateway. TrebleDroid with GApps on Android 14 ran the companion. The data path was TrebleDroid → Wi-Fi Direct → Pixel WireGuard gateway → destination. USB carried the debugging transport during the active runs. The Fire tablet was outside the test.

Perfetto collected scheduler traces over approximately one minute per phase. CPU time is time scheduled for the app process and its threads. The percentage expresses one CPU core averaged across the full trace, including the lead-in and tail. It excludes CPU time charged to Android services, Wi-Fi firmware, the cellular modem, and the traffic generators. The retained traces report no data-loss counters.

## On-device results

| Scenario | Device | Trace | App CPU | One core |
|---|---|---:|---:|---:|
| Screen off, sharing stopped, polling inactive | Pixel 7 | 74.9 s | 7.6 ms | 0.01% |
| Screen off, waiting for the sharing Wi-Fi | TrebleDroid | 77.6 s | 182 ms | 0.24% |
| Screen off, tunnel connected and idle | Pixel 7 | 74.9 s | 887 ms | 1.18% |
| Screen off, tunnel connected and idle | TrebleDroid | 65.0 s | 122 ms | 0.19% |
| HTTPS downloads through WireGuard | Pixel 7 | 64.9 s | 21.35 s | 32.9% |
| HTTPS downloads through WireGuard | TrebleDroid | 65.0 s | 15.18 s | 23.4% |
| UDP echo through WireGuard | Pixel 7 | 55.9 s | 7.10 s | 12.7% |
| UDP echo through WireGuard | TrebleDroid | 56.0 s | 3.03 s | 5.4% |

TrebleDroid downloaded 50 MB over HTTPS in 49.5 seconds, about 8.1 Mbit/s, with a client cap of 1 MiB/s. The controlled UDP run sent 1,689 requests of 1,200 bytes each in 42 seconds. The phone-side server echoed all 1,689. The client matched 1,683 before its timeout and observed six late datagrams. The echo server was on the Pixel, so this run exercises the tunnel and forwarding path without measuring internet UDP throughput.

The Pixel initially had a saved 10-second interval and a denied Nearby devices permission. The poller was absent, so its initial baseline is an event-driven idle sample. Both devices were USB-powered during the active runs. The companion waiting sample was recorded over wireless ADB with the device unplugged. These runs cannot establish a battery-drain rate.

## Screen-off idle power comparison

After Nearby devices was granted on the Pixel, two 60-second captures compared the idle event path with 10-second polling. Sharing stayed off, the screen was dozing, and USB remained connected in both runs. Updating the test APK between runs restored the saved polling interval. Android showed a partial polling wake lock at both ends of the polling trace and none at either end of the event-path trace.

| Pixel hardware rail | Event path, no poller | 10-second polling |
|---|---:|---:|
| Sum of the three CPU cluster rails | 29.0 mW | 46.0 mW |
| Wi-Fi and Bluetooth rail | 43.8 mW | 46.0 mW |
| System fabric rail | 12.3 mW | 12.9 mW |

The CPU rails drew about 17 mW less in the event-path sample, a 37% difference across those rails. Each figure is the energy counter’s change over a 59.8-second sample span divided by elapsed time. This was one sequential pair of short measurements, with the APK restart between them. Rail readings describe specific hardware while charging and do not establish whole-device battery savings. [Perfetto power counters](https://perfetto.dev/docs/data-sources/battery-counters)

## Bluetooth automation changes

- Settings offer **System events only**. It uses Companion Device connect and disconnect callbacks without starting the 10-second loop or acquiring its partial wake lock. The existing polling interval and device selections are saved separately.
- Startup restores observations in event-only mode. Switching modes restores Android observations before committing the choice and stopping polling. A failed registration leaves the previous setting in place.
- Polling checks Nearby devices permission before acquiring a wake lock. **Allow Bluetooth polling** requests the specific Bluetooth permission when it is missing. Losing access to the polling APIs leaves the registered system events available. An association with no readable address is skipped for snapshots without being treated as removed.
- This profile used Android 16's companion-device events. The v1 candidate also supports Bluetooth link broadcasts on Android 14 and 15. Traditional Chinese translations cover Bluetooth automation and the WireGuard setup screens.

On the final debug build, an Android-simulated Bluetooth connect started the Bluetooth-owned sharing service with the screen off. The simulated disconnect stopped it in about 2.3 seconds, including the existing two-second grace period. The Pixel’s Nearby devices permission was denied during that run and there was no active polling wake lock. This verifies the Android callback path on this Pixel. A physical accessory reconnect and cold-boot test remain separate checks. [Android Companion Device presence events](https://developer.android.com/reference/android/companion/DevicePresenceEvent.html)

Both APKs built successfully. The app, companion, service, status, and WireGuard unit-test tasks passed. Android lint reported zero errors and seven warnings for the phone app. Unit coverage exercises startup routing, selection persistence, registration failure, polling permission, the older-Android resource gate, and system-event start and stop.

## Follow-up after field testing

- New Bluetooth setups now default to **System events only**. Existing setups with a saved polling interval or device selection keep polling unless they explicitly selected system events. The chosen mode is saved when the selection is first changed, so adding a device cannot silently switch the default. DataStore tests cover a new selection, upgrades, and preserving a saved interval and mode.
- Settings show the current monitoring mode as a full-width filled button with a down arrow. Device management and battery settings use outlined buttons. The permission action uses a filled button. The Change and Remove buttons can wrap on narrow screens. The monitoring button retains its enabled and disabled accessibility states and opens the existing chooser.

## Gateway profile and Rust decision

A separate Windows gateway harness ran real WireGuard peers against the Go gateway. The existing IPv4, IPv6, UDP recovery, peer revocation, and restart tests passed. Controlled 16-second round-trip echo runs reached about 103 Mbit/s of TCP or 57 Mbit/s of UDP in each direction. Those results reflect two software peers and the local echo server on one PC.

The Windows CPU samples were dominated by runtime and socket calls. The UDP allocation samples pointed to gVisor packet buffers and timers. Keep the Android event and wake-lock work ahead of a Rust port for standby power. For active traffic, collect Android native stacks and compare packet-buffer reuse or batching at the current gateway boundary before choosing a replacement implementation.

The original trace captures, profile summaries, and logs are under the ignored `build/reports/end-to-end-profile` directory. See [open performance and connectivity issues](performance-issues.md).
