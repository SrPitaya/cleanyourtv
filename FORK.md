# CleanYourTV — Now Playing Pill

A minimalist fork of [`Gathin23/cleanyourtv`](https://github.com/Gathin23/cleanyourtv) that keeps the stock look, safety rules, and debloat tools unchanged, adding an opt-in **Now Playing** pill (`now_playing`) in the top bar.

![Now Playing pill compact while idle](docs/now-playing-idle.jpg)
![Now Playing pill expanded on D-pad focus](docs/now-playing.jpg)

## What it adds

- **Compact idle pill:** album art inside a circular playback-progress ring plus a scrolling track title, aligned with the existing Wi-Fi and Settings pills.
- **Deterministic D-pad controls:** pressing `Left` from the top bar expands the pill in place (`⏮`, `▶/⏸`, `⏭`), collapsing cleanly back to compact mode when focus leaves.
- **Open active player on OK:** pressing OK/Enter on the focused pill opens the currently active media app directly (no long press required).
- **Event-driven & offline:** uses `MediaSessionManager` callbacks via `NowPlayingListener` (`NotificationListenerService`) — zero polling, no background work while Home is paused, and **no `INTERNET` permission**.

## How to enable

`now_playing` is **off by default** (`false` in `launcher/app/src/main/res/values/config.xml`), so nothing extra runs and no listener permission is granted unless you turn it on:

1. **Via [PROMPT.md](PROMPT.md):** answer **yes** when asked if you want the compact Now Playing mini-player pill in the top bar.
2. **Manual build:** set `<bool name="now_playing">true</bool>` in `launcher/app/src/main/res/values/config.xml` (or `"now_playing": true` in a theme's `config.json` and pass `-NowPlaying` / `NOW_PLAYING=1` to `build-and-install`).

## Permissions

- `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE` on `.NowPlayingListener` (required by Android so `MediaSessionManager` can read active media sessions locally). Granted automatically during install only when `now_playing` is enabled (`cmd notification allow_listener`).
- **No `INTERNET` permission**, no analytics, no data collection.

## Tested on

- **onn (`sti6140d360`)**, Android TV 12 (API 31).
