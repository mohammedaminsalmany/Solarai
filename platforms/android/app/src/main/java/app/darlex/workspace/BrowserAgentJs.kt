package app.darlex.workspace

import org.json.JSONArray
import org.json.JSONObject

/**
 * Solar 2.10.0 — pure JavaScript snippet builder injected into the Solar Browser WebView.
 *
 * Every snippet is a self-contained expression returning a plain string (evaluateJavascript
 * delivers it to the Kotlin callback as a JSON-encoded string):
 *  - [snapshotScript] returns one deep semantic JSON snapshot (up to 12,000 chars once formatted):
 *    URL, title, challenge markers, OpenGraph + JSON-LD (`application/ld+json` Product / Offer /
 *    Review / Article / SocialMediaPosting), active overlays / cookie banners with their buttons,
 *    visible text, product cards (title, price, rating, seller, shipping, availability, link),
 *    social posts (text, time, author, link) and numbered interactive elements from the main
 *    document AND open Shadow DOM roots tagged with data-solar-id="e1…" (tag, role, type,
 *    aria-label / placeholder, name, autocomplete, data-testid, disabled/checked, sensitive,
 *    in-overlay). Password / sensitive inputs NEVER carry a value, and input values are never
 *    read at all.
 *  - [clickScript] clicks an element by data-solar-id with pointer + mouse event dispatch for
 *    React / Vue / Next.js SPAs and routes target="_blank" links inside the same WebView.
 *  - [typeScript] / [multiTypeScript] fill fields through the native value setter and fire
 *    input/change events, optionally submitting the form.
 *  - [selectScript] picks an option in a native <select> (sort / filter controls).
 *  - [pressKeyScript] dispatches Enter, Escape, ArrowDown, PageDown, Tab, etc.
 *  - [scrollScript] scrolls the page down/up/top/bottom.
 *  - [dismissPopupScript] finds and clicks cookie consent / "Accept" / "Reject non-essential" /
 *    "No thanks" / close buttons on overlays without bothering the user.
 */
object BrowserAgentJs {

