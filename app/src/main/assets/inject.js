// Tube Lite: runs on YouTube pages before YouTube's own scripts.
// The app puts your settings in window.__tubeLiteCfg just above this file.
// Selectors follow YouTube's class names, which change now and then.
(() => {
  if (window.top !== window) return;          // main page only, not ad iframes
  if (window.__tubeLiteLoaded) return;
  window.__tubeLiteLoaded = true;

  const cfg = Object.assign({
    layoutWidth: 1100,
    backgroundPlay: true,
    tapShowsControls: true,
    hideEndScreens: true,
    hideInfoCards: true,
    hideShorts: true,
    hidePauseOverlay: true,
    hidePlayerButtons: true,
    customCss: '',
  }, window.__tubeLiteCfg || {});

  const native = () => window.TubeLiteNative;
  try { native() && native().scriptLoaded(location.host); } catch (e) {}

  // ---------------------------------------------------------------------------
  // Page width and zoom. Lays the desktop page out at cfg.layoutWidth CSS pixels
  // and lets the WebView scale it to the screen, with pinch zoom allowed.
  // YouTube sometimes rewrites the viewport tag, so it is re-applied.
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
  // Background play. YouTube pauses when the page says it's hidden,
  // so the page always says it's visible.
  // ---------------------------------------------------------------------------
  if (cfg.backgroundPlay) {
    const define = (name, value) => {
      try { Object.defineProperty(document, name, { get: () => value, configurable: true }); } catch (e) {}
    };
    define('hidden', false);
    define('webkitHidden', false);
    define('visibilityState', 'visible');
    define('webkitVisibilityState', 'visible');
    try { document.hasFocus = () => true; } catch (e) {}
    for (const type of ['visibilitychange', 'webkitvisibilitychange']) {
      document.addEventListener(type, (e) => e.stopImmediatePropagation(), true);
      window.addEventListener(type, (e) => e.stopImmediatePropagation(), true);
    }
    window.addEventListener('blur', (e) => e.stopImmediatePropagation(), true);
  }

  // ---------------------------------------------------------------------------
  // Tell the app when the video plays or pauses (drives the notification),
  // and let the notification buttons control the video.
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
    try { native() && native().playing(playing, videoTitle()); } catch (e) {}
  };
  for (const type of ['play', 'playing', 'pause', 'ended']) {
    document.addEventListener(type, () => setTimeout(report, 0), true);
  }
  setInterval(report, 1500);   // safety net if YouTube swallows the events

  window.__tubeLiteCmd = (cmd) => {
    const v = mainVideo();
    if (!v) return;
    if (cmd === 'play') v.play();
    else if (cmd === 'pause') v.pause();
    else if (cmd === 'toggle') (v.paused ? v.play() : v.pause());
  };

  // ---------------------------------------------------------------------------
  // First tap shows the controls, second tap plays or pauses.
  // While the controls are hidden (player has .ytp-autohide), the tap is
  // swallowed and turned into a mouse move, which makes YouTube show them.
  // ---------------------------------------------------------------------------
  if (cfg.tapShowsControls) {
    let swallowUntil = 0;
    const onTap = (e) => {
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
  }

  // ---------------------------------------------------------------------------
  // Hiding things.
  // ---------------------------------------------------------------------------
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
  let customRules = '';
  for (const raw of (cfg.customCss || '').split('\n')) {
    const line = raw.trim().replace(/^##/, '');
    if (!line || line.startsWith('!') || line.startsWith('//')) continue;
    if (line.includes('{')) customRules += line + '\n';
    else hide.push(line);
  }
  // A block of multi-line rules pasted at once also works.
  if ((cfg.customCss || '').includes('{') && !customRules.includes('}')) customRules = cfg.customCss;

  const css =
    (hide.length ? hide.map((s) => `${s} { display: none !important; }`).join('\n') : '') +
    '\n' + customRules;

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

  const refresh = () => { applyViewport(); addStyle(); };
  if (document.documentElement) addStyle();
  document.addEventListener('DOMContentLoaded', refresh);
  window.addEventListener('load', refresh);
  document.addEventListener('yt-navigate-finish', refresh);
  setInterval(applyViewport, 2000);
})();
