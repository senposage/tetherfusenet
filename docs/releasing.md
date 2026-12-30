# Release builds

The phone package is `io.github.senposage.wireguardtether`. The companion package is
`io.github.senposage.wireguardtether.companion`. The v1 candidate starts at version code 1
and version name 1.0.0 for both. For an in-place update, keep each package ID, sign with the
same release key, and increase its version code.

## Build and sign

With the project's JDK, Android SDK Build Tools 35.0.0 or newer, Android NDK, Go, and
PowerShell 7 available, run from the repo root.

```powershell
./tools/build-release.ps1
```

The script builds both release variants with Gradle, aligns them, signs them, and verifies
their signatures, package IDs, and non-debuggable manifests. It writes the phone APK,
companion APK, and `SHA256SUMS.txt` into `build/release/`.

The local signing setup uses `%LOCALAPPDATA%\WireGuardTether\signing\release.p12` and a
Windows account-protected password file in the same directory. Back up the keystore and
its password securely in separate locations. The Windows-protected password file depends
on the Windows account and machine that created it. For another machine or CI, supply
`WGT_RELEASE_KEYSTORE` and inject `WGT_RELEASE_STORE_PASSWORD` from a secret store.
The default key alias is `wire-guard-tether`. Keep signing material out of Git and release
assets.

## v1 verification

- Confirm the signing certificate and the checksums before distributing the APKs.
- On the new package IDs, pair and reconnect a companion, check both diagnostics dialogs,
  and connect using an exported standard WireGuard profile. On Android 14 or later, verify
  Bluetooth-triggered start and stop. Include a fresh Android 14 install to exercise the
  Nearby devices prompt, background reconnect, and first unlock after reboot.
- Attach both APKs and `SHA256SUMS.txt` to the release after the candidate is accepted.
  Both APKs include `assets/oss/LICENSE` and `assets/oss/NOTICE`, alongside the notices
  for the WireGuard and pairing dependencies.

The signed 1.0.0 candidate passed 103 Android/JVM unit tests and the Go gateway tests. Phone
and Companion lint passed with zero errors. Both APKs passed package ID, signature, checksum
and 16 KiB alignment checks. APK inspection confirmed the bundled license and attribution,
the matching JNI symbols across all four supported ABIs, and removal of upstream publisher
links. On the Android 14 test tablet, both Nearby devices permissions were granted, the
Bluetooth trigger survived updating the APK, and a background connection started sharing.
Sharing stopped after the disconnect grace period. The tester then confirmed that the
WireGuard tunnel starts and stops on Android 14 with the screen on, with the screen off,
and after a cold boot.

Both APKs use this release certificate SHA-256 fingerprint.

`fdec212edd6e5fdcc4c753e3df2ff57d267b22e67461491eeb98d6529a468387`

## Candidate changes

- Moved the phone, companion, and shared code to fork-owned application and source
  namespaces. Updated manifest components, launcher shortcuts, and the native JNI entry
  points together. Preview apps keep their data under their previous package IDs.
- Added copyable diagnostics to both apps. Reports use selected app and connection states
  and timestamps, with no keys, PINs, network addresses, or free-form error messages.
- Companion accepts IPv4 with an optional TCP pairing port from 1 to 65535 and remembers
  it for reconnects. Existing pairing records use port 51821. The WireGuard tunnel uses
  its separate UDP port.
- Kept the Apache 2.0 attribution for TetherFuseNet and retained the PYDroid and Cachify
  dependencies. The distributed apps include the upstream license and attribution.
- Added the [quick start](quick-start.md). The Bluetooth defaults and controls are described
  in the [performance notes](performance-issues.md).
- Backported Bluetooth automation to Android 14 and 15 using Android's protected ACL
  broadcasts. The phone uses the same single-owner and handoff controller. Add and Change
  request both Bluetooth and Wi-Fi sharing permissions before launching the device picker.
