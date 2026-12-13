# Tube Lite

A personal Android app that opens desktop YouTube full screen, keeps playing in the
background, and applies my own tweaks. It's a WebView wrapper: no downloads, no
YouTube API, just the website with injected CSS and JavaScript.

## What it does

| # | Tweak | Where |
|---|-------|-------|
| 1 | No browser bar, system bars hidden (swipe to show) | `MainActivity.hideSystemBars` |
| 2 | Own home-screen icon, no browser badge | `res/mipmap-anydpi-v26` |
| 3 | Desktop layout fits portrait width without page zoom | `useWideViewPort` + `loadWithOverviewMode` |
| 4 | Real fullscreen video, turns to landscape | `onShowCustomView` / `onHideCustomView` |
| 5 | Background play | `inject.js` (visibility) + `PlaybackService` |
| 6 | Play/pause in the notification and on the lock screen | `PlaybackService` |
| 7 | Hides end screens, info cards, Shorts shelves, pause overlay | `inject.js` → `HIDE` |
| 8 | First tap shows controls, second tap plays/pauses | `inject.js` → `TAP_EVENTS` |

## Known limits

- **Signed out.** Google blocks signing in to Google accounts inside embedded
  WebViews, so the app runs without your account (no subscriptions or history).
- **No ad blocking.**
- **Selectors drift.** YouTube renames classes now and then. When something
  reappears, update the `HIDE` list in `app/src/main/assets/inject.js`.

## Install on the phone

1. Open the latest run under **Actions → Build APK** and download the
   `tube-lite-debug-apk` artifact (a zip containing `app-debug.apk`).
2. On the phone: Settings → Security and privacy → Auto Blocker → off
   (it blocks installs from outside Play and Galaxy Store).
3. Open the APK from My Files and allow "Install unknown apps" for My Files.
4. Settings → Battery → Background usage limits → Never sleeping apps → add Tube Lite,
   so One UI doesn't stop background playback.
5. Allow notifications when the app asks; the playback controls need them.

## Build locally (optional)

Open the folder in Android Studio and press Run, or:

```
./gradlew assembleDebug
```

## Tuning

- **Taps still pause instead of showing controls:** add `'pointerup'` and
  `'mouseup'` to `TAP_EVENTS` in `inject.js`.
- **Control bar still folds behind the ">" arrow:** hide more player buttons in
  `HIDE`, for example `.ytp-subtitles-button` or `.ytp-autonav-toggle-button-container`.
