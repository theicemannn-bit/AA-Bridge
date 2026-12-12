# AA Bridge 1.5.7

The picture was being cut off when the split was resized without a reload. That was self-inflicted.

## Why it was cut

While a split was open, the pane was forced to **Fill** — scaled to cover the panel and clipped. That
removed the black bars, but it did so by losing the edges of Android Auto's own UI, and the loss grew
as the pane got narrower. Forcing Fit per mode was the wrong call: a 16:9 picture in a pane that is
not 16:9 can have bars or lose content, not neither.

Fill is gone from the split path. The pane now obeys **Settings → Video → Car screen fill**:

| Setting | Result in a split |
|---|---|
| **Fit** (default) | Android Auto is complete; bars appear where the pane shape differs |
| **Fill** | No bars, but the edges are cropped |

## Bars are now kept small

Android Auto's margins — which make it lay out for the pane's shape rather than the whole screen —
are negotiated in the same handshake as the resolution. Previously the reconnect only happened when
the resolution class changed, so a resize inside one class left stale margins and wide bars.

A reconnect now also happens when the pane's **shape drifts by more than 8%**, which is the point
where the bars become noticeable. Smaller drags still just rescale, with no black screen.