    private const val SNAPSHOT_TEMPLATE = """
(function(){
  try {
    var out = {url: String(location.href || ''), title: String(document.title || ''), challenge: '', text: [], products: [], posts: [], elements: [], overlays: [], meta: []};
    function clean(s){ return String(s || '').replace(/\s+/g, ' ').trim(); }
    function visible(el){
      try {
        if (!el) return false;
        var r = el.getBoundingClientRect();
        if (r.width <= 0 || r.height <= 0) return false;
        var st = window.getComputedStyle(el);
        if (st && (st.visibility === 'hidden' || st.display === 'none' || st.opacity === '0')) return false;
        return true;
      } catch (e) { return false; }
    }
    var body = document.body ? String(document.body.innerText || document.body.textContent || '') : '';
    try {
      var stale = document.querySelectorAll('[data-solar-id]');
      for (var si = 0; si < stale.length; si++) stale[si].removeAttribute('data-solar-id');
    } catch (e0) {}
    var low = body.toLowerCase();
    var titleLow = String(document.title || '').toLowerCase();
    var probe = low + ' ' + titleLow;
    var markers = [
      ['press & hold', 'press_hold'],
      ['press and hold', 'press_hold'],
      ['verify you are human', 'captcha'],
      ['are you a robot', 'captcha'],
      ['i am not a robot', 'captcha'],
      ['i\'m not a robot', 'captcha'],
      ['recaptcha', 'captcha'],
      ['hcaptcha', 'captcha'],
      ['enter the characters you see', 'captcha'],
      ['type the characters you see', 'captcha'],
      ['captcha', 'captcha'],
      ['just a moment', 'challenge'],
      ['checking your browser', 'challenge'],
      ['unusual traffic', 'challenge'],
      ['security verification', 'challenge'],
      ['attention required', 'challenge'],
      ['access denied', 'challenge'],
      ['sign in to continue', 'login_wall'],
      ['log in to continue', 'login_wall'],
      ['sign in to view', 'login_wall'],
      ['log in to view', 'login_wall']
    ];
    for (var mi = 0; mi < markers.length; mi++) {
      if (probe.indexOf(markers[mi][0]) !== -1) { out.challenge = markers[mi][1]; break; }
    }
    var lines = body.split(/\n+/);
    var seen = {};
    for (var li = 0; li < lines.length && out.text.length < 36; li++) {
      var line = clean(lines[li]);
      if (line.length < 2) continue;
      if (line.length > 220) line = line.slice(0, 220);
      if (seen[line]) continue;
      seen[line] = 1;
      out.text.push(line);
    }
    function metaProp(p){
      try {
        var m = document.querySelector('meta[property="' + p + '"]') || document.querySelector('meta[name="' + p + '"]');
        return m ? clean(m.getAttribute('content') || '') : '';
      } catch (e) { return ''; }
    }
    var og = [['og:title', metaProp('og:title')], ['og:description', metaProp('og:description')], ['og:site_name', metaProp('og:site_name')], ['og:url', metaProp('og:url')], ['product:price:amount', metaProp('product:price:amount')], ['product:price:currency', metaProp('product:price:currency')], ['article:published_time', metaProp('article:published_time')]];
    for (var gi = 0; gi < og.length; gi++) { if (og[gi][1]) out.meta.push(og[gi][0] + '=' + og[gi][1].slice(0, 140)); }
    // ---- JSON-LD structured data (Product / Offer / Review / Article / SocialMediaPosting) ----
    var ldProducts = [], ldPosts = [], ldTypes = {};
    try {
      var ldNodes = document.querySelectorAll('script[type="application/ld+json"]');
      function ldWalk(node, depth) {
        if (!node || depth > 4) return;
        if (Array.isArray(node)) { for (var i = 0; i < node.length; i++) ldWalk(node[i], depth + 1); return; }
        if (typeof node !== 'object') return;
        var t = node['@type'];
        var tl = [];
        if (typeof t === 'string') tl = [t.toLowerCase()];
        else if (Array.isArray(t)) { for (var ti = 0; ti < t.length; ti++) tl.push(String(t[ti]).toLowerCase()); }
        var isProduct = false, isPost = false;
        for (var hi = 0; hi < tl.length; hi++) {
          if (tl[hi].indexOf('product') !== -1) isProduct = true;
          if (tl[hi].indexOf('article') !== -1 || tl[hi].indexOf('posting') !== -1 || tl[hi].indexOf('blogpost') !== -1) isPost = true;
        }
        if (isProduct) {
          ldTypes['Product'] = (ldTypes['Product'] || 0) + 1;
          var price = '', cur = '', avail = '', seller = '', ship = '';
          function readOffer(o, d2) {
            if (!o || d2 > 4) return;
            if (Array.isArray(o)) { for (var k = 0; k < o.length; k++) readOffer(o[k], d2 + 1); return; }
            if (typeof o === 'string') { try { o = JSON.parse(o); } catch (e1) { return; } }
            if (typeof o !== 'object') return;
            if (!price && (o.price || o.lowPrice)) price = String(o.price || o.lowPrice);
            if (!cur && o.priceCurrency) cur = String(o.priceCurrency);
            if (!avail && o.availability) avail = String(o.availability);
            if (!seller && o.seller) seller = (typeof o.seller === 'string') ? o.seller : String(o.seller.name || '');
            if (!ship && o.shippingDetails) ship = (typeof o.shippingDetails === 'string') ? o.shippingDetails : String(o.shippingDetails.name || o.shippingDetails.deliveryTime || '');
            if (o.offers) readOffer(o.offers, d2 + 1);
          }
          readOffer(node.offers, 0);
          var rating = '';
          var ar = node.aggregateRating;
          if (ar) rating = (ar.ratingValue ? String(ar.ratingValue) : '') + (ar.reviewCount ? ' (' + ar.reviewCount + ' reviews)' : '');
          var pUrl = (typeof node.url === 'string') ? node.url : '';
          ldProducts.push({title: clean(node.name || '').slice(0, 140), price: (price ? ((cur ? cur + ' ' : '') + price) : '').slice(0, 40), rating: clean(rating).slice(0, 30), href: clean(pUrl).slice(0, 300), seller: clean(seller).slice(0, 60), shipping: clean(ship).slice(0, 60), availability: clean(avail).slice(0, 40)});
        }
        if (isPost) {
          ldTypes['Post'] = (ldTypes['Post'] || 0) + 1;
          var author = node.author;
          var an = '';
          if (author) { if (Array.isArray(author)) an = author.length ? String(author[0].name || author[0] || '') : ''; else if (typeof author === 'string') an = author; else an = String(author.name || ''); }
          var pbody = node.articleBody || node.text || node.headline || node.description || '';
          var purl = (typeof node.url === 'string') ? node.url : '';
          if (!purl && node.mainEntityOfPage) purl = (typeof node.mainEntityOfPage === 'string') ? node.mainEntityOfPage : String(node.mainEntityOfPage['@id'] || '');
          ldPosts.push({text: clean(pbody).slice(0, 320), time: clean(node.datePublished || node.dateCreated || '').slice(0, 48), href: clean(purl).slice(0, 300), author: clean(an).slice(0, 40)});
        }
        var walkKeys = ['@graph', 'mainEntity', 'itemListElement', 'item', 'hasPart'];
        for (var ki = 0; ki < walkKeys.length; ki++) { if (node[walkKeys[ki]]) ldWalk(node[walkKeys[ki]], depth + 1); }
      }
      for (var lj = 0; lj < ldNodes.length && lj < 12; lj++) {
        var ldText = String(ldNodes[lj].textContent || '').trim();
        if (!ldText || ldText.length > 200000) continue;
        try { ldWalk(JSON.parse(ldText), 0); } catch (e2) {}
      }
    } catch (e3) {}
    var ldKeys = Object.keys(ldTypes);
    if (ldKeys.length) {
      var ldLine = 'json-ld:';
      for (var lk = 0; lk < ldKeys.length; lk++) ldLine += ' ' + ldKeys[lk] + ' x' + ldTypes[ldKeys[lk]];
      out.meta.push(ldLine);
    }
    // ---- open overlays / cookie banners with their actionable buttons ----
    var ovSel = ['[id*="cookie" i]', '[class*="cookie" i]', '[id*="consent" i]', '[class*="consent" i]', '[role="dialog"]', '[aria-modal="true"]', '[class*="modal" i]', '[class*="popup" i]', '[class*="overlay" i]', '[class*="banner" i]'];
    var ovRe = /(cookie|consent|privacy|newsletter|subscribe|accept|agree|allow all|got it|no thanks|reject|dismiss|not now)/i;
    var ovBtnRe = /^(accept( all)?( cookies)?|agree( to all)?|allow( all)?( cookies)?|ok(ay)?|got it|i understand|continue|reject( all)?( non-essential)?|decline( all)?|no thanks|not now|close|dismiss|×|✕|✖)$/i;
    var ovSeen = {};
    for (var os = 0; os < ovSel.length && out.overlays.length < 3; os++) {
      var ovNodes = [];
      try { ovNodes = document.querySelectorAll(ovSel[os]); } catch (e4) { ovNodes = []; }
      for (var on = 0; on < ovNodes.length && out.overlays.length < 3; on++) {
        var n = ovNodes[on];
        if (!visible(n)) continue;
        var nt = clean(n.innerText || n.textContent || '');
        if (nt.length < 6 || nt.length > 400) continue;
        if (!ovRe.test(nt)) continue;
        var okey = nt.slice(0, 60);
        if (ovSeen[okey]) continue;
        var obtn = [];
        try {
          var bcss = n.querySelectorAll('button, a, [role="button"], input[type="button"], input[type="submit"], [aria-label*="close" i], [aria-label*="dismiss" i]');
          for (var bi = 0; bi < bcss.length && obtn.length < 6; bi++) {
            var be = bcss[bi];
            if (!visible(be)) continue;
            var bl = clean(be.innerText || be.getAttribute('aria-label') || be.getAttribute('title') || be.getAttribute('value') || '');
            if (bl && bl.length <= 40 && ovBtnRe.test(bl)) obtn.push(bl);
          }
        } catch (e5) {}
        if (!obtn.length) continue;
        ovSeen[okey] = 1;
        out.overlays.push({text: nt.slice(0, 120), buttons: obtn});
      }
    }
    // ---- product cards ----
    var priceRe = /(?:US\s*\$|\$|£|€|CAD\s*\$|AED\s*)\s?\d[\d,]*(?:\.\d{1,2})?/;
    var psel = '[data-component-type="s-search-result"], [data-asin], li.s-result-item, [data-testid*="product"], [class*="product-card"], [class*="ProductCard"], [class*="product_tile"], [class*="product-item"], [class*="search-result"]';
    var pnodes = [];
    try { pnodes = document.querySelectorAll(psel); } catch (e) { pnodes = []; }
    var seenP = {};
    var products = [];
    for (var pi = 0; pi < pnodes.length && products.length < 10; pi++) {
      var pn = pnodes[pi];
      if (!visible(pn)) continue;
      var ptxt = clean(pn.innerText || pn.textContent || '');
      if (ptxt.length < 4) continue;
      if (seenP[ptxt.slice(0, 80)]) continue;
      var pprice = '';
      var pm = ptxt.match(priceRe);
      if (pm) pprice = clean(pm[0]);
      if (!pprice) continue;
      var ptitle = '';
      try {
        var te = pn.querySelector('h1, h2, h3, [class*="title"], [data-testid*="title"], a[title], img[alt]');
        if (te) ptitle = clean(te.getAttribute('title') || te.getAttribute('alt') || te.innerText || te.textContent || '');
      } catch (e) {}
      if (!ptitle) ptitle = ptxt.replace(priceRe, '').slice(0, 120);
      var pRating = '';
      try {
        var re = pn.querySelector('[aria-label*="star"], [aria-label*="out of"], [class*="rating"], [class*="Rating"]');
        if (re) pRating = clean(re.getAttribute('aria-label') || re.innerText || '');
      } catch (e) {}
      var pSeller = '', pShip = '';
      try {
        var se = pn.querySelector('[class*="seller"], [data-testid*="seller"], [class*="merchant"], [class*="sold-by"], [class*="soldBy"]');
        if (se) pSeller = clean(se.innerText || se.textContent || '');
      } catch (e) {}
      try {
        var she = pn.querySelector('[class*="shipping"], [data-testid*="shipping"], [class*="delivery"], [class*="deliveryOption"]');
        if (she) pShip = clean(she.innerText || she.textContent || '');
      } catch (e) {}
      var pHref = '';
      try {
        var la = pn.tagName === 'A' ? pn : pn.querySelector('a[href]');
        if (la) pHref = String(la.href || la.getAttribute('href') || '');
      } catch (e) {}
      seenP[ptxt.slice(0, 80)] = 1;
      products.push({title: ptitle.slice(0, 140), price: pprice.slice(0, 40), rating: pRating.slice(0, 30), href: pHref.slice(0, 300), seller: pSeller.slice(0, 60), shipping: pShip.slice(0, 60), availability: ''});
    }
    var mergedP = [];
    for (var mp1 = 0; mp1 < ldProducts.length && mergedP.length < 12; mp1++) {
      var c1 = ldProducts[mp1];
      if (!c1.title && !c1.price) continue;
      mergedP.push(c1);
    }
    for (var mp2 = 0; mp2 < products.length && mergedP.length < 12; mp2++) {
      var c2 = products[mp2];
      var dup2 = false;
      for (var dp = 0; dp < mergedP.length; dp++) {
        var tA = String(mergedP[dp].title || '').toLowerCase().slice(0, 24);
        var tB = String(c2.title || '').toLowerCase().slice(0, 24);
        if (tA && tB && (tA.indexOf(tB) !== -1 || tB.indexOf(tA) !== -1)) { dup2 = true; break; }
      }
      if (!dup2) mergedP.push(c2);
    }
    out.products = mergedP;
    // ---- social posts ----
    var postSel = 'article, [data-testid="tweet"], [data-testid="post-container"], [data-testid="tweetText"], [role="article"], [data-testid="post"], [class*="Post"], [class*="post"]';
    var posts = [];
    try { posts = document.querySelectorAll(postSel); } catch (e) { posts = []; }
    var seenQ = {};
    for (var qi = 0; qi < posts.length && out.posts.length < 8; qi++) {
      var qn = posts[qi];
      if (!visible(qn)) continue;
      var qtxt = clean(qn.innerText || qn.textContent || '');
      if (qtxt.length < 3) continue;
      var qKey = qtxt.slice(0, 80);
      if (seenQ[qKey]) continue;
      seenQ[qKey] = 1;
      var qtime = '';
      try {
        var tm = qn.querySelector('time');
        if (tm) qtime = clean(tm.getAttribute('datetime') || tm.innerText || '');
      } catch (e) {}
      var qauthor = '';
      try {
        var ua = qn.querySelector('[data-testid="User-Name"], [class*="author"], [class*="user"], [rel="author"]');
        if (ua) qauthor = clean(ua.innerText || ua.textContent || '');
        if (qauthor) qauthor = qauthor.split(/\n+/)[0].slice(0, 40);
      } catch (e) {}
      var qhref = '';
      try {
        var ta = qn.querySelector('a[href*="/status/"], a[href*="/p/"], a[href*="/comments/"], a[href*="/comments/"], a[href]');
        if (ta) qhref = String(ta.href || '');
      } catch (e) {}
      out.posts.push({text: qtxt.slice(0, 320), time: qtime.slice(0, 48), href: qhref.slice(0, 300), author: qauthor.slice(0, 40)});
    }
    for (var lp = 0; lp < ldPosts.length && out.posts.length < 8; lp++) {
      var ldq = ldPosts[lp];
      if (!ldq.text) continue;
      var dupQ = false;
      for (var dq = 0; dq < out.posts.length; dq++) {
        if (out.posts[dq].text.slice(0, 40) === ldq.text.slice(0, 40)) { dupQ = true; break; }
      }
      if (!dupQ) out.posts.push(ldq);
    }
    // ---- interactive elements (main document + open Shadow DOM roots) ----
    var roots = [document];
    try {
      var allEls = document.querySelectorAll('*');
      for (var ri = 0; ri < allEls.length && roots.length < 30; ri++) {
        var sr = allEls[ri].shadowRoot;
        if (sr) roots.push(sr);
      }
    } catch (e) {}
    var cands = [];
    for (var rr = 0; rr < roots.length; rr++) {
      try {
        var found = roots[rr].querySelectorAll('a, button, input, textarea, select, [role="button"], [role="link"], [role="textbox"], [role="searchbox"], [role="combobox"], [role="option"], [role="menuitem"], [role="tab"], [onclick], summary, [contenteditable="true"]');
        for (var fi = 0; fi < found.length && cands.length < 400; fi++) cands.push(found[fi]);
      } catch (e) {}
    }
    function inOverlay(el){
      try {
        var cur = el;
        for (var d = 0; d < 6 && cur && cur.nodeType === 1; d++) {
          var cs = window.getComputedStyle(cur);
          var we = String(cs.position || '');
          var idc = String(cur.id || '') + ' ' + String(cur.className || '') + ' ' + String(cur.getAttribute('role') || '');
          if ((we === 'fixed' || we === 'sticky') && /cookie|consent|modal|popup|overlay|dialog|banner/i.test(idc)) return true;
          if (cur.getAttribute && (cur.getAttribute('role') === 'dialog' || cur.getAttribute('aria-modal') === 'true')) return true;
          cur = cur.parentElement || (cur.parentNode && cur.parentNode.host) || null;
        }
      } catch (e) {}
      return false;
    }
    var idx = 0;
    for (var ci = 0; ci < cands.length && idx < 70; ci++) {
      var el = cands[ci];
      if (!visible(el)) continue;
      var tag = String(el.tagName || '').toLowerCase();
      var type = String(el.getAttribute('type') || '').toLowerCase();
      if (tag === 'input' && (type === 'hidden' || type === 'file' || type === 'image')) continue;
      if (el.getAttribute('data-solar-id')) continue;
      var role = String(el.getAttribute('role') || (tag === 'a' ? 'link' : (tag === 'button' ? 'button' : ((tag === 'input' || tag === 'textarea' || el.getAttribute('contenteditable') === 'true') ? 'textbox' : (tag === 'select' ? 'combobox' : '')))));
      var label = '';
      if (tag === 'input' || tag === 'textarea' || tag === 'select') {
        label = String(el.getAttribute('aria-label') || el.getAttribute('placeholder') || el.getAttribute('name') || el.id || '');
        if (!label) {
          try {
            var lb = el.getAttribute('aria-labelledby');
            if (lb) { var le = document.getElementById(String(lb).split(' ')[0]); if (le) label = String(le.innerText || le.textContent || ''); }
          } catch (e) {}
        }
        if (!label) {
          try { var par = el.closest('label'); if (par) label = clean(par.innerText || par.textContent || ''); } catch (e) {}
        }
      } else {
        label = String(el.innerText || el.getAttribute('aria-label') || el.getAttribute('title') || el.getAttribute('alt') || '');
      }
      label = clean(label).slice(0, 80);
      var ph = clean(el.getAttribute('placeholder') || '').slice(0, 60);
      var nm = String(el.getAttribute('name') || '').slice(0, 40);
      var ac = String(el.getAttribute('autocomplete') || '').slice(0, 40);
      var tid = String(el.getAttribute('data-testid') || '').slice(0, 40);
      var hays = (label + ' ' + ph + ' ' + nm + ' ' + ac + ' ' + tid + ' ' + el.id + ' ' + type).toLowerCase();
      var sensitive = (type === 'password') || /card|cc-?num|ccnum|cvv|cvc|cid|otp|one-?time|verification|2fa|passcode/.test(hays);
      idx++;
      el.setAttribute('data-solar-id', 'e' + idx);
      // SECURITY: never read or return input values — password values are redacted completely.
      var disabled = false;
      try { disabled = !!(el.disabled || el.getAttribute('aria-disabled') === 'true'); } catch (e) {}
      var checked = false;
      try { checked = !!(el.checked || el.getAttribute('aria-checked') === 'true' || el.getAttribute('aria-selected') === 'true'); } catch (e) {}
      var ov = inOverlay(el);
      out.elements.push({id: 'e' + idx, tag: tag, role: role, type: tag === 'input' ? type : '', label: label, placeholder: ph, name: nm, autocomplete: ac, testid: tid, disabled: disabled, checked: checked, sensitive: sensitive, overlay: ov});
    }
    return JSON.stringify(out);
  } catch (e) {
    return JSON.stringify({url: String(location.href || ''), title: String(document.title || ''), challenge: '', text: [], products: [], posts: [], elements: [], overlays: [], meta: [], error: String(e)});
  }
})()
"""

