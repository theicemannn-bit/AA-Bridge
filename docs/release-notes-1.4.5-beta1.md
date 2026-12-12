# AA Bridge 1.4.5-beta1

A rebuild on top of the upstream 1.3.0 release. Everything that changed the video path — stream
caps, pacing, `SurfaceView`, resolution modes — is **not** in this build. The picture path is 1.3.0's
own, unchanged.

Three things were added:

## 1. The car can reach us over a hotspot or a shared Wi-Fi network

Previously only Wi-Fi Direct worked. Now:

- **The phone's own hotspot.** AA Bridge opens the same ports the car uses (10920–10922) and accepts
  the car's connection on a private (LAN) address while the session runs.
- **A Wi-Fi network both are on.** Same ports, same rule. Only private addresses are accepted, so
  mobile data and the wider internet can never open them.
- It never listens while idle, and never starts a hotspot by itself — the ports exist only during a
  session you started.

If the car does not appear, the app finds it three ways: mDNS (`_EasyConn._tcp`), a bounded sweep of
the /24, then CarbitLink's own "connect back to me" hello — sent to the port the car advertises,
not a hardcoded one.

**Hotspot mode is still experimental.** Two head units were only ever observed over Wi-Fi Direct, so
whether a given CarbitLink unit dials the phone's own address after joining its hotspot is not
confirmed for every model. The log distinguishes the two: `car connected to tcp:` versus
`refused tcp:`.

## 2. The update check follows this fork

It looked for releases in `alimorgaan/AA-Bridge`, which publishes none of these builds. It is now a
build-time value (`UPDATE_OWNER`/`UPDATE_REPO`, default `harimayco/AA-Bridge`), overridable with
`-PupdateOwner=… -PupdateRepo=…`.

**The downloaded APK is verified before it reaches the installer.** GitHub publishes a SHA-256 for
every release asset; the finished file is hashed off the main thread and refused when it does not
match. Releases published without a digest still install — unverified is the old behaviour, not a
reason to block.

## 3. Bug fixes that are not about video

- The update check no longer offers a **downgrade**. Android refuses those with
  `INSTALL_FAILED_VERSION_DOWNGRADE`, which reads as a broken app.
- Ending a session no longer kills a **Car Preview** session it did not start.
- Dropped AA frames are no longer fed back into the decoder (they corrupted the picture instead of
  freezing it); it waits for the next keyframe.
- The two diagnostics fields that were always `0` now report real numbers.

## Notes

- **Install this one by hand.** Builds before it look for updates in the upstream repository, so they
  will not see 1.4.5 here. After this one, the app updates itself from this fork.
- Signed with the 1.4.0–1.4.2 key, so it installs over those without uninstalling.
- Audio is still on the phone by default. Pair over Bluetooth and set
  **Mic / speaker → Bluetooth if connected**.
- Pre-release: tagged and downloadable, never marked "latest".
