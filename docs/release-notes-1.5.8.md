# AA Bridge 1.5.8

The web pane's bar now carries real navigation, is slimmer, and can be folded away.

## What is in it

```
[←] [→] [⟳] [ judul halaman… ] [⌂] [⤢] [✕] [▾]
```

| Control | Behaviour |
|---|---|
| `←` | back one page; dimmed and non-functional when there is no history |
| `→` | forward — **only appears while the page can actually go forward** |
| `⟳` | reload |
| **title** | the page's own title, cut to 40 characters, falling back to the app name |
| `⌂` | home: `m.youtube.com` for YouTube, the channel list for TV Live ID — and a way out of a stuck page |
| `⤢` | fullscreen for the pane |
| `✕` | close the pane |
| `▾` | fold the bar away |

Height is 52dp (was 76dp) with 48dp targets. The bar sheds its optional controls as the pane
narrows, so a 30% split shows only `← ⟳ ✕ ▾` plus whatever the title can use — no controls squeezed
below a hittable size, and no permanently dead buttons.

## Folding it away

`▾` hides the bar and leaves a **64 x 44dp pill** in the middle of the pane's bottom edge. It overlays
the page instead of taking its height, and it is not full-width, so it reads as a button rather than
part of the content. Tapping it brings the bar back. The choice is remembered.

A second way back always exists: **dock → Tampilkan bar**, in case the pill is ever covered.

## Notes

- Home on TV Live ID returns to the channel list served from the app's own assets, so it works with
  no network.
- None of this touches the split ratio, so opening or reloading a page never reconnects Android Auto.