    private const val CLICK_TEMPLATE = """
(function(){
  try {
    var el = document.querySelector('[data-solar-id="__ID__"]');
    if (!el) return 'false';
    try { el.scrollIntoView({block: 'center', inline: 'center'}); } catch (e) {}
    var href = '';
    try { href = String(el.getAttribute('href') || ''); } catch (e0) {}
    var target = '';
    try { target = String(el.getAttribute('target') || '').toLowerCase(); } catch (e0) {}
    if (target === '_blank' && href) { try { el.removeAttribute('target'); } catch (e0) {} }
    try {
      var r = el.getBoundingClientRect();
      var x = r.left + r.width / 2;
      var y = r.top + r.height / 2;
      var types = ['pointerover', 'pointerenter', 'pointerdown', 'mousedown', 'pointerup', 'mouseup'];
      for (var i = 0; i < types.length; i++) {
        try {
          var ev = new MouseEvent(types[i], {bubbles: true, cancelable: true, view: window, clientX: x, clientY: y});
          el.dispatchEvent(ev);
        } catch (e2) {}
      }
    } catch (e3) {}
    try { if (typeof el.focus === 'function') el.focus(); } catch (e4) {}
    try { el.click(); } catch (e5) { return 'false'; }
    if (target === '_blank' && href && !/^javascript:/i.test(href)) {
      try { location.href = el.href || href; } catch (e6) {}
    }
    if (target === '_blank' && href) return 'true';
    return 'true';
  } catch (e7) { return 'false'; }
})()
"""

