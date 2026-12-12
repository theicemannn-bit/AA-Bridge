# AA Bridge 1.4.5

A rebuild of AA Bridge on top of upstream 1.3.0. If you were on 1.4.0–1.4.2, this is a step back in
the video path — deliberately. The stream work from 1.4.x caused stutter and unresponsive taps on
some head units, so it is gone. The picture path in this release is 1.3.0's own, unchanged.

What was added is connection support and a working update check.

## The car can reach us over a hotspot or a shared Wi-Fi network

Previously only Wi-Fi Direct worked. Now:

- **The phone's own hotspot.** AA Bridge opens the same ports the car uses (10920–10922) and accepts
  the car's connection on a private (LAN) address while the session runs.
- **A Wi-Fi network both are on.** Same ports, same rule. Only private addresses are accepted, so
  mobile data and the wider internet can never open them.
- It never listens while idle, and never starts a hotspot by itself — those ports exist only during a
  session you started.

If the car does not appear, the app looks for it three ways: mDNS (`_EasyConn._tcp`), a bounded sweep
of the /24, then CarbitLink's own "connect back to me" hello — sent to the port the car advertises
rather than a hardcoded one.

**Hotspot mode is still experimental.** Two head units were only ever observed over Wi-Fi Direct, so
whether a given CarbitLink unit dials the phone's own address after joining its hotspot is not
confirmed for every model. The log tells the two apart: `car connected to tcp:` versus
`refused tcp:`.

## The update check follows this fork

It looked for releases in `alimorgaan/AA-Bridge`, which publishes none of these builds. It now
follows `harimayco/AA-Bridge` (a build-time value, overridable with `-PupdateOwner`/`-PupdateRepo`),
and the downloaded APK is checked against the SHA-256 GitHub publishes for it before the installer
runs.

It also no longer offers a **downgrade** — Android refuses those with
`INSTALL_FAILED_VERSION_DOWNGRADE`, which reads as a broken app.

## Install this one by hand

Builds up to 1.4.2 look for updates in the upstream repository, so they will not see 1.4.5 here.
Download it once from the link in the README. From this version on, the app updates itself from this
fork.

Signed with the same key as 1.4.0–1.4.2, so it installs over them without uninstalling.

## Notes

- Audio is still on the phone by default. Pair over Bluetooth and set
  **Mic / speaker → Bluetooth if connected** to hear it through the car.
- The two diagnostics fields that used to show a permanent `0` now report real numbers, and a
  session no longer stops a **Car Preview** session it did not start.
