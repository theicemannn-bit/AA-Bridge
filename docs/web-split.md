# Web split: YouTube / TV beside Android Auto

A right-hand pane in the car presentation that shows a web page, with Android Auto on the left.
Nothing about the Android Auto stream changes: the AA `TextureView` is the same one, decoded the
same way, and the encoder is untouched. The pane is extra content inside the same
`VirtualDisplay`, so it reaches the car through the existing capture path.

## Coming and going

- **Opens on select.** Tapping the tile in Android Auto is a subscribe; the split is already on
  screen, no second tap on the single item.
- **A control row inside the pane** for every action: back, keyboard, `½`, `WEB+`, `⛶` full web,
  close. It is a normal child of the pane's layout, not an overlay. An overlay anchored to the
  presentation root never appeared on a real head unit; a control that is not on screen is worse
  than no control, so the row now lives in the same layout that already draws the page -- if the
  page is drawn, the row is drawn. It costs a strip of height and that is the right trade.
- **A phone-side shortcut** (Settings -> Open YouTube on the car screen) requests the same pane
  through `WebLauncherBus`. It exists because a tile that vanishes from Android Auto's list
  otherwise leaves no way in at all.
- **The divider still drags**, and is still the only continuous control. The bar covers the cases
  where dragging is awkward on a bumpy road.

## How it appears in Android Auto's app list

Two independent facts, both required:

1. `res/xml/automotive_app_desc.xml` declares `<uses name="media"/>`, which is what makes Android
   Auto consider the package at all.
2. Android Auto lists **one tile per `MediaBrowserService`, labelled and iconed by that service's
   own `android:label` / `android:icon`** -- not by the app's. `YoutubeMediaService` and
   `TvMediaService` are therefore two tiles from one APK, each with its own mark.

Each service plays nothing. Its item calls `WebLauncherBus.request(target)`, which reaches the live
presentation in this same process. A `MediaSession` is attached only because Android Auto drives
media apps through transport controls -- without it the tile is listed but does nothing.

Requires **Developer mode -> Unknown sources** in Android Auto, since the package is not
Play-approved.

## Why the split is a hand-written `ViewGroup`

`SplitLayout` measures and lays out its three children itself. A weighted `LinearLayout` would
re-measure both panes -- including the AA `TextureView` -- on every divider move event. One float
plus one layout pass is the whole cost here; the drag is capped at ~33 Hz for the same reason.

Switching the pane on does **not** rebuild the presentation. Dismissing it would destroy the AA
surface and restart the decoder: a black flash and a lost GOP for what is only a layout change.

`fraction` runs 0..1. At 0 the web fills the screen and the AA pane is parked at zero width rather
than hidden, so its surface and decoder stay alive and coming back is instant.

## Keyboard

An input method is never shown on the virtual display the car is looking at, so the keyboard is
ours (`CarKeyboard`). It appears when a page element takes focus and disappears when it loses it,
which is signalled by a single injected document-level listener.

**Where it sits is a setting.** *Full-width keyboard* (Settings -> Advanced -> Web panel, on by
default) spans the whole car screen across both panes. Turned off, it stays inside the web pane so
Android Auto remains readable while typing. Either way it stops above the control row instead of
covering it. The presentation owns the view and places it; the pane only forwards keys into the
focused page element.

That listener needs one bridge: `AaBridgeHud.editable(boolean)` -- two void methods, no data in,
no return value. It is the only `addJavascriptInterface` in the app. The worst a hostile page can
do with it is raise our keyboard. The alternative is polling focus every few hundred milliseconds,
which is exactly the timer this project does not want running on a phone already decoding AA.

Keys are delivered as real key events to the focused page element, never as script injected into
the site, so nothing here depends on YouTube's markup.

## Ads

`web_skip_ads` (Settings -> Advanced -> Web panel, on by default) injects a skipper that clicks
YouTube's own Skip button the moment it exists.

Verified against the real mobile site (same user agent the pane uses) in a browser: the player root
is `div#movie_player.html5-video-player`, the video is `video.html5-main-video`, and the skip button
is `.ytp-ad-skip-button`. Injecting the skipper there and adding a synthetic skip button made it
click, so the mechanics (observer, detection, click) are sound.

What could not be verified that way: the ad itself. The browser profile had nothing scheduled
(`ytInitialPlayerResponse.adPlacements` was null), and the mobile player exposes no `getAdState()`
API, so `.ad-showing` is the only marker available. A build that logs the player's class chain
(`ad-probe`) and prints `ad skipper installed` on injection is how the real ad state is captured
from a head unit rather than guessed at.

## Performance rules this follows

- No `WebView` exists while the pane is closed. Created on open, `destroy()`ed on close; a WebView
  keeps a renderer process alive whether or not it draws.
- No auto-play: `mediaPlaybackRequiresUserGesture` is on. The phone is already decoding AA; a video
  that starts by itself is the difference between "works" and "the car stutters".
- No polling of any kind.
- No file access, no mixed content, no downloads, non-http schemes blocked.
- `car-web` log line prints `PerfStats.summary()` 15 s after the pane opens, so a capture shows AA's
  frame rate with the pane actually running rather than an assumption that it is fine.

## Account / sign-in

The WebView cookie jar is per app data directory, not per instance, so `WebLoginActivity` (Settings
-> Login YouTube) signs in the same session the car pane uses. No token is copied anywhere.

It opens Google's sign-in URL for YouTube directly, with `continue` pointing back at
`m.youtube.com`, so there is no account menu to hunt for and an already-signed-in account is
redirected instead of asked twice.

`UNKNOWN`: Google sometimes refuses sign-in from a WebView ("this browser or app may not be
secure"). `WebProfile` presents a Chrome user agent to get past the cheap check, but that is not a
guarantee. If sign-in is still blocked, the account has to be paired through `youtube.com/tv`.
