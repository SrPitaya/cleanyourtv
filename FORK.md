# CleanYourTV — Public Fork (`SrPitaya/cleanyourtv`)

An opinionated public fork of [`Gathin23/cleanyourtv`](https://github.com/Gathin23/cleanyourtv) that adds an **adaptive Now Playing pill** and a **minimalist icon-only top bar** with dedicated state icons for **offline Wi-Fi** and **VPN**, while preserving all stock launcher defaults (**4-column dock**, zero preconfigured personal apps, zero network/SSID/device presets, and the interactive [`PROMPT.md`](PROMPT.md) setup checklist).

---

## Original (`Gathin23/cleanyourtv`) vs Public Fork (`SrPitaya/cleanyourtv`)

| Area | Upstream (`Gathin23`) | Public Fork (`SrPitaya`) |
| --- | --- | --- |
| **Header buttons** | Text + icon pills (`Wi-Fi`, `Inputs`, `Settings`) by default | Compact **icon-only circles (`42dp`)** (`icon_only_buttons`, `icon_only_inputs`, `icon_only_vpn` = `true`); labels preserved in `contentDescription` for TalkBack |
| **Media control** | None on the Home header | **Adaptive Now Playing pill** (`now_playing = true`) backed by `MediaSession` callbacks (zero polling) |
| **Offline Wi-Fi icon** | Static 1-bar outline | Dedicated crossed-out Wi-Fi vector (`ic_wifi_off.xml`) when offline (`!online`) |
| **VPN icon (`icon_only_vpn`)** | Generic padlock (`ic_lock` / `ic_lock_open`) | Explicit shield with **`VPN`** cutout when active (`ic_vpn.xml`, green ring) and slashed outlined shield when off (`ic_vpn_off.xml`) |
| **Grid & personal presets** | 4 columns, standard prompt | **Unchanged** (`columns = 4`, `vpn_pill = false`, `top_bar_apps = []`, `dock_apps` stock) |
| **Network & APK policy** | Offline (`0` launcher network code), APK < 640 KB | **Strictly preserved**: `android:usesCleartextTraffic="false"`, zero network calls, APK < 640 KB |

---

## Screenshots

### Standard Header — Idle & Focused (Best Case, 4-Column Stock Dock)

At rest, the pill blends alongside the icon-only **Wi-Fi** and **Settings** buttons with album art, a circular progress ring, and up to `150dp` of track title. Focusing the pill reveals the `⏮ ⏯ ⏭` transport controls cleanly with zero overlap against the clock/date:

![Idle home screen with compact Now Playing pill and icon-only top bar](docs/now-playing-idle.jpg)

![Focused Now Playing pill showing transport controls and progress ring](docs/now-playing.jpg)

---

### Loaded Top Bar — 8 Icon Buttons & Long Title (Worst Case)

When a TV exposes **HDMI Inputs**, two **`top_bar_apps`**, **Wi-Fi**, **VPN**, **Reorder**, **App Library**, and **Settings** simultaneously (`< 456dp` remaining header room):
- **Idle**: the pill automatically collapses to a **`42dp` circle** (album art + progress ring) so the clock, `P. M.`, and full date remain unclipped.
- **Focused**: it smoothly expands inline with a `90dp` marquee title and `⏮ ⏯ ⏭` controls (`P. M.` and clock stay crisp without wrapping).

![Worst case idle top bar with 8 buttons and collapsed 42dp Now Playing circle](docs/now-playing-worst-idle.jpg)

![Worst case focused Now Playing pill with marquee title and transport controls](docs/now-playing-worst-focused.jpg)

---

### New Top-Bar State Icons (`ic_wifi_off` & `ic_vpn`)

Isolated verification of the crossed-out Wi-Fi icon (`!online`) alongside HDMI Inputs and the green Shield-`"VPN"` active tunnel icon:

![Top bar showing crossed-out Wi-Fi icon and active green VPN shield icon](docs/top-bar-states.jpg)

---

## Behavior Reference

### 1. Adaptive Now Playing Pill (`NowPlaying.java`, `NowPlayingListener.java`, `ProgressRingView.java`)

- **Event-driven, zero polling**: Registers a `NotificationListenerService` (`NowPlayingListener`) plus `MediaSessionManager.OnActiveSessionsChangedListener` and per-session `MediaController.Callback` instances. When idle on Home without active playback, CPU overhead is zero.
- **Session selection**: Picks the highest-priority active session by playback state (`PLAYING` preferred over `PAUSED` or `BUFFERING`), and reads `PlaybackState.getActions()` to show only supported `⏮` and `⏭` controls. Hides (`GONE`) automatically when playback stops or is cleared.
- **Progress ring (`ProgressRingView`)**: Smooth arc on the `30dp` ring around the `22dp` circular thumbnail driven by `MediaMetadata.METADATA_KEY_DURATION` and `PlaybackState` position/speed while playing (`1000ms` UI progress tick only while visible and actively playing; static snapshot when paused).
- **Zero flicker on track switches**: Coalesces rapid `MediaSession` metadata bursts (`80ms`) when skipping tracks and latches album artwork per `pkg|title` key so newly parcelled `Bitmap` updates never flash back to the fallback app icon.
- **Responsive header budgeting (`availableHeaderDp`)**: Measures horizontal space left by visible right-hand top-bar buttons:
  - **Normal header (`>= 456dp` available)**: shows circular art + up to `150dp` track title when idle; expands on focus to include supported `⏮`, `⏯`, and `⏭` buttons (`42dp` height).
  - **Tight header (`< 456dp` available while idle)**: hides the inline title and collapses to a `42dp` circular art+ring pill so the date never clips.
  - **Focused under tight header**: restores `⏮ ⏯ ⏭` controls, and keeps a `90dp` single-line marquee title down to `370dp` available width (collapsing title below `370dp`).
- **Remote navigation**:
  - `OK` on the pill opens the playing app via `MediaController.getSessionActivity()` (falling back to `PackageManager.getLaunchIntentForPackage` / `getLeanbackLaunchIntentForPackage`).
  - **DPAD Right** moves smoothly into `⏮` -> `⏯` -> `⏭` -> first visible right-side top button (never hardcoded).
  - **DPAD Down** from anywhere inside the pill returns directly to the last focused app tile in the dock or grid (`lastFocused`).
  - **DPAD Left** from the first visible right-side top button moves straight into the last visible media control (e.g., `⏭`) so the user doesn't have to overshoot to the title container first.

### 2. Icon-Only Top Bar & State Vectors (`config.xml`, `MainActivity.java`, `VpnBadge.java`)

Enabled cleanly via `launcher/app/src/main/res/values/config.xml` (and theme `config.json` overrides remain honored):

| Key | Fork Default | Purpose |
| --- | --- | --- |
| `now_playing` | `true` | Shows the compact MediaSession pill when controllable media is active |
| `icon_only_buttons` | `true` | Renders Wi-Fi and Settings as `42dp` circles; SSID moves to TalkBack (`contentDescription`) |
| `icon_only_inputs` | `true` | Renders TV/HDMI Inputs as a `42dp` circle (`ic_input`) when inputs exist |
| `icon_only_vpn` | `true` | Uses vector shield states when `vpn_pill` + `vpn_app` are enabled by the user |
| `vpn_pill` / `vpn_app` | `false` / `""` | Opt-in; disabled by default so non-VPN setups show zero clutter |
| `columns` | `4` | Upstream 4-column dock/grid default preserved |

Added/updated vector assets in `launcher/app/src/main/res/drawable/`:
- `ic_wifi_off.xml`: Material crossed-out Wi-Fi symbol used in `MainActivity.updateWifiLabel()` whenever `!online`.
- `ic_vpn.xml`: `22dp` filled shield with bold negative-space **`VPN`** cutout (`evenOdd`) rendered inside a green ring (`#30D158`) when a VPN tunnel is active.
- `ic_vpn_off.xml`: `22dp` outlined shield with crisp **`VPN`** cutout and broken diagonal slash rendered on the plain glass pill when `vpn_pill` + `vpn_app` are configured and no tunnel is active.

---

## Optional Permission for Full `MediaSession` Metadata

Android requires Notification Listener access for `MediaSessionManager.getActiveSessions(...)` to receive song titles, album art, and progress from other apps (Spotify, YouTube Music, Plex, etc.). Without it, the pill simply stays hidden without crashing or asking for intrusive popups.

Grant once over ADB (or inside **Settings -> Apps -> Special app access -> Notification access**):

```bash
adb shell cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.NowPlayingListener
```

To verify it is active:

```bash
adb shell settings get secure enabled_notification_listeners
```

---

## Building & Testing

```bash
# Python repository / asset / config consistency tests
py -3 -m unittest discover -s tests

# Android unit tests, Lint, and Release APK
cd launcher
./gradlew testReleaseUnitTest lintRelease assembleRelease
```
