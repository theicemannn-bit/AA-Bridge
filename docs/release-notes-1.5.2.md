# AA Bridge 1.5.2

Fixes and small hardening for the split pane. Still 1.5.x: no new screens, nothing to relearn.

## Fixed

- **A portrait Android Auto session no longer survives a reconnect.** With the split open,
  unplugging the cable and plugging it back in brought Android Auto back as a portrait picture
  centred on a landscape panel: the pane size from the old session was still being used at
  handshake. A session now always starts full-panel, and a size that is essentially the panel's own
  shape is ignored.
- **Closing and reopening the split no longer reconnects twice.** The "closed" report is held for a
  few seconds, so a quick close-and-reopen skips both reconnects instead of paying two black
  screens.
- **Fullscreen is released properly when the pane closes.** The page is told it left full screen,
  so YouTube no longer comes back thinking it is still there.
- **The dock is repositioned when the panel size changes**, instead of staying at coordinates that
  may no longer be on screen.

## Changed

- **Android Auto layout in split** (Settings → Advanced → Web panel): *Auto* (default) matches
  Android Auto's shape to the panel it is given; *Always landscape* keeps the usual wide layout and
  accepts black bars in a narrow panel. In Auto, the portrait/landscape choice now has a dead band
  around the crossover ratio, so parking the divider on that point cannot flip the layout back and
  forth.

## Hardening

- A skip tap is only synthesised for `youtube.com`. Any page the pane loads can call the same
  interface, and honouring it elsewhere would let that page click its own UI.
- The media service only opens the split when the caller is Android Auto. Another app on the phone
  can bind the service; it can no longer put something on the car's screen.
- The ad probe is sampled when an ad is on screen or every two seconds, instead of walking the DOM
  four times a second.

## Unproven

- The page now starts loading after the pane's first layout pass. This is meant to stop a heavy page
  load from starving the Android Auto decoder during the first seconds; it has not been measured
  yet.