    private const val TYPE_TEMPLATE = """
(function(){
  try {
    var el = document.querySelector('[data-solar-id="__ID__"]');
    if (!el) return 'false';
    el.scrollIntoView({block: 'center'});
    try { if (typeof el.focus === 'function') el.focus(); } catch (e1) {}
    var text = __TEXT__;
    var proto = (el.tagName === 'TEXTAREA') ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
    if (desc && desc.set) { desc.set.call(el, text); } else { el.value = text; }
    try { el.dispatchEvent(new Event('input', {bubbles: true})); } catch (e2) {}
    try { el.dispatchEvent(new Event('change', {bubbles: true})); } catch (e3) {}
    try { el.dispatchEvent(new KeyboardEvent('keyup', {bubbles: true, key: 'Enter', code: 'Enter', keyCode: 13})); } catch (e4) {}
    if (__SUBMIT__) {
      var form = el.form || (el.closest ? el.closest('form') : null);
      if (form) {
        var btn = form.querySelector('button[type="submit"], input[type="submit"], button:not([type])');
        if (btn && btn.getBoundingClientRect().width > 0) { btn.click(); }
        else if (typeof form.requestSubmit === 'function') { form.requestSubmit(); }
        else { form.submit(); }
      } else {
        var kt = ['keydown', 'keypress', 'keyup'];
        for (var ki = 0; ki < kt.length; ki++) {
          try { el.dispatchEvent(new KeyboardEvent(kt[ki], {bubbles: true, cancelable: true, key: 'Enter', code: 'Enter', keyCode: 13, which: 13})); } catch (e5) {}
        }
      }
    }
    return 'true';
  } catch (e6) { return 'false'; }
})()
"""

