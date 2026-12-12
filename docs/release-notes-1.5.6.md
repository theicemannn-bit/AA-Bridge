# AA Bridge 1.5.6

A crash, and an explanation for the reloads that do not happen.

## Crash after a failed reconnect

```
IllegalArgumentException
  at android.media.MediaCodec.configure
  at AaVideoDecoder.start
  at CarSession.reconnectAaKeepingDisplay
```

The in-place reconnect created a new decoder as soon as it had a probe. When that probe failed and
the reconnect retried, the second attempt configured a **second codec on the same surface** while
the first was still letting go — `configure()` threw, and because nothing caught it the app died.
Two changes:

- the decoder is now created **on the first frame**, not when the probe starts, so a failed attempt
  leaves no codec behind at all;
- `AaVideoDecoder.start` releases the codec it created if `configure`/`start` throws, instead of
  leaking it and poisoning the next attempt;
- attaching the decoder can no longer take the app down: a failure is logged and frames are dropped.

## Why a resize sometimes does not reload Android Auto

That part is by design, and the log shows it working. Android Auto's resolution is chosen once per
session from nine fixed shapes, so:

- dragging inside the same shape class (say 30% → 42% of a landscape panel, both 720x1280) **does not
  reconnect** — the picture is simply rescaled into the new pane, instantly, with no black screen;
- crossing the shape class (portrait ↔ landscape, or a much wider pane) reconnects once.

So "no reload" means "nothing needed to change". If the picture looks wrong after such a drag —
letterboxed oddly, or frozen — that is a different fault, and the log line to look for is whether a
`split settled ... -> WxH` appeared at all.
