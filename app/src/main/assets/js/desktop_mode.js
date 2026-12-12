(function() {
  'use strict';
  try {
    if (window.__sphairaShieldBridge && typeof window.__sphairaShieldBridge.isDesktopMode === 'function') {
      if (!window.__sphairaShieldBridge.isDesktopMode()) return;
    }
  } catch (e) {}

  var DESKTOP_VIEWPORT = 'width=1280, user-scalable=yes';

  function enforceViewport() {
    var head = document.head || document.getElementsByTagName('head')[0];
    if (!head) return;
    var metas = document.querySelectorAll('meta[name="viewport"], meta[name="VIEWPORT"]');
    if (metas.length === 0) {
      var m = document.createElement('meta');
      m.name = 'viewport';
      m.content = DESKTOP_VIEWPORT;
      head.appendChild(m);
    } else {
      for (var i = 0; i < metas.length; i++) {
        if (metas[i].getAttribute('content') !== DESKTOP_VIEWPORT) {
          metas[i].setAttribute('content', DESKTOP_VIEWPORT);
        }
      }
    }
  }

  try {
    enforceViewport();
    if (!window.__sphairaDesktopObserver && window.MutationObserver) {
      var startObs = function() {
        var root = document.documentElement || document;
        if (!root || window.__sphairaDesktopObserver) return;
        var obs = new MutationObserver(function() {
          enforceViewport();
        });
        obs.observe(root, {
          childList: true,
          subtree: true,
          attributes: true,
          attributeFilter: ['content']
        });
        window.__sphairaDesktopObserver = obs;
        enforceViewport();
      };
      if (document.documentElement) {
        startObs();
      } else {
        document.addEventListener('DOMContentLoaded', startObs, { once: true });
      }
      document.addEventListener('DOMContentLoaded', enforceViewport, { once: true });
    }
  } catch (e) {}

  if (window.__sphairaDesktopSpoofed) return;
  window.__sphairaDesktopSpoofed = true;

  try {
    Object.defineProperty(navigator, 'platform', {
      get: function() { return 'Win32'; },
      configurable: true
    });
  } catch (e) {}

  try {
    Object.defineProperty(navigator, 'maxTouchPoints', {
      get: function() { return 0; },
      configurable: true
    });
  } catch (e) {}

  try {
    if (navigator.userAgentData) {
      var origUad = navigator.userAgentData;
      var desktopUad = {
        brands: origUad.brands || [{ brand: 'Chromium', version: '133' }],
        mobile: false,
        platform: 'Windows',
        getHighEntropyValues: function(hints) {
          return Promise.resolve({
            architecture: 'x86',
            bitness: '64',
            brands: origUad.brands || [{ brand: 'Chromium', version: '133' }],
            mobile: false,
            model: '',
            platform: 'Windows',
            platformVersion: '15.0.0',
            uaFullVersion: '133.0.0.0'
          });
        },
        toJSON: function() {
          return {
            brands: origUad.brands || [{ brand: 'Chromium', version: '133' }],
            mobile: false,
            platform: 'Windows'
          };
        }
      };
      Object.defineProperty(navigator, 'userAgentData', {
        get: function() { return desktopUad; },
        configurable: true
      });
    }
  } catch (e) {}

  try {
    if (window.screen && window.screen.width < 1024) {
      Object.defineProperty(window.screen, 'width', { get: function() { return 1280; }, configurable: true });
      Object.defineProperty(window.screen, 'availWidth', { get: function() { return 1280; }, configurable: true });
      Object.defineProperty(window.screen, 'height', { get: function() { return 800; }, configurable: true });
      Object.defineProperty(window.screen, 'availHeight', { get: function() { return 760; }, configurable: true });
    }
  } catch (e) {}
})();
