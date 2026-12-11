/* Sphaira Interactive Element Picker (Via-style) */
(function() {
  if (window.__sphairaPickerActive) return;
  window.__sphairaPickerActive = true;

  var selectedEl = null;
  var highlightBox = document.createElement('div');
  highlightBox.id = '__sphaira_picker_hl';
  highlightBox.style.cssText = 'position:fixed;pointer-events:none;z-index:2147483646;border:2px solid #ef4444;background:rgba(239,68,68,0.18);border-radius:6px;display:none;box-sizing:border-box;transition:all 80ms ease;';
  (document.body || document.documentElement).appendChild(highlightBox);

  function buildSelector(el) {
    if (!el || el === document.body || el === document.documentElement) return '';
    if (el.id && /^[a-zA-Z][\w-]{1,40}$/.test(el.id)) {
      return '#' + CSS.escape(el.id);
    }
    var tag = el.tagName.toLowerCase();
    var classes = Array.from(el.classList || []).filter(function(c) {
      return c && c.length <= 36 && !/^(active|show|open|hidden|visible|selected)$/.test(c);
    }).slice(0, 2);
    if (classes.length > 0) {
      return tag + '.' + classes.map(function(c) { return CSS.escape(c); }).join('.');
    }
    var parent = el.parentElement;
    if (!parent) return tag;
    var siblings = Array.from(parent.children).filter(function(ch) { return ch.tagName === el.tagName; });
    var idx = siblings.indexOf(el) + 1;
    var pSel = parent.id ? ('#' + CSS.escape(parent.id)) : parent.tagName.toLowerCase();
    return pSel + ' > ' + tag + ':nth-of-type(' + idx + ')';
  }

  function updateBox(el) {
    if (!el) { highlightBox.style.display = 'none'; return; }
    var r = el.getBoundingClientRect();
    highlightBox.style.left = r.left + 'px';
    highlightBox.style.top = r.top + 'px';
    highlightBox.style.width = r.width + 'px';
    highlightBox.style.height = r.height + 'px';
    highlightBox.style.display = 'block';
    var sel = buildSelector(el);
    if (window.sphairaPicker && typeof window.sphairaPicker.postMessage === 'function') {
      window.sphairaPicker.postMessage(JSON.stringify({ type: 'SELECTED', selector: sel, host: location.hostname }));
    }
  }

  function onClick(e) {
    if (!window.__sphairaPickerActive) return;
    if (e.target === highlightBox) return;
    e.preventDefault();
    e.stopPropagation();
    e.stopImmediatePropagation();
    selectedEl = e.target;
    updateBox(selectedEl);
  }

  document.addEventListener('click', onClick, true);

  window.__sphairaPickerParent = function() {
    if (selectedEl && selectedEl.parentElement && selectedEl.parentElement !== document.body && selectedEl.parentElement !== document.documentElement) {
      selectedEl = selectedEl.parentElement;
      updateBox(selectedEl);
    }
  };

  window.__sphairaPickerHide = function() {
    if (!selectedEl) return '';
    var sel = buildSelector(selectedEl);
    selectedEl.style.setProperty('display', 'none', 'important');
    window.__sphairaPickerStop();
    return sel;
  };

  window.__sphairaPickerStop = function() {
    window.__sphairaPickerActive = false;
    document.removeEventListener('click', onClick, true);
    if (highlightBox && highlightBox.parentNode) highlightBox.parentNode.removeChild(highlightBox);
    selectedEl = null;
  };
})();
