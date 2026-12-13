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
    captionScale: 1,
    nativeMini: false,
  };

  // ---------------------------------------------------------------------------
  // Talking to the app.
  // ---------------------------------------------------------------------------
  let port = null;
  let lastBrowseUrl = '';
  // Set by the app while the floating mini plays: this tab plays nothing
  // outside a video page (no feed previews talking over the mini).
  let quiet = false;
  document.addEventListener('play', (e) => {
    const p = location.pathname;
    if (quiet && !p.startsWith('/watch') && !p.startsWith('/shorts') && e.target && e.target.pause) {
      try { e.target.pause(); } catch (err) {}
    }
  }, true);
  const send = (msg) => { try { port && port.postMessage(msg); } catch (e) {} };
  try {
    port = browser.runtime.connectNative('tubelite');
    port.onMessage.addListener((msg) => {
      if (!msg) return;
      if (msg.type === 'config') applyConfig(msg.cfg || {});
      else if (msg.type === 'cmd') command(msg.cmd, msg.ms);
      else if (msg.type === 'report') report(true);
      else if (msg.type === 'pip') setPip(!!msg.on);
      else if (msg.type === 'quiet') quiet = !!msg.on;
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

  // Sent to the app for the notification: play state, title, and where the
  // video is, so the notification can show a progress bar you can drag.
  let lastKey = '';
  const report = (force) => {
    const v = mainVideo();
    const playing = !!(v && !v.paused && !v.ended);
    const duration = v && isFinite(v.duration) ? v.duration : 0;
    const rate = v ? v.playbackRate || 1 : 1;
    const title = videoTitle();
    const key = [playing, title, Math.round(duration), rate].join('|');
    if (!force && key === lastKey) return;
    lastKey = key;
    send({
      type: 'state', playing, title,
      positionMs: v ? Math.round(v.currentTime * 1000) : -1,
      durationMs: Math.round(duration * 1000),
      rate,
    });
  };
  for (const type of ['play', 'playing', 'pause', 'ended', 'durationchange', 'ratechange', 'loadedmetadata']) {
    document.addEventListener(type, () => setTimeout(report, 0), true);
  }
  document.addEventListener('seeked', () => setTimeout(() => report(true), 0), true);
  setInterval(report, 1500);   // safety net if YouTube swallows the events
  setInterval(() => { const v = mainVideo(); if (v && !v.paused) report(true); }, 20000); // keeps the bar honest

  const clickFirst = (selectors) => {
    const el = document.querySelector(selectors);
    if (!el) return false;
    ownClick = true;
    try { el.click(); } finally { ownClick = false; }
    return true;
  };

  const command = (cmd, ms) => {
    const v = mainVideo();
    if (!v) return;
    try {
      if (cmd === 'play') v.play();
      else if (cmd === 'pause') v.pause();
      else if (cmd === 'toggle') (v.paused ? v.play() : v.pause());
      else if (cmd === 'seek' && typeof ms === 'number') v.currentTime = Math.max(0, ms / 1000);
      else if (cmd === 'forward') v.currentTime = Math.min(v.duration || Infinity, v.currentTime + 10);
      else if (cmd === 'back') v.currentTime = Math.max(0, v.currentTime - 10);
      else if (cmd === 'next') {
        // Desktop has a Next button; mobile YouTube plays the next one when this one ends.
        if (!clickFirst('.ytp-next-button')) { if (isFinite(v.duration)) v.currentTime = Math.max(0, v.duration - 0.25); }
      } else if (cmd === 'prev') {
        if (v.currentTime > 3) v.currentTime = 0;
        else if (!clickFirst('.ytp-prev-button')) history.back();
      }
    } catch (e) {}
    setTimeout(() => report(true), 300);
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

  // Desktop YouTube keeps everything inside #movie_player. Mobile YouTube
  // (m.youtube.com) puts its control overlay next to it, so touches land
  // outside #movie_player; take the whole player box there.
  const isMobileSite = () => location.hostname.startsWith('m.');
  const playerFrom = (el) => {
    if (!el || !el.closest) return null;
    if (isMobileSite()) return el.closest('#player-container-id, ytm-player, .player-container, #player');
    return el.closest('#movie_player');
  };
  const inControls = (el) => el.closest('.ytp-chrome-bottom, .ytp-chrome-top, .ytp-ce-element, ' +
    '.player-controls-bottom, .player-controls-top, ytm-progress-bar, .ytm-progress-bar, button, a, input');
  // First button in the player whose class or label matches.
  const findButton = (root, selectors, label) => {
    const hit = root.querySelector(selectors);
    if (hit) return hit;
    if (!label) return null;
    return [...root.querySelectorAll('button, [role="button"]')]
      .find((b) => label.test(b.getAttribute('aria-label') || b.getAttribute('title') || '')) || null;
  };
  const MINI_SELECTORS = '.ytp-miniplayer-button, .player-collapse-button, .ytm-collapse-button, [class*="collapse-button"]';
  const MINI_LABEL = /mini ?player|minimi[sz]e|collapse/i;
  const FULL_SELECTORS = '.ytp-fullscreen-button, .fullscreen-icon, [class*="fullscreen-button"]';
  const FULL_LABEL = /full ?screen/i;
  const isFullscreen = () => !!document.fullscreenElement;
  const swipeInProgress = (e) => (swipe && swipe.vertical) || e.timeStamp - swipedAt < 500;
  let ownClick = false;
  const press = (el) => { ownClick = true; try { el.click(); } finally { ownClick = false; } };

  // Is YouTube's miniplayer showing?
  const miniplayerActive = (startPath) => {
    const app = document.querySelector('ytd-app');
    if (app && app.hasAttribute('miniplayer-is-active')) return true;
    const mini = document.querySelector('ytd-miniplayer');
    if (mini && mini.hasAttribute('active')) return true;
    const mobileMini = document.querySelector('ytm-miniplayer, ytm-mini-player, .ytm-miniplayer, [class*="miniplayer"]:not(button)');
    if (isMobileSite() && mobileMini && mobileMini.getBoundingClientRect().height > 0) return true;
    // Opening the miniplayer sends the page back to where you came from.
    return startPath === '/watch' && location.pathname !== '/watch' && !!(mini || mobileMini);
  };

  // Tries YouTube's miniplayer button first, then its "i" keyboard shortcut,
  // and shows on screen which one worked.
  const pressKey = (key, keyCode) => {
    const init = { key, code: 'Key' + key.toUpperCase(), keyCode, which: keyCode, bubbles: true, cancelable: true, composed: true };
    const target = document.body || document;
    ownClick = true;
    try {
      target.dispatchEvent(new KeyboardEvent('keydown', init));
      target.dispatchEvent(new KeyboardEvent('keyup', init));
    } finally { ownClick = false; }
  };

  // Mobile YouTube has no miniplayer button, so ArTube makes its own: the
  // player box floats in the corner while you scroll the page under it.
  // Tap it or swipe it up to bring it back.
  let miniEl = null;
  // Mobile YouTube pins the filter chips (All, From ..., Related) right under
  // the player. With the player floating, that pin sits mid-page, so while the
  // mini is up the chips scroll away with the page instead.
  let unstickTimer = 0;
  const unstick = () => {
    const seen = new Set();
    for (const chip of document.querySelectorAll('[class*="chip"], [class*="Chip"], [class*="sticky"]')) {
      let el = chip;
      for (let i = 0; el && i < 5 && el !== document.body; i++, el = el.parentElement) {
        if (seen.has(el)) break;
        seen.add(el);
        if (miniEl && (el.contains(miniEl) || miniEl.contains(el))) break;
        if (el.closest('header, ytm-mobile-topbar-renderer, #header-bar, ytm-pivot-bar-renderer')) break;
        const pos = getComputedStyle(el).position;
        if (pos === 'sticky' || pos === 'fixed') el.classList.add('artube-unstick');
      }
    }
  };
  const enterMini = (player) => {
    if (miniEl) return;
    player = player.closest('#player-container-id') || player.closest('ytm-player') || player;
    miniEl = player;
    player.classList.add('artube-mini');
    document.documentElement.classList.add('artube-mini-on');
    unstick();
    unstickTimer = setInterval(unstick, 1500);
    feedback('↓ mini');
    send({ type: 'swipe', dir: 'down', result: 'ArTube mini (mobile YouTube)' });
  };
  const exitMini = (why) => {
    if (!miniEl) return;
    miniEl.classList.remove('artube-mini');
    document.documentElement.classList.remove('artube-mini-on');
    clearInterval(unstickTimer);
    for (const el of document.querySelectorAll('.artube-unstick')) el.classList.remove('artube-unstick');
    miniEl = null;
    send({ type: 'swipe', dir: 'up', result: 'mini closed (' + why + ')' });
  };

  // The app's own mini: the app moves this whole tab into a small floating
  // window and opens a second tab for browsing, so the video keeps playing
  // whatever you open next.
  const requestNativeMini = () => {
    feedback('↓ mini');
    send({ type: 'mini', back: lastBrowseUrl });
    send({ type: 'swipe', dir: 'down', result: 'ArTube floating mini (keeps playing while you browse)' });
  };

  // In the floating window the player fills the whole tab.
  let pipOn = false;
  let pipTimer = 0;
  const markPipBox = () => {
    const v = mainVideo();
    const box = document.querySelector('#player-container-id') ||
      (v && (v.closest('ytm-player') || v.closest('.player-container') || v.closest('#movie_player')));
    if (!box || box.classList.contains('artube-pipbox')) return;
    for (const el of document.querySelectorAll('.artube-pipbox')) el.classList.remove('artube-pipbox');
    box.classList.add('artube-pipbox');
  };
  // For Diagnostics: what the mini's page and video look like from inside.
  const pipInfo = () => {
    const v = mainVideo();
    send({
      type: 'pipinfo',
      page: innerWidth + 'x' + innerHeight,
      video: v ? v.clientWidth + 'x' + v.clientHeight : 'none',
      paused: v ? v.paused : null,
      ready: v ? v.readyState : -1,
      error: v && v.error ? v.error.code : 0,
    });
  };
  const setPip = (on) => {
    if (on === pipOn) return;
    pipOn = on;
    clearInterval(pipTimer);
    if (on) {
      exitMini('floating window');
      document.documentElement.classList.add('artube-pip');
      pipViewport(true);
      markPipBox();
      pipTimer = setInterval(() => { markPipBox(); pipViewport(true); pipInfo(); }, 1000);
    } else {
      pipViewport(false);
      document.documentElement.classList.remove('artube-pip');
      for (const el of document.querySelectorAll('.artube-pipbox')) el.classList.remove('artube-pipbox');
    }
    report(true);
  };

  const openMiniplayer = (player) => {
    if (isMobileSite() && !findButton(player, MINI_SELECTORS, MINI_LABEL)) {
      if (cfg.nativeMini && port) requestNativeMini(); else enterMini(player);
      return;
    }
    const startPath = location.pathname;
    const tries = [];
    const button = findButton(player, MINI_SELECTORS, MINI_LABEL);
    if (button) { press(button); tries.push('button'); }
    else { pressKey('i', 73); tries.push('i key'); }
    const check = (step) => setTimeout(() => {
      if (miniplayerActive(startPath)) {
        feedback('↓ miniplayer');
        send({ type: 'swipe', dir: 'down', result: 'miniplayer via ' + tries.join(', then ') });
        return;
      }
      if (step === 0 && button) {
        pressKey('i', 73);
        tries.push('i key');
        check(1);
      } else {
        feedback(isMobileSite() && !button ? '↓ mobile YouTube: no miniplayer button' : '↓ YouTube refused the miniplayer');
        send({ type: 'swipe', dir: 'down', result: 'miniplayer did not open (tried ' + (tries.join(', ') || 'nothing') + ', button ' + (button ? 'found' : 'missing') + ')' });
      }
    }, 450);
    check(0);
  };

  // A small label over the page for a moment, so you can see the swipe was caught.
  let feedbackEl = null;
  let feedbackTimer = 0;
  const feedback = (text) => {
    if (!document.body) return;
    if (!feedbackEl) {
      feedbackEl = document.createElement('div');
      feedbackEl.id = 'artube-feedback';
      feedbackEl.style.cssText = 'position:fixed;left:50%;top:18%;transform:translateX(-50%);z-index:2147483647;' +
        'background:rgba(0,0,0,.75);color:#fff;font:600 28px/1.3 sans-serif;padding:10px 22px;border-radius:24px;' +
        'pointer-events:none;transition:opacity .25s;opacity:0';
    }
    if (!feedbackEl.isConnected) (document.fullscreenElement || document.body).appendChild(feedbackEl);
    feedbackEl.textContent = text;
    feedbackEl.style.opacity = '1';
    clearTimeout(feedbackTimer);
    feedbackTimer = setTimeout(() => { feedbackEl.style.opacity = '0'; }, 1100);
  };

  // Tells the app (Diagnostics) that touches on the video are arriving at all.
  let touchesOnVideo = 0;
  let touchReportAt = 0;

  window.addEventListener('touchstart', (e) => {
    swipe = null;
    if (!cfg.swipeGestures || e.touches.length !== 1) return;
    const player = playerFrom(e.target);
    if (!player || inControls(e.target)) return;
    const t = e.touches[0];
    swipe = { x: t.clientX, y: t.clientY, at: e.timeStamp, player, vertical: false };
    touchesOnVideo++;
    if (e.timeStamp - touchReportAt > 1000) {
      touchReportAt = e.timeStamp;
      send({ type: 'touch', count: touchesOnVideo });
    }
  }, { capture: true, passive: true });

  window.addEventListener('touchmove', (e) => {
    if (!swipe) return;
    if (e.touches.length !== 1) { swipe = null; return; }
    const t = e.touches[0];
    const dx = t.clientX - swipe.x;
    const dy = t.clientY - swipe.y;
    if (!swipe.vertical && Math.abs(dy) > 12 && Math.abs(dy) > 1.5 * Math.abs(dx)) swipe.vertical = true;
    // Claim the gesture from the first move that leans vertical, so the page
    // never starts scrolling and steals it.
    if ((swipe.vertical || Math.abs(dy) >= Math.abs(dx)) && e.cancelable) e.preventDefault();
    else if (!e.cancelable) swipe.uncancelable = true;
  }, { capture: true, passive: false });

  window.addEventListener('touchcancel', () => {
    if (swipe && swipe.vertical) {
      feedback('swipe cancelled by the page');
      send({ type: 'swipe', dir: '?', result: 'cancelled by the page (touchcancel)' + (swipe.uncancelable ? ', scroll took it' : '') });
    }
    swipe = null;
  }, true);

  window.addEventListener('touchend', (e) => {
    const s = swipe;
    swipe = null;
    if (s && !s.vertical && miniEl && miniEl.contains(s.player)) {
      const t0 = e.changedTouches[0];
      if (Math.hypot(t0.clientX - s.x, t0.clientY - s.y) < 15) {
        swipedAt = e.timeStamp;            // swallows the click that follows
        e.stopImmediatePropagation();
        if (e.cancelable) e.preventDefault();
        exitMini('tap');
        return;
      }
    }
    if (!s || !s.vertical) return;
    const t = e.changedTouches[0];
    const dy = t.clientY - s.y;
    const dx = t.clientX - s.x;
    if (e.timeStamp - s.at > SWIPE_MAX_MS || Math.abs(dy) < SWIPE_MIN || Math.abs(dy) < 1.5 * Math.abs(dx)) {
      feedback('swipe too short or slow');
      send({ type: 'swipe', dir: dy > 0 ? 'down' : 'up', result: 'ignored: ' + Math.round(Math.abs(dy)) + 'px in ' + Math.round(e.timeStamp - s.at) + 'ms' });
      return;
    }

    // It was a swipe, not a tap: nothing else gets this touch, so it can't play/pause.
    swipedAt = e.timeStamp;
    e.stopImmediatePropagation();
    if (e.cancelable) e.preventDefault();

    if (miniEl) {
      if (dy < 0) { exitMini('swipe up'); feedback('↑ full size'); }
      return;
    }
    if (dy > 0) {
      if (isFullscreen()) {
        document.exitFullscreen().catch(() => {});
        feedback('↓ exit fullscreen');
        send({ type: 'swipe', dir: 'down', result: 'exit fullscreen' });
      } else {
        openMiniplayer(s.player);
      }
    } else if (!isFullscreen()) {
      const full = findButton(s.player, FULL_SELECTORS, FULL_LABEL);
      if (full) press(full);
      feedback(full ? '↑ fullscreen' : '↑ no fullscreen button');
      send({ type: 'swipe', dir: 'up', result: full ? 'fullscreen button' : 'no fullscreen button' });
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
  // In the floating mini the page is laid out 480 px wide and shrunk to fit,
  // because YouTube's player won't play when it thinks it's tiny.
  const PIP_VIEWPORT = 'width=480, minimum-scale=0.1, maximum-scale=5, user-scalable=no';
  let savedViewport = null;
  const pipViewport = (on) => {
    let meta = document.querySelector('meta[name="viewport"]');
    if (on) {
      if (!meta) {
        if (!document.head) return;
        meta = document.createElement('meta');
        meta.name = 'viewport';
        document.head.prepend(meta);
      }
      if (savedViewport === null) savedViewport = meta.content || 'width=device-width, initial-scale=1';
      if (meta.content !== PIP_VIEWPORT) meta.content = PIP_VIEWPORT;
    } else if (savedViewport !== null) {
      if (meta) meta.content = savedViewport;
      savedViewport = null;
    }
  };

  const applyViewport = () => {
    if (pipOn) { pipViewport(true); return; }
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
  const MINI_CSS = [
    '.artube-mini { position: fixed !important; top: auto !important; left: auto !important; right: 8px !important;',
    '  bottom: 64px !important; width: 52vw !important; height: calc(52vw * 9 / 16) !important; min-height: 0 !important;',
    '  z-index: 2147483000 !important; border-radius: 10px !important; overflow: hidden !important;',
    '  box-shadow: 0 6px 20px rgba(0,0,0,.55) !important; background: #000 !important; }',
    '.artube-mini #movie_player, .artube-mini .html5-video-player, .artube-mini .html5-video-container,',
    '.artube-mini video { width: 100% !important; height: 100% !important; left: 0 !important; top: 0 !important; }',
    '.artube-mini video { object-fit: contain !important; }',
    '.artube-mini-on .artube-unstick { position: static !important; top: auto !important; transform: none !important; }',
    '.artube-mini #player-control-overlay, .artube-mini .player-controls-content, .artube-mini ytm-custom-control,',
    '.artube-mini .ytp-chrome-bottom, .artube-mini .ytp-chrome-top { display: none !important; }',
  ].join('\n') + '\n';

  const PIP_CSS = [
    'html.artube-pip, html.artube-pip body { overflow: hidden !important; background: #000 !important; }',
    '.artube-pipbox { position: fixed !important; top: 0 !important; left: 0 !important; right: auto !important; bottom: auto !important;',
    '  width: 100vw !important; height: 100vh !important; max-width: none !important; max-height: none !important;',
    '  min-height: 0 !important; margin: 0 !important; padding: 0 !important; transform: none !important;',
    '  z-index: 2147483600 !important; background: #000 !important; }',
    '.artube-pipbox #movie_player, .artube-pipbox .html5-video-player, .artube-pipbox .html5-video-container,',
    '.artube-pipbox video { width: 100% !important; height: 100% !important; left: 0 !important; top: 0 !important; }',
    '.artube-pipbox video { object-fit: contain !important; }',
    '.artube-pipbox #player-control-overlay, .artube-pipbox .player-controls-content, .artube-pipbox ytm-custom-control,',
    '.artube-pipbox .ytp-chrome-bottom, .artube-pipbox .ytp-chrome-top, html.artube-pip #artube-feedback { display: none !important; }',
  ].join('\n') + '\n';

  // Solid black (AMOLED) top bar, so videos don't show through it while you
  // scroll. Covers mobile YouTube's header and desktop YouTube's masthead.
  const BLACK_TOP_CSS = [
    'header, #header-bar, ytm-mobile-topbar-renderer, .mobile-topbar-header, .mobile-topbar-header-content,',
    '.mobile-topbar-header-background, #masthead-container, ytd-masthead, #masthead, ytd-masthead #background,',
    '#player-container-id, .player-container {',
    '  background: #000 !important; background-color: #000 !important; opacity: 1 !important;',
    '  backdrop-filter: none !important; -webkit-backdrop-filter: none !important; }',
    'header::before, header::after, #header-bar::before, #header-bar::after,',
    'ytm-mobile-topbar-renderer::before, ytm-mobile-topbar-renderer::after {',
    '  background: #000 !important; backdrop-filter: none !important; opacity: 1 !important; }',
  ].join('\n') + '\n';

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
    const touch = cfg.swipeGestures ? '#movie_player, #player-container-id, ytm-player { touch-action: pan-x pinch-zoom !important; }\n' + MINI_CSS : '';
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

    // Subtitles: scaled from YouTube's own size, anchored at the bottom.
    const capScale = Number(cfg.captionScale) || 1;
    const captions = capScale !== 1
      ? `.caption-window { scale: ${capScale} !important; transform-origin: 50% 100% !important; }\n` : '';

    return (cfg.blackTopBar !== false ? BLACK_TOP_CSS : '') + PIP_CSS + captions + touch + hide.map((s) => `${s} { display: none !important; }`).join('\n') + '\n' + rules;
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

  // Where you are, for the app: it closes the floating mini once you open
  // another video, and reopens the page you came from when the mini starts.
  let lastHref = '';
  const trackLocation = () => {
    if (location.href === lastHref) return;
    lastHref = location.href;
    const p = location.pathname;
    if (!p.startsWith('/watch') && !p.startsWith('/shorts')) lastBrowseUrl = location.href;
    send({ type: 'loc', path: p, mobile: isMobileSite(), back: lastBrowseUrl });
  };
  setInterval(trackLocation, 700);
  document.addEventListener('yt-navigate-finish', trackLocation);
  trackLocation();

  refresh();
  document.addEventListener('DOMContentLoaded', refresh);
  window.addEventListener('load', refresh);
  document.addEventListener('yt-navigate-finish', refresh);
  setInterval(applyViewport, 2000);
})();