    private const val MULTI_TYPE_TEMPLATE = """
(function(){
  try {
    var fields = __FIELDS__;
    var lastEl = null;
    for (var i = 0; i < fields.length; i++) {
      var el = document.querySelector('[data-solar-id="' + fields[i].id + '"]');
      if (!el) continue;
      try { el.scrollIntoView({block: 'center'}); } catch (e0) {}
      try { if (typeof el.focus === 'function') el.focus(); } catch (e1) {}
      var text = fields[i].text;
      var tag = String(el.tagName || '').toUpperCase();
      if (tag === 'SELECT') {
        var opts = el.options || [];
        for (var oi = 0; oi < opts.length; oi++) {
          var ow = String(fields[i].text).toLowerCase();
          if (String(opts[oi].value || '').toLowerCase() === ow || String(opts[oi].text || '').toLowerCase().indexOf(ow) !== -1) {
            try { el.selectedIndex = oi; } catch (e2) {}
            break;
          }
        }
      } else {
        var isCe = String(el.getAttribute('contenteditable') || '') === 'true';
        if (isCe) {
          try { el.textContent = text; } catch (e3) {}
        } else {
          var proto = (tag === 'TEXTAREA') ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
          var desc = Object.getOwnPropertyDescriptor(proto, 'value');
          if (desc && desc.set) { desc.set.call(el, text); } else { el.value = text; }
        }
        try { el.dispatchEvent(new Event('input', {bubbles: true})); } catch (e4) {}
        try { el.dispatchEvent(new Event('change', {bubbles: true})); } catch (e5) {}
        try { el.dispatchEvent(new KeyboardEvent('keyup', {bubbles: true, key: 'Tab', code: 'Tab', keyCode: 9})); } catch (e6) {}
      }
      lastEl = el;
    }
    if (__SUBMIT__ && lastEl) {
      var form = lastEl.form || (lastEl.closest ? lastEl.closest('form') : null);
      if (form) {
        var btn = form.querySelector('button[type="submit"], input[type="submit"], button:not([type])');
        if (btn && btn.getBoundingClientRect().width > 0) { btn.click(); }
        else if (typeof form.requestSubmit === 'function') { form.requestSubmit(); }
        else { form.submit(); }
      } else {
        var kt = ['keydown', 'keypress', 'keyup'];
        for (var ki = 0; ki < kt.length; ki++) {
          try { lastEl.dispatchEvent(new KeyboardEvent(kt[ki], {bubbles: true, cancelable: true, key: 'Enter', code: 'Enter', keyCode: 13, which: 13})); } catch (e7) {}
        }
      }
    }
    return 'true';
  } catch (e8) { return 'false'; }
})()
"""

