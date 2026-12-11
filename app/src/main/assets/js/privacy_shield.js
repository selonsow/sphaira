/* Sphaira Document-Start Privacy Shield (Anti-Fingerprinting, WebRTC Guard, Anti-Popup) */
(function() {
  if (window.__sphairaShieldReady) return;
  window.__sphairaShieldReady = true;

  var cfg = window.__sphairaShieldConfig || {
    antiFingerprint: true,
    blockWebRtc: true,
    blockPopups: true,
    blockBeacon: true
  };

  // 1. Global Privacy Control & Do Not Track
  try {
    Object.defineProperty(navigator, 'globalPrivacyControl', { get: function() { return true; }, configurable: true });
    Object.defineProperty(navigator, 'doNotTrack', { get: function() { return '1'; }, configurable: true });
  } catch (e) {}

  // 2. Anti-Fingerprinting (deterministic per-session subtle noise + hardware normalization)
  if (cfg.antiFingerprint) {
    try {
      Object.defineProperty(navigator, 'hardwareConcurrency', { get: function() { return 4; }, configurable: true });
      Object.defineProperty(navigator, 'deviceMemory', { get: function() { return 4; }, configurable: true });
      if (navigator.getBattery) {
        navigator.getBattery = function() {
          return Promise.resolve({ charging: true, chargingTime: 0, dischargingTime: Infinity, level: 1.0, addEventListener: function(){} });
        };
      }
      var seed = Math.floor(Math.random() * 7) + 1;
      var origToDataURL = HTMLCanvasElement.prototype.toDataURL;
      HTMLCanvasElement.prototype.toDataURL = function() {
        try {
          if (this.width > 0 && this.height > 0 && this.width <= 400 && this.height <= 400) {
            var ctx = this.getContext('2d');
            if (ctx) {
              var img = ctx.getImageData(0, 0, 1, 1);
              img.data[0] = (img.data[0] + seed) & 255;
              ctx.putImageData(img, 0, 0);
            }
          }
        } catch (err) {}
        return origToDataURL.apply(this, arguments);
      };
    } catch (e) {}
  }

  // 3. WebRTC IP Leak Guard
  if (cfg.blockWebRtc) {
    try {
      var noopRtc = function() {
        throw new DOMException('WebRTC disabled by Sphaira Privacy Shield', 'SecurityError');
      };
      if (window.RTCPeerConnection) window.RTCPeerConnection = noopRtc;
      if (window.webkitRTCPeerConnection) window.webkitRTCPeerConnection = noopRtc;
    } catch (e) {}
  }

  // 4. Tracker Beacon guard
  if (cfg.blockBeacon && navigator.sendBeacon) {
    try {
      var origBeacon = navigator.sendBeacon.bind(navigator);
      navigator.sendBeacon = function(url, data) {
        var u = String(url || '').toLowerCase();
        if (/analytics|telemetry|collect|pixel|beacon|doubleclick|facebook|tiktok|clarity|hotjar|mixpanel|sentry/.test(u)) {
          return true;
        }
        return origBeacon(url, data);
      };
    } catch (e) {}
  }

  // 5. Anti-Popup guard for non-user-gesture window.open
  if (cfg.blockPopups) {
    try {
      var origOpen = window.open;
      window.open = function(url) {
        if (!navigator.userActivation || !navigator.userActivation.isActive) {
          return null;
        }
        return origOpen.apply(window, arguments);
      };
    } catch (e) {}
  }
})();
