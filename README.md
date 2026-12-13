# ArTube

**[⬇ Download the latest APK](https://github.com/tukehub/Browser/releases/latest/download/artube.apk)**, rebuilt on every push to `main`.

A personal Android app that opens desktop YouTube full screen, keeps playing in the
background, and applies my own tweaks. It runs on **GeckoView**, the browser engine
inside Firefox for Android, so Google sign-in has a chance to work (Google blocks it
in Android's WebView). No downloads, no ad blocking, no YouTube API: just the website
plus a small built-in add-on with my CSS and JavaScript.

## What it does

| # | Tweak | Where |
|---|-------|-------|
| 1 | No browser bar; phone status bar (time, battery) shown, hidden in fullscreen; navigation bar hidden (swipe to show) | `MainActivity.hideSystemBars` |
| 2 | Own home-screen icon, no browser badge | `res/mipmap-anydpi-v26` |
| 3 | Desktop layout fits portrait at a page width you pick, pinch zoom on | `content.js` → `applyViewport` |
| 4 | Real fullscreen video, turns to landscape | `ContentDelegate.onFullScreen` |
| 5 | Background play, no "Continue watching?" pause | `content.js` (visibility) + `PlaybackService` |
| 6 | Play/pause in the notification and on the lock screen | `PlaybackService` |
| 7 | Hides end screens, info cards, Shorts shelves, pause overlay | `content.js` → `buildCss` |
| 8 | First tap shows controls, second tap plays/pauses | `content.js` → `onTap` |
| 9 | Swipe on the video: down for miniplayer or to leave fullscreen, up for fullscreen. Desktop YouTube uses its own miniplayer. On mobile YouTube the video moves to a floating ArTube window that keeps playing while you browse in a second tab (drag it, tap to restore, ✕ to close; Back on a playing video does the same) | `content.js` → swipes + `MainActivity` mini |
| 10 | Google sign-in, with YouTube's own button or from Settings | Google's pages stay in the app |
| 11 | Notification with a draggable progress bar, previous and next | `PlaybackService` + `content.js` → `report` |
| 12 | Pauses when another app plays sound (resumes after calls and other short interruptions) | `AudioFocus` |
| 13 | Solid AMOLED black top bar, so videos don't show through it while scrolling (setting) | `content.js` → `BLACK_TOP_CSS` |
| 14 | Page text size (phone default or 70 to 110%) | `Gecko.applyTextSize` |
| 15 | Subtitle size (75 to 200% of YouTube's own) | `content.js` → `buildCss` |

The tweaks live in a built-in add-on: `app/src/main/assets/tubelite/`
(`manifest.json` + `content.js`). It talks to the app over a native port: the app
sends your settings and the notification's commands, the script reports play/pause.

## Settings

Tap the round gear button (bottom right) or long-press the app icon and pick
**ArTube settings**. You can change:

- Google account: sign in, or sign out and clear site data
- Desktop or mobile YouTube
- Page width (how zoomed out the desktop page is); pinch zoom also works
- Background play, first-tap-shows-controls, swipe gestures on the video
- What to hide: end screens, info cards, Shorts, pause overlay, spare player buttons
- Your own CSS: paste rules, or one selector per line to hide it
- Diagnostics: engine version, whether the add-on installed and connected,
  the playback service and the battery setting

Changes apply when you go back to the video (the page reloads).

## Known limits

- **Google sign-in is not guaranteed.** Google blocks sign-in from browsers
  "embedded in a different application". To Google this app looks like Firefox,
  so it should pass, but Google can change that at any time.
- **No ad blocking**, on purpose.
- **Bigger APK** (about 115 MB): the Firefox engine ships inside the app.
- **Selectors drift.** YouTube renames classes now and then. When something
  reappears, add the selector under Your own CSS, or update `buildCss` in `content.js`.

## Install on the phone

1. Uninstall the old Tube Lite 0.1/0.2 (the earlier name) if you have it (different engine, fresh start is cleaner).
2. Download the APK from the link at the top of this page.
3. Settings → Security and privacy → Auto Blocker → off
   (it blocks installs from outside Play and Galaxy Store).
4. Open the APK from My Files and allow "Install unknown apps" for My Files.
5. Settings → Battery → Background usage limits → Never sleeping apps → add ArTube,
   so One UI doesn't stop background playback.
6. Allow notifications when the app asks; the playback controls need them.

## Updating the tweaks

The add-on only reinstalls when its version changes, so bump `"version"` in
`app/src/main/assets/tubelite/manifest.json` whenever `content.js` changes.

## Build locally (optional)

Open the folder in Android Studio and press Run, or:

```
./gradlew assembleDebug
```

## Tuning

- **Taps still pause instead of showing controls:** adjust the event list near
  `onTap` in `content.js`.
- **Control bar still folds behind the ">" arrow:** hide more player buttons under
  Your own CSS, for example `.ytp-subtitles-button` or `.ytp-autonav-toggle-button-container`.
