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

    return hide.map((s) => `${s} { display: none !important; }`).join('\n') + '\n' + rules;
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
