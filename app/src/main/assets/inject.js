// Tube Lite: runs on www.youtube.com before YouTube's own scripts.
// Each block is one tweak. Selectors follow YouTube's class names, which change
// now and then: when something stops being hidden, that list is the place to fix.
(() => {
  if (window.__tubeLiteLoaded) return;
  window.__tubeLiteLoaded = true;

  // ---------------------------------------------------------------------------
  // Tweak 5: background play. YouTube pauses when the page says it is hidden,
  // so the page always says it is visible.
  // ---------------------------------------------------------------------------
  try {
    Object.defineProperty(document, 'hidden', { get: () => false, configurable: true });
    Object.defineProperty(document, 'webkitHidden', { get: () => false, configurable: true });
    Object.defineProperty(document, 'visibilityState', { get: () => 'visible', configurable: true });
    Object.defineProperty(document, 'webkitVisibilityState', { get: () => 'visible', configurable: true });
  } catch (e) { /* already defined */ }
  document.addEventListener('visibilitychange', (e) => e.stopImmediatePropagation(), true);
  document.addEventListener('webkitvisibilitychange', (e) => e.stopImmediatePropagation(), true);

  // ---------------------------------------------------------------------------
  // Tweak 6: tell the app when a video plays or pauses (drives the notification),
  // and let the notification buttons control the video.
  // ---------------------------------------------------------------------------
  const mainVideo = () =>
    document.querySelector('#movie_player video.html5-main-video') || document.querySelector('video');

  const videoTitle = () => (document.title || '').replace(/^\(\d+\)\s*/, '').replace(/\s*-\s*YouTube\s*$/, '');

  const report = (isPlaying) => {
    try {
      if (window.TubeLiteNative) window.TubeLiteNative.playing(isPlaying, videoTitle());
    } catch (e) { /* bridge missing in iframes */ }
  };

  for (const type of ['play', 'playing']) {
    document.addEventListener(type, (e) => { if (e.target === mainVideo()) report(true); }, true);
  }
  for (const type of ['pause', 'ended']) {
    document.addEventListener(type, (e) => { if (e.target === mainVideo()) report(false); }, true);
  }

  window.__tubeLiteCmd = (cmd) => {
    const v = mainVideo();
    if (!v) return;
    if (cmd === 'play') v.play();
    else if (cmd === 'pause') v.pause();
    else if (cmd === 'toggle') (v.paused ? v.play() : v.pause());
  };

  // ---------------------------------------------------------------------------
  // Tweak 8: first tap shows the controls, second tap plays or pauses.
  // While the controls are hidden (player has .ytp-autohide), the tap is swallowed
  // and turned into a mouse move, which is what makes desktop YouTube show them.
  // If taps still pause the video, YouTube is listening to another event:
  // add 'pointerup' and 'mouseup' to the list below.
  // ---------------------------------------------------------------------------
  const TAP_EVENTS = ['click'];
  for (const type of TAP_EVENTS) {
    document.addEventListener(type, (e) => {
      const player = e.target.closest && e.target.closest('#movie_player');
      if (!player) return;
      if (e.target.closest('.ytp-chrome-bottom, .ytp-chrome-top, .ytp-ce-element, button, a')) return;
      if (player.classList.contains('ytp-autohide')) {
        e.stopImmediatePropagation();
        e.preventDefault();
        player.dispatchEvent(new MouseEvent('mousemove', {
          bubbles: true, clientX: e.clientX, clientY: e.clientY,
        }));
      }
    }, true);
  }

  // ---------------------------------------------------------------------------
  // Tweak 7: hide what you don't want, plus room for the control bar.
  // Paste your Brave cosmetic filter selectors into HIDE as well.
  // ---------------------------------------------------------------------------
  const HIDE = [
    // End screen cards and the end-of-video grid
    '.ytp-ce-element',
    '.ytp-endscreen-content',
    '.html5-endscreen',
    // Info cards
    '.ytp-cards-teaser',
    '.ytp-cards-button',
    // Pause overlay ("More videos" strip when paused)
    '.ytp-pause-overlay',
    // Shorts shelves on home, search and watch pages
    'ytd-reel-shelf-renderer',
    'ytd-rich-shelf-renderer[is-shorts]',
    'ytd-rich-section-renderer:has(ytd-rich-shelf-renderer[is-shorts])',
    // Control bar: player buttons you likely don't need on a phone, to stop the
    // control bar folding behind the ">" arrow in portrait
    '.ytp-miniplayer-button',
    '.ytp-size-button',
    '.ytp-remote-button',
    '.ytp-pip-button',
  ];

  const css = `${HIDE.join(',\n')} { display: none !important; }`;

  const addStyle = () => {
    if (document.getElementById('tube-lite-style')) return;
    const style = document.createElement('style');
    style.id = 'tube-lite-style';
    style.textContent = css;
    (document.head || document.documentElement).appendChild(style);
  };
  if (document.documentElement) addStyle();
  document.addEventListener('DOMContentLoaded', addStyle);
})();
