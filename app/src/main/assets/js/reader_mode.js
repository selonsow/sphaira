/* Sphaira Lightweight Reader Mode Extractor */
(function() {
  if (window.__sphairaReaderOn) {
    location.reload();
    return;
  }
  var root = document.querySelector('article, main, [role="main"], .post-content, .article-content, .entry-content') || document.body;
  var title = (document.querySelector('h1') && document.querySelector('h1').innerText) || document.title || '';
  var blocks = Array.from(root.querySelectorAll('p, h2, h3, blockquote, pre, li, img'))
    .filter(function(el) {
      if (el.tagName === 'IMG') return el.naturalWidth > 180;
      return (el.innerText || '').trim().length > 24;
    })
    .slice(0, 120);

  if (blocks.length === 0) return;

  var html = '<meta name="viewport" content="width=device-width,initial-scale=1">' +
    '<style>' +
    'body{margin:0;padding:24px 20px 80px;background:#0e0e12;color:#e4e4e7;font-family:-apple-system,Inter,sans-serif;line-height:1.75;font-size:17px;max-width:680px;margin-inline:auto;}' +
    'h1{font-size:24px;line-height:1.3;color:#fafafa;margin:0 0 18px;}' +
    'h2,h3{color:#f4f4f5;margin-top:24px;}' +
    'p{margin:0 0 16px;}' +
    'img{max-width:100%;height:auto;border-radius:12px;margin:16px 0;}' +
    'blockquote{border-left:3px solid #10b981;margin:16px 0;padding:4px 14px;color:#a1a1aa;}' +
    'pre{background:#18181b;padding:12px;border-radius:10px;overflow-x:auto;font-size:13px;}' +
    '.sph-meta{font-size:12px;color:#71717a;margin-bottom:20px;padding-bottom:12px;border-bottom:1px solid #27272a;}' +
    '</style>' +
    '<div class="sph-meta">Mode Baca · ' + location.hostname + '</div>' +
    '<h1>' + title.replace(/</g, '&lt;') + '</h1>';

  blocks.forEach(function(el) {
    if (el.tagName === 'IMG') {
      html += '<img src="' + el.src + '" />';
    } else {
      var tag = el.tagName.toLowerCase();
      html += '<' + tag + '>' + el.innerText.replace(/</g, '&lt;') + '</' + tag + '>';
    }
  });

  document.documentElement.innerHTML = '<html><head><title>' + title.replace(/</g, '&lt;') + '</title></head><body>' + html + '</body></html>';
  window.__sphairaReaderOn = true;
})();