    private const val SELECT_TEMPLATE = """
(function(){
  try {
    var el = document.querySelector('[data-solar-id="__ID__"]');
    if (!el) return 'false';
    var want = String(__VALUE__ || '').toLowerCase();
    try { el.scrollIntoView({block: 'center'}); } catch (e0) {}
    try { if (typeof el.focus === 'function') el.focus(); } catch (e1) {}
    var tag = String(el.tagName || '').toUpperCase();
    if (tag === 'SELECT') {
      var opts = el.options || [];
      var idx = -1;
      for (var i = 0; i < opts.length; i++) {
        var ov = String(opts[i].value || '').toLowerCase();
        var ol = String(opts[i].text || '').toLowerCase();
        if (ov === want || ol === want) { idx = i; break; }
        if (idx < 0 && (ol.indexOf(want) !== -1 || (want && want.indexOf(ol) !== -1 && ol.length > 1))) idx = i;
      }
      if (idx < 0) return 'false';
      try { el.selectedIndex = idx; } catch (e2) {}
      try {
        var desc = Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, 'value');
        if (desc && desc.set) desc.set.call(el, opts[idx].value);
      } catch (e3) {}
      try { el.dispatchEvent(new Event('input', {bubbles: true})); } catch (e4) {}
      try { el.dispatchEvent(new Event('change', {bubbles: true})); } catch (e5) {}
      return 'true';
    }
    try { el.click(); } catch (e6) { return 'false'; }
    return 'opened';
  } catch (e7) { return 'false'; }
})()
"""

    private const val PRESS_KEY_TEMPLATE = """
(function(){
  try {
    var key = __KEY__;
    var map = {Enter: {code: 'Enter', keyCode: 13}, Escape: {code: 'Escape', keyCode: 27}, ArrowDown: {code: 'ArrowDown', keyCode: 40}, ArrowUp: {code: 'ArrowUp', keyCode: 38}, PageDown: {code: 'PageDown', keyCode: 34}, PageUp: {code: 'PageUp', keyCode: 33}, Tab: {code: 'Tab', keyCode: 9}, Backspace: {code: 'Backspace', keyCode: 8}};
    var info = map[key] || {code: key, keyCode: 0};
    var el = document.activeElement || document.body;
    var types = ['keydown', 'keypress', 'keyup'];
    for (var i = 0; i < types.length; i++) {
      try { el.dispatchEvent(new KeyboardEvent(types[i], {bubbles: true, cancelable: true, key: key, code: info.code, keyCode: info.keyCode, which: info.keyCode})); } catch (e1) {}
    }
    if (key === 'Escape') {
      try { document.dispatchEvent(new KeyboardEvent('keydown', {bubbles: true, cancelable: true, key: 'Escape', code: 'Escape', keyCode: 27})); } catch (e2) {}
    }
    return 'true';
  } catch (e) { return 'false'; }
})()
"""

