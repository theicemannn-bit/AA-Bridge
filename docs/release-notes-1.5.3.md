# AA Bridge 1.5.3

Follow-up to 1.5.2, from a device log: three faults, all in the split.

## The TV panel kept reopening itself

Android Auto asks for a media app's list again on every refresh — several times a minute, not once
when the driver picks the app. Each of those was treated as "the driver chose this", so closing the
panel was undone two to four seconds later. On the log it reopened four times in a minute.

Restoring a pane is now split into two kinds of request:

- **deliberate** — the driver tapped the item, or picked an app in the dock. Always honoured.
- **automatic** — Android Auto refreshed its list. It never overrides an open pane, never reopens
  something dismissed in the last 15 seconds, and never repeats within 20 seconds.

## Android Auto stalled while dragging

Every drag release asked Android Auto to reconnect, even when the new width resolved to the same
resolution it was already using. From the log: six reconnects in one minute, each a black screen.

The decision now compares the **resolution** Android Auto would actually use, not the pane in
pixels, so widths that both land on 720x1280 cost nothing.

## Dragging is a line, not a live resize

While the divider is held, only a highlight line follows the finger. The panes are resized **once**,
when the finger lifts. Previously every move ran a layout pass over Android Auto, the WebView and
the encoder, which is what made dragging feel heavy and imprecise.

The divider is also visible now: a full-height hairline with a knob in the middle, instead of a
bare seam. A drag is clamped to 12–88% so a pane cannot be squashed to nothing; the presets in the
sheet can still go all the way.
