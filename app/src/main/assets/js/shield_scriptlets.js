/* Sphaira Shield Scriptlets v2 (Anti-Adblock Defuser, Popunder Killer, YouTube Ad Stripper, Cosmetic Healer) */
(function() {
  if (window.__sphairaScriptletsReady) return;
  window.__sphairaScriptletsReady = true;

  var cfg = window.__sphairaShieldConfig || {
    shieldsEnabled: true,
    blockAds: true,
    blockPopups: true,
    aggressive: false
  };
  if (!cfg.shieldsEnabled) return;

  var AD_POPUP_RE = /(popads\.net|popcash\.net|propellerads|adsterra|highperformanceformat|profitabledisplaynetwork|exoclick|juicyads|hilltopads|clickadu|trafficjunky|trafficstars|doubleclick\.net|googlesyndication|adnxs\.com|outbrain\.com|taboola\.com|mgid\.com|revcontent|admaven|monetag|onclickalgo|pushame|\/afu\.php|\/popunder|\/pop\.php|adclick\.)/i;

  // Helper callable from native Kotlin for instant style injection
  window.__sphairaApplyCosmeticCss = function(css) {
    try {
      if (!css) return;
      var s = document.getElementById('__sphaira_cosmetic');
      if (!s) {
        s = document.createElement('style');
        s.id = '__sphaira_cosmetic';
        (document.head || document.documentElement).appendChild(s);
      }
      s.textContent = css;
    } catch (e) {}
  };

  // 0. Native Shield Network-Abort Guard for fetch (including mode: "no-cors"), XHR & sendBeacon
  // Mirrors Chromium Brave/uBlock Origin ERR_BLOCKED_BY_CLIENT rejections cleanly in WebView.
  var resolveAbsUrl = function(raw) {
    try {
      if (!raw) return '';
      return new URL(String(raw), location.href).href;
    } catch (e) { return ''; }
  };

  var checkNativeBlock = function(rawUrl, hint) {
    try {
      var bridge = window.__sphairaShieldBridge;
      if (!bridge || typeof bridge.shouldBlockUrl !== 'function') return false;
      var abs = resolveAbsUrl(rawUrl);
      if (!abs || (abs.indexOf('http://') !== 0 && abs.indexOf('https://') !== 0)) return false;
      return !!bridge.shouldBlockUrl(abs, location.href, hint || 'xhr');
    } catch (e) { return false; }
  };

  if (cfg.blockAds && typeof window.fetch === 'function') {
    try {
      var origShieldFetch = window.fetch;
      window.fetch = function(input, init) {
        var reqUrl = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
        if (reqUrl && checkNativeBlock(reqUrl, 'xhr')) {
          return Promise.reject(new TypeError('Failed to fetch'));
        }
        return origShieldFetch.apply(this, arguments);
      };
    } catch (e) {}
  }

  if (cfg.blockAds && typeof XMLHttpRequest !== 'undefined') {
    try {
      var origXhrOpen = XMLHttpRequest.prototype.open;
      var origXhrSend = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.open = function(method, url) {
        this.__sphairaBlockedUrl = checkNativeBlock(url, 'xhr');
        return origXhrOpen.apply(this, arguments);
      };
      XMLHttpRequest.prototype.send = function() {
        if (this.__sphairaBlockedUrl) {
          var self = this;
          setTimeout(function() {
            try { self.dispatchEvent(new ProgressEvent('error')); } catch (e) {}
            try { self.dispatchEvent(new ProgressEvent('loadend')); } catch (e) {}
            if (typeof self.onerror === 'function') {
              try { self.onerror(new ProgressEvent('error')); } catch (e) {}
            }
          }, 0);
          return;
        }
        return origXhrSend.apply(this, arguments);
      };
    } catch (e) {}
  }

  if (cfg.blockAds && navigator && typeof navigator.sendBeacon === 'function') {
    try {
      var origShieldBeacon = navigator.sendBeacon.bind(navigator);
      navigator.sendBeacon = function(url, data) {
        if (checkNativeBlock(url, 'other')) return false;
        return origShieldBeacon(url, data);
      };
    } catch (e) {}
  }

  // 1. Anti-Adblock Defuser (neutralizes common bait/detector libraries without faking tracker globals)
  if (cfg.blockAds) {
    try {
      var defProp = function(obj, key, val) {
        try {
          Object.defineProperty(obj, key, {
            get: function() { return val; },
            set: function() {},
            configurable: true
          });
        } catch (e) {}
      };
      defProp(window, 'canRunAds', true);
      defProp(window, 'isAdBlockActive', false);
      defProp(window, 'adBlockDetected', false);
      defProp(window, 'adblockDetector', { init: function() {} });

      var fakeBab = {
        onDetected: function() { return fakeBab; },
        onNotDetected: function(fn) {
          if (typeof fn === 'function') { try { setTimeout(fn, 0); } catch (e) {} }
          return fakeBab;
        },
        on: function(detected, fn) {
          if (!detected && typeof fn === 'function') { try { setTimeout(fn, 0); } catch (e) {} }
          return fakeBab;
        },
        check: function() { return false; },
        emitEvent: function() { return fakeBab; },
        clearEvent: function() { return fakeBab; },
        setOption: function() { return fakeBab; }
      };
      defProp(window, 'blockAdBlock', fakeBab);
      defProp(window, 'fuckAdBlock', fakeBab);
      defProp(window, 'sniffAdBlock', fakeBab);
      defProp(window, 'BlockAdBlock', function() { return fakeBab; });
      defProp(window, 'FuckAdBlock', function() { return fakeBab; });
    } catch (e) {}
  }

  // 2. Popunder & Click-Hijack Killer
  if (cfg.blockPopups) {
    try {
      var origOpen = window.open;
      window.open = function(url, target, features) {
        var u = String(url || '');
        if (!navigator.userActivation || !navigator.userActivation.isActive) {
          return null;
        }
        if (u && AD_POPUP_RE.test(u)) {
          return null;
        }
        if (cfg.aggressive && (!u || u === 'about:blank') && target === '_blank') {
          return null;
        }
        return origOpen.apply(this, arguments);
      };

      var origAnchorClick = HTMLAnchorElement.prototype.click;
      HTMLAnchorElement.prototype.click = function() {
        try {
          var href = String(this.href || '');
          if (href && AD_POPUP_RE.test(href)) {
            return;
          }
          if (this.target === '_blank' && (!navigator.userActivation || !navigator.userActivation.isActive)) {
            return;
          }
        } catch (e) {}
        return origAnchorClick.apply(this, arguments);
      };

      document.addEventListener('click', function(ev) {
        try {
          var el = ev.target;
          if (!el || !el.closest) return;
          var a = el.closest('a[href]');
          if (a && AD_POPUP_RE.test(String(a.href || ''))) {
            ev.preventDefault();
            ev.stopImmediatePropagation();
          }
        } catch (e) {}
      }, true);
    } catch (e) {}
  }

  // 3. YouTube Mobile / Web Ad Neutralizer (only active on youtube.com)
  var host = (location.hostname || '').toLowerCase();
  if (cfg.blockAds && (host === 'youtube.com' || host.endsWith('.youtube.com'))) {
    try {
      var pruneYtObj = function(obj) {
        if (!obj || typeof obj !== 'object') return obj;
        try {
          if ('adPlacements' in obj) obj.adPlacements = [];
          if ('playerAds' in obj) obj.playerAds = [];
          if ('adSlots' in obj) obj.adSlots = [];
          if ('adBreakHeartbeatParams' in obj) delete obj.adBreakHeartbeatParams;
          if (obj.playerResponse && typeof obj.playerResponse === 'object') {
            pruneYtObj(obj.playerResponse);
          }
        } catch (e) {}
        return obj;
      };

      var origJsonParse = JSON.parse;
      JSON.parse = function() {
        var res = origJsonParse.apply(this, arguments);
        return pruneYtObj(res);
      };

      if (window.Response && Response.prototype && Response.prototype.json) {
        var origResJson = Response.prototype.json;
        Response.prototype.json = function() {
          return origResJson.apply(this, arguments).then(function(data) {
            return pruneYtObj(data);
          });
        };
      }

      var ytPlayerVal;
      try {
        Object.defineProperty(window, 'ytInitialPlayerResponse', {
          configurable: true,
          get: function() { return ytPlayerVal; },
          set: function(v) { ytPlayerVal = pruneYtObj(v); }
        });
      } catch (e) {}

      var skipYtAd = function() {
        try {
          var player = document.querySelector('.html5-video-player');
          var video = document.querySelector('video.html5-main-video, video');
          if (player && player.classList.contains('ad-showing') && video) {
            video.muted = true;
            if (isFinite(video.duration) && video.duration > 0) {
              video.currentTime = video.duration;
            }
          }
          var skipBtn = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, .ytp-ad-overlay-close-button');
          if (skipBtn) skipBtn.click();
        } catch (e) {}
      };
      setInterval(skipYtAd, 600);
    } catch (e) {}
  }

  // 4. Dynamic Cosmetic & Click-Overlay Healer (Flash/Banner collapse, invisible overlay removal, scroll unlock)
  if (cfg.blockAds) {
    var scheduled = false;
    var healDom = function() {
      scheduled = false;
      try {
        // Collapse obsolete/ad Flash <object> and <embed> containers (Android has no Flash)
        var flashNodes = document.querySelectorAll('object[type="application/x-shockwave-flash"], embed[type="application/x-shockwave-flash"]');
        for (var i = 0; i < flashNodes.length; i++) {
          var n = flashNodes[i];
          n.style.setProperty('display', 'none', 'important');
          n.style.setProperty('width', '0px', 'important');
          n.style.setProperty('height', '0px', 'important');
          n.remove();
        }

        // Remove invisible full-screen click-hijack overlays (common on streaming/download sites)
        if (cfg.blockPopups && document.body) {
          var vw = window.innerWidth || 360;
          var vh = window.innerHeight || 640;
          var fixed = document.querySelectorAll('div[style*="z-index"], a[style*="z-index"]');
          for (var j = 0; j < fixed.length; j++) {
            var el = fixed[j];
            if (el.id && el.id.indexOf('__sphaira') === 0) continue;
            var cs = getComputedStyle(el);
            if (cs.position !== 'fixed') continue;
            var zi = parseInt(cs.zIndex, 10) || 0;
            if (zi < 9999) continue;
            var rect = el.getBoundingClientRect();
            var coversScreen = rect.width >= vw * 0.75 && rect.height >= vh * 0.75;
            if (coversScreen && (parseFloat(cs.opacity) === 0 || (cs.backgroundColor === 'rgba(0, 0, 0, 0)' && !el.textContent.trim()))) {
              el.remove();
            }
          }
        }
      } catch (e) {}
    };

    var scheduleHeal = function() {
      if (scheduled) return;
      scheduled = true;
      if (typeof requestAnimationFrame === 'function') {
        requestAnimationFrame(healDom);
      } else {
        setTimeout(healDom, 50);
      }
    };

    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', scheduleHeal, { once: true });
    } else {
      scheduleHeal();
    }
    window.addEventListener('load', scheduleHeal, { once: true });

    try {
      var mo = new MutationObserver(scheduleHeal);
      var startObserve = function() {
        var target = document.documentElement || document.body;
        if (target) mo.observe(target, { childList: true, subtree: true });
      };
      startObserve();
    } catch (e) {}
  }
})();
