# AA Bridge 1.5.0

Android Auto on the left, YouTube or TV Live ID on the right, and one control on the car's
screen. The Android Auto stream is untouched: same surface, same decoder, same encoder.

## Opening the split

A round dock sits on the car screen and can be dragged anywhere; it snaps to the nearer edge and
remembers where you left it. Tap it for the sheet, or use the **YouTube** / **TV Live ID** tiles in
Android Auto's app list. The tiles need *Developer mode → Unknown sources* in Android Auto; the
dock does not depend on that at all.

## Layout

- `70/30`, `50/50`, `30/70` and a full-pane web view, drawn as miniatures rather than numbers
- `⇄ Tukar sisi` — Android Auto left or right
- The divider still drags, and the ratio and side are remembered
- The dock minimises to a small tab instead of disappearing

While splitting, Android Auto is cropped to fill its pane (no letterbox bars). Outside a split,
your own Fit/Fill setting applies. AA's resolution is one of nine 16:9-family values, so a narrow
pane is filled by cropping rather than by matching the shape exactly.

## Reconnecting Android Auto

AA resolves its video size once per handshake, so a split resize reconnects the session. That now
happens **in place**: only the AA pane goes black for a second or two, the web pane keeps running,
and the page is not reloaded. It fires once, about a second after the layout stops changing —
never while dragging the divider.

## Typing

The keyboard appears when a text field takes focus and drops when it loses it. Keys are 18sp in
rows tall enough to hit reliably, and a setting chooses between a full-width keyboard and one
confined to the web pane.

## Ads

YouTube's Skip button is pressed as soon as it exists (Settings → Advanced → Web panel, on by
default). This is not an ad blocker: the ad still plays until YouTube offers the button.

## Sign-in

Settings → **Login YouTube** opens Google's sign-in form directly. The WebView session is shared
with the car pane, so signing in once on the phone is enough. Google sometimes refuses sign-in
from a WebView; if that happens, the account has to be paired through `youtube.com/tv`.

## Also in this release

- The donation page that used to appear on the car display before Android Auto is gone.
  The ask on the phone (never on a car-triggered launch) is unchanged.
- Fullscreen from inside YouTube now works and fills the web pane, not the whole screen.

## Installing

Same signing key as 1.4.x, so it installs over 1.4.5 without uninstalling. Builds up to 1.4.2 look
for updates in the upstream repository and need this one download by hand.
