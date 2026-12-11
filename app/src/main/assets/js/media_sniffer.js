/* Sphaira Native Filger Media Sniffer (Non-destructive fetch/XHR/DOM observer) */
(function() {
  if (window.__sphairaMediaSnifferReady) return;
  window.__sphairaMediaSnifferReady = true;

  var seen = Object.create(null);

  function postItem(item) {
    try {
      if (!item || !item.url) return;
      var u = String(item.url).trim();
      if (!/^https?:\/\//i.test(u)) return;
      if (seen[u]) return;
      seen[u] = 1;
      if (window.sphairaMedia && typeof window.sphairaMedia.postMessage === 'function') {
        window.sphairaMedia.postMessage(JSON.stringify(item));
      }
    } catch (e) {}
  }

  function resolveAbs(raw) {
    try {
      if (!raw || typeof raw !== 'string') return '';
      var t = raw.trim();
      if (!t || t.indexOf('blob:') === 0 || t.indexOf('data:') === 0 || t.indexOf('javascript:') === 0) return '';
      var u = new URL(t, location.href);
      return (u.protocol === 'http:' || u.protocol === 'https:') ? u.href : '';
    } catch (e) { return ''; }
  }

  function isInterestingMimeOrUrl(url, ct) {
    var lct = String(ct || '').toLowerCase().split(';')[0].trim();
    var lu = String(url || '').toLowerCase();
    if (lct.indexOf('mpegurl') >= 0 || lct === 'application/dash+xml') return true;
    if (lct.indexOf('video/') === 0 || lct.indexOf('audio/') === 0) return true;
    if (lct === 'text/vtt' || lct === 'text/x-ssa' || lct === 'text/x-ass' || lct === 'application/x-subrip' || lct === 'text/srt') return true;
    if (/\.(m3u8|mpd|mp4|mkv|webm|mov|m4v|mp3|m4a|flac|ogg|opus|ass|ssa|vtt|srt)(\?|#|$)/i.test(lu)) return true;
    return false;
  }

  // Non-destructive fetch hook
  if (typeof window.fetch === 'function') {
    var origFetch = window.fetch;
    window.fetch = function(input, init) {
      var reqUrl = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
      var absReq = resolveAbs(reqUrl);
      var p = origFetch.apply(this, arguments);
      try {
        p.then(function(res) {
          try {
            if (!res || res.status < 200 || res.status >= 300) return;
            var finalUrl = resolveAbs(res.url || absReq);
            var ct = res.headers ? (res.headers.get('content-type') || '') : '';
            if (finalUrl && isInterestingMimeOrUrl(finalUrl, ct)) {
              postItem({
                type: 'MEDIA',
                url: finalUrl,
                contentType: ct,
                contentLength: res.headers ? (res.headers.get('content-length') || '') : '',
                contentRange: res.headers ? (res.headers.get('content-range') || '') : '',
                contentDisposition: res.headers ? (res.headers.get('content-disposition') || '') : '',
                referer: location.href,
                source: 'fetch'
              });
            }
          } catch (e) {}
        }, function(){});
      } catch (e) {}
      return p;
    };
  }

  // Non-destructive XHR hook
  if (typeof XMLHttpRequest !== 'undefined') {
    var origOpen = XMLHttpRequest.prototype.open;
    var origSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function(method, url) {
      this.__sphUrl = resolveAbs(url);
      return origOpen.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function() {
      this.addEventListener('readystatechange', function() {
        try {
          if (this.readyState === 2 || this.readyState === 4) {
            if (this.status >= 200 && this.status < 300) {
              var finalUrl = resolveAbs(this.responseURL || this.__sphUrl);
              var ct = this.getResponseHeader('content-type') || '';
              if (finalUrl && isInterestingMimeOrUrl(finalUrl, ct)) {
                postItem({
                  type: 'MEDIA',
                  url: finalUrl,
                  contentType: ct,
                  contentLength: this.getResponseHeader('content-length') || '',
                  contentRange: this.getResponseHeader('content-range') || '',
                  contentDisposition: this.getResponseHeader('content-disposition') || '',
                  referer: location.href,
                  source: 'xhr'
                });
              }
            }
          }
        } catch (e) {}
      });
      return origSend.apply(this, arguments);
    };
  }

  // DOM scanner (<video>, <audio>, <source>, <track>)
  function scanDom() {
    try {
      document.querySelectorAll('video').forEach(function(v) {
        var u = resolveAbs(v.currentSrc || v.src);
        if (u) postItem({ type: 'MEDIA', url: u, category: 'video', referer: location.href, source: 'dom' });
        v.querySelectorAll('source').forEach(function(s) {
          var su = resolveAbs(s.src);
          if (su) postItem({ type: 'MEDIA', url: su, category: 'video', contentType: s.type || '', referer: location.href, source: 'dom' });
        });
        v.querySelectorAll('track').forEach(function(t) {
          var kind = (t.kind || '').toLowerCase();
          if (!kind || kind === 'subtitles' || kind === 'captions') {
            var tu = resolveAbs(t.src);
            if (tu) postItem({ type: 'MEDIA', url: tu, category: 'subtitle', lang: t.srclang || '', label: t.label || '', referer: location.href, source: 'dom' });
          }
        });
      });
      document.querySelectorAll('audio').forEach(function(a) {
        var u = resolveAbs(a.currentSrc || a.src);
        if (u) postItem({ type: 'MEDIA', url: u, category: 'audio', referer: location.href, source: 'dom' });
      });
    } catch (e) {}
  }

  window.__sphairaScanDomMedia = function() {
    seen = Object.create(null);
    scanDom();
  };

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', scanDom);
  } else {
    scanDom();
  }
  setTimeout(scanDom, 2200);
})();