    private const val SCROLL_TEMPLATE = """
(function(){
  try {
    var up = __UP__;
    var mode = '__MODE__';
    var pages = __PAGES__;
    var amount = Math.max(480, Math.floor((window.innerHeight || 800) * 0.8)) * pages;
    if (mode === 'top') { window.scrollTo(0, 0); }
    else if (mode === 'bottom') { window.scrollTo(0, Math.max(document.body ? document.body.scrollHeight : 0, document.documentElement ? document.documentElement.scrollHeight : 0)); }
    else { window.scrollBy(0, up ? -amount : amount); }
    try { window.dispatchEvent(new Event('scroll')); } catch (e) {}
    return 'true';
  } catch (e) { return 'false'; }
})()
"""

    private const val DISMISS_POPUP_TEMPLATE = """
(function(){
  try {
    function clean(s){ return String(s || '').replace(/\s+/g, ' ').trim(); }
    function visible(el){
      try {
        if (!el) return false;
        var r = el.getBoundingClientRect();
        if (r.width <= 0 || r.height <= 0) return false;
        var st = window.getComputedStyle(el);
        if (st && (st.visibility === 'hidden' || st.display === 'none' || st.opacity === '0')) return false;
        return true;
      } catch (e) { return false; }
    }
    var btnRe = /^(accept( all)?( cookies)?|agree( to all)?|allow( all)?( cookies)?|ok(ay)?|got it|i understand|continue|reject( all)?( non-essential)?|decline( all)?|no thanks|not now|close|dismiss|×|✕|✖)$/i;
    var ovRe = /(cookie|consent|privacy|newsletter|subscribe|accept|agree|allow all|got it|no thanks|reject|dismiss|not now)/i;
    function rank(l){
      var s = String(l || '').toLowerCase();
      if (/accept all|allow all|agree to all/.test(s)) return 1;
      if (/^accept|^agree|^allow|^ok|^got it|^i understand|^continue/.test(s)) return 2;
      if (/reject|decline|no thanks|not now/.test(s)) return 3;
      return 4;
    }
    var best = null, bestRank = 99;
    var ovSel = '[id*="cookie" i], [class*="cookie" i], [id*="consent" i], [class*="consent" i], [role="dialog"], [aria-modal="true"], [class*="modal" i], [class*="popup" i], [class*="overlay" i], [class*="banner" i]';
    var scopes = [];
    try { scopes = document.querySelectorAll(ovSel); } catch (e1) { scopes = []; }
    for (var si = 0; si < scopes.length; si++) {
      var sc = scopes[si];
      if (!visible(sc)) continue;
      var st = clean(sc.innerText || sc.textContent || '');
      if (!st || !ovRe.test(st)) continue;
      var bs = [];
      try { bs = sc.querySelectorAll('button, a, [role="button"], input[type="button"], input[type="submit"], [aria-label*="close" i], [aria-label*="dismiss" i]'); } catch (e2) { bs = []; }
      for (var bi = 0; bi < bs.length && bi < 30; bi++) {
        var b = bs[bi];
        if (!visible(b)) continue;
        var bl = clean(b.innerText || b.getAttribute('aria-label') || b.getAttribute('title') || b.getAttribute('value') || '');
        if (!bl || bl.length > 40) continue;
        var ok = btnRe.test(bl) || /close|dismiss|accept|agree|allow|reject|decline/i.test(String(b.getAttribute('aria-label') || ''));
        if (!ok) continue;
        var rk = rank(bl);
        if (rk < bestRank) { bestRank = rk; best = b; }
      }
      if (best && bestRank <= 2) break;
    }
    if (!best) {
      var all = [];
      try { all = document.querySelectorAll('button, [role="button"], a[aria-label]'); } catch (e3) { all = []; }
      for (var ai = 0; ai < all.length && ai < 200; ai++) {
        var a = all[ai];
        if (!visible(a)) continue;
        var al = clean(a.innerText || a.getAttribute('aria-label') || a.getAttribute('title') || '');
        if (!al || al.length > 40) continue;
        var lbl = String(a.getAttribute('aria-label') || '').toLowerCase();
        var isClose = /^(close|dismiss|×|✕|✖)$/i.test(al) || /close|dismiss/.test(lbl);
        if (!isClose) continue;
        if (5 < bestRank) { bestRank = 5; best = a; }
      }
    }
    if (!best) return JSON.stringify({dismissed: false});
    try { best.scrollIntoView({block: 'center', inline: 'center'}); } catch (e4) {}
    try {
      var r = best.getBoundingClientRect();
      var x = r.left + r.width / 2, y = r.top + r.height / 2;
      var types = ['pointerover', 'pointerenter', 'pointerdown', 'mousedown', 'pointerup', 'mouseup'];
      for (var i = 0; i < types.length; i++) { try { best.dispatchEvent(new MouseEvent(types[i], {bubbles: true, cancelable: true, view: window, clientX: x, clientY: y})); } catch (e5) {} }
    } catch (e6) {}
    var label = clean(best.innerText || best.getAttribute('aria-label') || best.getAttribute('title') || '');
    try { best.click(); return JSON.stringify({dismissed: true, label: label.slice(0, 40)}); } catch (e7) { return JSON.stringify({dismissed: false}); }
  } catch (e8) { return JSON.stringify({dismissed: false}); }
})()
"""

