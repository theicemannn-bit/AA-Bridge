# AA Bridge 1.5.9

Two reports from the head unit, both real defects. Neither was the phone.

## Back and forward came out as junk characters

Those two buttons were **typed glyphs** (`←`, `→`). A typed arrow only draws if the device's font
stack happens to include it, and a vendor font layered over Roboto can drop it or replace it with
something unrecognisable — which is exactly what happened here.

Every icon in the bar is now **drawn as a path** instead of typed: back, forward, reload, home,
fullscreen, close, hide, and the chevron on the restore pill. No font is involved, so the shapes are
identical on every head unit and at every density.

## Entering full screen from a split broke Android Auto

The log shows it plainly:

```
09:09:35  bar layout: width=1024        <- the web page took the whole panel
09:09:36  split settled 1x592 -> 720x1280 -- reconnecting AA (#8)
09:09:54  aa-session failed: EOFException
09:09:56  --- reconnecting (auto-reconnect, session was live before)   <- and again, and again
```

"Full screen" drove the split to zero, which left Android Auto a pane **one pixel wide**. The app
then renegotiated the AA session for that sliver: the phone was told to lay its UI out for a
1-pixel display, the margins went nonsense, and the session died — after which every auto-reconnect
failed the same way, so AA stayed dead even after the pane came back.

Now a pane narrower than **96dp** is reported as *hidden* rather than as a size. Nothing is
renegotiated while it is hidden; the running session is left alone, and returning from full screen
restores the pane at exactly the shape AA already has, so it needs **no reconnect at all**.

## Crash hardening in the same area

The reported force closes left no Java stack in the log, so they are most likely native (two video
decoders plus an encoder on one MediaTek phone). What could be fixed was:

- the initial open path now creates the AA decoder on the **first frame** as well, so a codec that
  is still releasing the surface can no longer take `configure()` — and the app — down;
- a second HTML5 full-screen request without a matching hide now hides the first one properly
  instead of being dropped, which used to leave the WebView stuck in full screen;
- closing the pane while a video is full screen no longer throws inside the platform;
- the full-screen view is detached from any previous parent before it is re-attached.

If it still force closes, the log will say where: send the last session file.
