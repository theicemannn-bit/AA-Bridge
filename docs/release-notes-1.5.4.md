# AA Bridge 1.5.4

Two faults from a device log.

## Dragging was mirrored after swapping sides

The drag maths measured from the Android Auto pane's width, which is only the divider's position
when Android Auto is on the left. After **Tukar sisi**, the pane sits on the right and the drag moved
the line to the mirror image of the finger — reported as "jumping" and as a result that did not
match the drag. It now measures from the divider's own edge and flips the fraction when the web pane
is first. The log also records `drag start …% webFirst=…` and `drag end …%`.

## Android Auto froze after a reconnect

Two causes, both visible in the log:

- The in-place reconnect started a new session **1.2 s** after stopping the old one. Gearhead holds a
  session for about two seconds after it goes away — the normal open path waits for exactly that
  reason — so the new probe raced the teardown and connected to nothing. It now waits 2.6 s.
- If a reconnect probe gave up, the old code showed the full-screen *not responding* page. In a split
  that dismisses the presentation and takes the web pane with it, which looks exactly like a hang.
  A split reconnect now retries quietly, up to four attempts, and only falls back to that page after
  every attempt has failed.

The window before a settled layout reconnects also grew from 0.9 s to 1.5 s, so nudging the divider
twice does not cost two black screens.

## Still open

Android Auto's frame rate drops sharply for the first seconds after a heavy page starts loading in
the web pane (29fps → 9fps in this log). That is Chromium and the AA decoder competing for the GPU,
not a reconnect. It recovers once the page settles; a real fix would mean giving the web pane less
work while it loads, which is not in this build.