    /** Deep DOM snapshot script (returns a JSON string when evaluated in the WebView). */
    fun snapshotScript(): String = SNAPSHOT_TEMPLATE.trim()

    /** Click the element tagged data-solar-id=[elementId] (target="_blank" stays in this WebView). */
    fun clickScript(elementId: String): String {
        val id = sanitizeId(elementId)
        return CLICK_TEMPLATE.trim().replace("__ID__", id)
    }

    /**
     * Fill an input/textarea with [text] through the native value setter, fire input + change
     * events (React / Vue / modern SPAs), and optionally submit the form.
     */
    fun typeScript(elementId: String, text: String, submit: Boolean): String {
        val id = sanitizeId(elementId)
        val quoted = JSONObject.quote(text)
        return TYPE_TEMPLATE.trim()
            .replace("__ID__", id)
            .replace("__TEXT__", quoted)
            .replace("__SUBMIT__", if (submit) "true" else "false")
    }

    /** Fill an entire multi-field form in ONE step, optionally submitting it. */
    fun multiTypeScript(fields: List<TypeField>, submit: Boolean): String {
        val arr = JSONArray()
        for (f in fields) {
            arr.put(JSONObject().apply {
                put("id", sanitizeId(f.elementId))
                put("text", f.text)
            })
        }
        return MULTI_TYPE_TEMPLATE.trim()
            .replace("__FIELDS__", arr.toString())
            .replace("__SUBMIT__", if (submit) "true" else "false")
    }

    /** Pick an option in a native select (by value or visible label). */
    fun selectScript(elementId: String, value: String): String {
        val id = sanitizeId(elementId)
        return SELECT_TEMPLATE.trim()
            .replace("__ID__", id)
            .replace("__VALUE__", JSONObject.quote(value))
    }

    /** Dispatch a keyboard key (Enter, Escape, ArrowDown, PageDown, Tab, …). */
    fun pressKeyScript(key: String): String =
        PRESS_KEY_TEMPLATE.trim().replace("__KEY__", JSONObject.quote(key))

    /** Scroll the page up or down. */
    fun scrollScript(direction: String): String = scrollScript(direction, 1)

    /** Scroll down / up / to the very top / to the very bottom, by [amount] screens. */
    fun scrollScript(direction: String, amount: Int): String {
        val d = direction.trim().lowercase()
        val up = d == "up"
        val mode = when (d) {
            "top" -> "top"
            "bottom" -> "bottom"
            else -> "page"
        }
        val pages = amount.coerceIn(1, 6)
        return SCROLL_TEMPLATE.trim()
            .replace("var up = __UP__", "var up = " + if (up) "true" else "false")
            .replace("__MODE__", mode)
            .replace("__PAGES__", pages.toString())
    }

    /** Find and click cookie consent / Accept / Reject non-essential / No thanks / close × buttons. */
    fun dismissPopupScript(): String = DISMISS_POPUP_TEMPLATE.trim()

    private fun sanitizeId(id: String): String =
        id.trim().filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(12)
}

/**
 * Bridge between the ViewModel's browser loop and the live WebView hosted by
 * ui/BrowserAgentScreen.kt (the same bridge pattern used by the root UI for full-screen overlays).
 */
object BrowserAgentBridge {

    interface Host {
        fun loadUrl(url: String)
        fun evaluate(script: String, onResult: (String?) -> Unit)
        fun reload()
        fun currentUrl(): String
        /** Clears cookies / web storage when [anonymous] is true (anonymous browser mode). */
        fun clearSession(anonymous: Boolean)
        /** Browser history back for the back() action. */
        fun goBack(): Boolean = false
    }

    @Volatile
    private var host: Host? = null

    fun register(h: Host) {
        host = h
    }

    fun unregister(h: Host) {
        if (host === h) host = null
    }

    fun isAttached(): Boolean = host != null

    fun loadUrl(url: String): Boolean {
        val h = host ?: return false
        return try {
            h.loadUrl(url); true
        } catch (_: Exception) {
            false
        }
    }

    fun evaluate(script: String, onResult: (String?) -> Unit): Boolean {
        val h = host ?: return false
        return try {
            h.evaluate(script, onResult); true
        } catch (_: Exception) {
            false
        }
    }

    fun reload(): Boolean {
        val h = host ?: return false
        return try {
            h.reload(); true
        } catch (_: Exception) {
            false
        }
    }

    fun goBack(): Boolean {
        val h = host ?: return false
        return try {
            h.goBack()
        } catch (_: Exception) {
            false
        }
    }

    fun currentUrl(): String = try {
        host?.currentUrl() ?: ""
    } catch (_: Exception) {
        ""
    }

    fun clearSession(anonymous: Boolean) {
        try {
            host?.clearSession(anonymous)
        } catch (_: Exception) {}
    }
}
