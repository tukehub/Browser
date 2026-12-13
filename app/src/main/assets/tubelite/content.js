// Tube Lite tweaks: a content script built into the app, run on YouTube pages
// before YouTube's own scripts. It talks to the app over a native port:
// the app sends your settings and the notification's play/pause commands,
// the script reports when the video plays or pauses.
// Selectors follow YouTube's class names, which change now and then.
(() => {
  if (window.top !== window) return;   // main page only, not ad iframes

  const cfg = {
    layoutWidth: 1100,
    backgroundPlay: true,
    tapShowsControls: true,
    swipeGestures: true,
    hideEndScreens: true,
    hideInfoCards: true,
    hideShorts: true,
    hidePauseOverlay: true,
    hidePlayerButtons: true,
    customCss: '',
  };

  // ---------------------------------------------------------------------------
  // Talking to the app.
  // ---------------------------------------------------------------------------
  let port = null;
  const send = (msg) => { try { port && port.postMessage(msg); } catch (e) {} };
  try {
    port = browser.runtime.connectNative('tubelite');
    port.onMessage.addListener((msg) => {
      if (!msg) return;
      if (msg.type === 'config') applyConfig(msg.cfg || {});
      else if (msg.type === 'cmd') command(msg.cmd);
    });
    port.onDisconnect.addListener(() => { port = null; });
    send({ type: 'hello', host: location.host });
  } catch (e) {}

  // ---------------------------------------------------------------------------
  // Background play. YouTube pauses when the page says it's hidden, so the page
  // always says it's visible. Set on the page's own objects (wrappedJSObject),
  // since a content script otherwise only changes its own view of the page.
  // ---------------------------------------------------------------------------
  const pageDoc = document.wrappedJSObject;
  const pageWin = window.wrappedJSObject;
  const VISIBLE = { hidden: false, webkitHidden: false, visibilityState: 'visible', webkitVisibilityState: 'visible' };
  let visibilityPatched = false;

  const patchVisibility = (on) => {
    if (on === visibilityPatched) return;
    visibilityPatched = on;
    for (const [name, value] of Object.entries(VISIBLE)) {
      try {
        if (on) Object.defineProperty(pageDoc, name, { value, configurable: true });
        else delete pageDoc[name];
      } catch (e) {}
    }
    try {
      if (on) exportFunction(() => true, document, { defineAs: 'hasFocus' });
      else delete pageDoc.hasFocus;
    } catch (e) {}
  };
  patchVisibility(true);   // on from the first moment; the settings can switch it off

  const swallow = (e) => { if (cfg.backgroundPlay) e.stopImmediatePropagation(); };
  for (const type of ['visibilitychange', 'webkitvisibilitychange']) {
    window.addEventListener(type, swallow, true);
    document.addEventListener(type, swallow, true);
  }
  window.addEventListener('blur', swallow, true);

  // "Video paused. Continue watching?" fires after a long stretch without input.
  // YouTube tracks the last input time in _lact; keep it fresh.
  setInterval(() => {
    if (!cfg.backgroundPlay) return;
    try { pageWin._lact = Date.now(); } catch (e) {}
  }, 60 * 1000);

  // ---------------------------------------------------------------------------
  // Play state for the notification, and the notification's buttons.
  // ---------------------------------------------------------------------------
  const mainVideo = () =>
    document.querySelector('#movie_player video') || document.querySelector('video');

  const videoTitle = () =>
    (document.title || '').replace(/^\(\d+\)\s*/, '').replace(/\s*-\s*YouTube\s*$/, '');

  let lastState = null;
  const report = () => {
    const v = mainVideo();
    const playing = !!(v && !v.paused && !v.ended);
    if (playing === lastState) return;
    lastState = playing;
    send({ type: 'state', playing, title: videoTitle() });
  };
  for (const type of ['play', 'playing', 'pause', 'ended']) {
    document.addEventListener(type, () => setTimeout(report, 0), true);
  }
  setInterval(report, 1500);   // safety net if YouTube swallows the events

  const command = (cmd) => {
    const v = mainVideo();
    if (!v) return;
    try {
      if (cmd === 'play') v.play();
      else if (cmd === 'pause') v.pause();
      else if (cmd === 'toggle') (v.paused ? v.play() : v.pause());
    } catch (e) {}
  };

  // ---------------------------------------------------------------------------
  // First tap shows the controls, second tap plays or pauses.
  // While the controls are hidden (player has .ytp-autohide), the tap is
  // swallowed and turned into a mouse move, which makes YouTube show them.
  // ---------------------------------------------------------------------------
  let swallowUntil = 0;
  const onTap = (e) => {
    if (!cfg.tapShowsControls) return;
    if (ownClick || swipeInProgress(e)) return;
    const target = e.target;
    const player = target && target.closest && target.closest('#movie_player');
    if (!player) return;
    if (target.closest('.ytp-chrome-bottom, .ytp-chrome-top, .ytp-ce-element, button, a')) return;
    const hidden = player.classList.contains('ytp-autohide') || e.timeStamp < swallowUntil;
    if (!hidden) return;
    if (e.type === 'pointerdown') swallowUntil = e.timeStamp + 600;
    e.stopImmediatePropagation();
    e.preventDefault();
    player.dispatchEvent(new MouseEvent('mousemove', {
      bubbles: true, clientX: e.clientX || 1, clientY: e.clientY || 1,
    }));
  };
  for (const type of ['pointerdown', 'pointerup', 'mousedown', 'mouseup', 'click', 'touchend']) {
    document.addEventListener(type, onTap, { capture: true, passive: false });
  }

  // ---------------------------------------------------------------------------
  // Swipes on the video, like the YouTube app:
  //   down  -> miniplayer (or leave fullscreen when in fullscreen)
  //   up    -> fullscreen
  // Only clear, mostly vertical swipes that start on the video count.
  // ---------------------------------------------------------------------------
  // Listeners sit on window in the capture phase, so they run before the tap
  // tweak (on document) and before YouTube's own handlers. CSS touch-action on
  // the player (see buildCss) stops the page from scrolling during a vertical drag.
  let swipe = null;
  let swipedAt = -1e9;
  const SWIPE_MIN = 60;        // CSS pixels
  const SWIPE_MAX_MS = 900;

  const playerFrom = (el) => el && el.closest && el.closest('#movie_player');
  const inControls = (el) => el.closest('.ytp-chrome-bottom, .ytp-chrome-top, .ytp-ce-element, button, a, input');
  const isFullscreen = () => !!document.fullscreenElement;
  const swipeInProgress = (e) => (swipe && swipe.vertical) || e.timeStamp - swipedAt < 500;
  let ownClick = false;
  const press = (el) => { ownClick = true; try { el.click(); } finally { ownClick = false; } };

  window.addEventListener('touchstart', (e) => {
    swipe = null;
    if (!cfg.swipeGestures || e.touches.length !== 1) return;
    const player = playerFrom(e.target);
    if (!player || inControls(e.target)) return;
    const t = e.touches[0];
    swipe = { x: t.clientX, y: t.clientY, at: e.timeStamp, player, vertical: false };
  }, { capture: true, passive: true });

  window.addEventListener('touchmove', (e) => {
    if (!swipe) return;
    if (e.touches.length !== 1) { swipe = null; return; }
    const t = e.touches[0];
    const dx = t.clientX - swipe.x;
    const dy = t.clientY - swipe.y;
    if (!swipe.vertical && Math.abs(dy) > 12 && Math.abs(dy) > 1.5 * Math.abs(dx)) swipe.vertical = true;
    if (swipe.vertical && e.cancelable) e.preventDefault();
  }, { capture: true, passive: false });

  window.addEventListener('touchcancel', () => { swipe = null; }, true);

  window.addEventListener('touchend', (e) => {
    const s = swipe;
    swipe = null;
    if (!s || !s.vertical || e.timeStamp - s.at > SWIPE_MAX_MS) return;
    const t = e.changedTouches[0];
    const dy = t.clientY - s.y;
    const dx = t.clientX - s.x;
    if (Math.abs(dy) < SWIPE_MIN || Math.abs(dy) < 1.5 * Math.abs(dx)) return;

    // It was a swipe, not a tap: nothing else gets this touch, so it can't play/pause.
    swipedAt = e.timeStamp;
    e.stopImmediatePropagation();
    if (e.cancelable) e.preventDefault();

    if (dy > 0) {
      if (isFullscreen()) {
        document.exitFullscreen().catch(() => {});
      } else {
        const mini = s.player.querySelector('.ytp-miniplayer-button');
        if (mini) press(mini);
        else document.dispatchEvent(new KeyboardEvent('keydown', { key: 'i', code: 'KeyI', keyCode: 73, bubbles: true }));
      }
    } else if (!isFullscreen()) {
      const full = s.player.querySelector('.ytp-fullscreen-button');
      if (full) press(full);
    }
  }, { capture: true, passive: false });

  // Pointer and mouse events that belong to a swipe never reach the tap tweak or YouTube.
  for (const type of ['pointerup', 'mouseup', 'click']) {
    window.addEventListener(type, (e) => {
      if (!ownClick && cfg.swipeGestures && swipeInProgress(e) && playerFrom(e.target)) {
        e.stopImmediatePropagation();
        if (e.cancelable) e.preventDefault();
      }
    }, { capture: true, passive: false });
  }

  // ---------------------------------------------------------------------------
  // Page width and zoom: lay the desktop page out at cfg.layoutWidth CSS pixels
  // and let the engine scale it to the screen, with pinch zoom allowed.
  // ---------------------------------------------------------------------------
  const applyViewport = () => {
    if (!cfg.layoutWidth) return;
    const content = `width=${cfg.layoutWidth}, minimum-scale=0.1, maximum-scale=5, user-scalable=yes`;
    let meta = document.querySelector('meta[name="viewport"]');
    if (!meta) {
      if (!document.head) return;
      meta = document.createElement('meta');
      meta.name = 'viewport';
      document.head.prepend(meta);
    }
    if (meta.content !== content) meta.content = content;
  };

  // ---------------------------------------------------------------------------
  // Hiding things.
  // ---------------------------------------------------------------------------
  const buildCss = () => {
    const hide = [];
    if (cfg.hideEndScreens) hide.push('.ytp-ce-element', '.ytp-endscreen-content', '.html5-endscreen');
    if (cfg.hideInfoCards) hide.push('.ytp-cards-teaser', '.ytp-cards-button', '.iv-branding');
    if (cfg.hidePauseOverlay) hide.push('.ytp-pause-overlay', '.ytp-pause-overlay-container');
    if (cfg.hideShorts) hide.push(
      'ytd-reel-shelf-renderer',
      'ytd-rich-shelf-renderer[is-shorts]',
      'ytd-rich-section-renderer:has(ytd-rich-shelf-renderer[is-shorts])',
      'ytd-guide-entry-renderer:has(a[title="Shorts"])',
      'ytd-mini-guide-entry-renderer[aria-label="Shorts"]',
      'grid-shelf-view-model:has(ytm-shorts-lockup-view-model)',
      'ytm-reel-shelf-renderer'
    );
    // Vertical drags on the video are swipes, not page scrolls.
    const touch = cfg.swipeGestures ? '#movie_player { touch-action: pan-x pinch-zoom !important; }\n' : '';
    if (cfg.hidePlayerButtons) hide.push(
      '.ytp-miniplayer-button', '.ytp-size-button', '.ytp-remote-button', '.ytp-pip-button'
    );

    // Custom CSS: real rules are kept as they are; bare lines count as selectors to hide.
    const custom = cfg.customCss || '';
    let rules = '';
    for (const raw of custom.split('\n')) {
      const line = raw.trim().replace(/^##/, '');
      if (!line || line.startsWith('!') || line.startsWith('//')) continue;
      if (line.includes('{')) rules += line + '\n';
      else hide.push(line);
    }
    // A block of multi-line rules pasted at once also works.
    if (custom.includes('{') && !rules.includes('}')) rules = custom;

    return touch + hide.map((s) => `${s} { display: none !important; }`).join('\n') + '\n' + rules;
  };

  let css = buildCss();
  const addStyle = () => {
    let style = document.getElementById('tube-lite-style');
    if (!style) {
      style = document.createElement('style');
      style.id = 'tube-lite-style';
      (document.head || document.documentElement).appendChild(style);
    }
    if (style.textContent !== css) style.textContent = css;
    // Keep our style last so it wins over YouTube's own.
    if (style.parentNode && style !== style.parentNode.lastElementChild) style.parentNode.appendChild(style);
  };

  const refresh = () => {
    if (!document.documentElement) return;
    applyViewport();
    addStyle();
  };

  function applyConfig(next) {
    Object.assign(cfg, next);
    patchVisibility(!!cfg.backgroundPlay);
    css = buildCss();
    refresh();
  }

  refresh();
  document.addEventListener('DOMContentLoaded', refresh);
  window.addEventListener('load', refresh);
  document.addEventListener('yt-navigate-finish', refresh);
  setInterval(applyViewport, 2000);
})();
