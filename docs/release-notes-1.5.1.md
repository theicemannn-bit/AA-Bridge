# AA Bridge 1.5.1

A fix release for the split pane's ad skipper. Nothing else changed.

## YouTube ads are skipped again

The skipper was installed but never ran. Two separate faults, both found from a device log and
reproduced against the real mobile site:

- **It died on the first navigation.** YouTube's home page already contains the player element, and
  opening a video replaces it. The watcher stayed on the discarded element, so from the first video
  onwards it checked nothing at all. Detection now runs on a short timer, which cannot be outlived
  by the element it is watching.
- **The click was ignored.** `element.click()` from script fires, but YouTube checks
  `event.isTrusted` and keeps playing. Confirmed live: a script click changed nothing, a real input
  click skipped the ad immediately. The app now taps the button at its own coordinates through the
  WebView, which Chromium treats as genuine input.

Between the two, the button is found, tapped, and the ad ends.

## What still applies

- Settings → Advanced → Web panel → **Skip YouTube ads**, on by default.
- This is not an ad blocker: the ad plays until YouTube offers the Skip button, and an ad that
  cannot be skipped is untouched.
- `web-pane` in the log now reports `ad skipper installed`, `ad-probe: …` when the player's shape
  changes, and `ad: skip tapped at X,Y` — enough to diagnose any future change without guesswork.
