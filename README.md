# Tube Lite

**[⬇ Download the latest APK](https://github.com/tukehub/Browser/releases/latest/download/tube-lite.apk)**, rebuilt on every push to `main`.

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

## Settings

Tap the round gear button (bottom right) or long-press the app icon and pick
**Tube Lite settings**. You can change:

- Desktop or mobile YouTube
- Page width (how zoomed out the desktop page is); pinch zoom also works
- Background play, first-tap-shows-controls
- What to hide: end screens, info cards, Shorts, pause overlay, spare player buttons
- Your own CSS: paste rules, or one selector per line to hide it
- A Diagnostics section that shows whether the script ran, the WebView version,
  whether the playback service is running and the battery setting

Changes apply when you go back to the video (the page reloads).

## Known limits

- **Signed out.** Google blocks signing in to Google accounts inside embedded
  WebViews, so the app runs without your account (no subscriptions or history).
- **No ad blocking.**
- **Selectors drift.** YouTube renames classes now and then. When something
  reappears, update the `HIDE` list in `app/src/main/assets/inject.js`.

## Install on the phone

1. Download the APK from the link at the top of this page.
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
