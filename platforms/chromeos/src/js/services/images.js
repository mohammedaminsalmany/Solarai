// Solar Web 6.8.0 — real AI raster image generation (CORS-verified routes, no provider names in UI)
window.Solar = window.Solar || {};

(function () {
  var I = {};

  function timeoutFetch(url, ms, opts) {
    var ctrl = new AbortController();
    var to = setTimeout(function () { ctrl.abort(); }, ms);
    opts = opts || {};
    opts.signal = ctrl.signal;
    return fetch(url, opts).finally(function () { clearTimeout(to); });
  }

  function blobToDataUrl(blob) {
    return new Promise(function (resolve, reject) {
      var fr = new FileReader();
      fr.onload = function () { resolve(fr.result); };
      fr.onerror = function () { reject(new Error('read')); };
      fr.readAsDataURL(blob);
    });
  }

  // Downscale + compress generated images so chat history stays light in localStorage.
  function shrink(dataUrl, maxSide, quality) {
    return new Promise(function (resolve) {
      var img = new Image();
      img.onload = function () {
        try {
          var w = img.naturalWidth, h = img.naturalHeight;
          var scale = Math.min(1, (maxSide || 768) / Math.max(w, h));
          var cw = Math.max(1, Math.round(w * scale)), ch = Math.max(1, Math.round(h * scale));
          var canvas = document.createElement('canvas');
          canvas.width = cw; canvas.height = ch;
          var ctx = canvas.getContext('2d');
          ctx.drawImage(img, 0, 0, cw, ch);
          resolve(canvas.toDataURL('image/jpeg', quality || 0.84));
        } catch (e) { resolve(dataUrl); }
      };
      img.onerror = function () { resolve(dataUrl); };
      img.src = dataUrl;
    });
  }

  async function attemptOvh(prompt, ms) {
    var res = await timeoutFetch('https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/images/generations', ms || 60000, {
      method: 'POST', headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
      body: JSON.stringify({ model: 'stabilityai/stable-diffusion-xl-base-1.0', prompt: prompt, size: '1024x1024', n: 1, response_format: 'b64_json' })
    });
    if (!res.ok) {
      var t = '';
      try { t = await res.text(); } catch (e) {}
      var err = new Error('ovh ' + res.status);
      err.quota = res.status === 429 || /quota|limit/i.test(t);
      throw err;
    }
    var j = await res.json();
    var b64 = j && j.data && j.data[0] && j.data[0].b64_json;
    if (!b64) throw new Error('ovh empty');
    return 'data:image/png;base64,' + b64;
  }

  function imageUrlFromSse(sse) {
    // Gradio SSE lines look like: event: complete  /  data: [{"url": "https://.../file=...png", ...}]
    var lines = String(sse || '').split('\n');
    for (var i = 0; i < lines.length; i++) {
      var line = lines[i].trim();
      if (line.indexOf('data:') !== 0) continue;
      var payload = line.slice(5).trim();
      try {
        var j = JSON.parse(payload);
        var stack = [j];
        while (stack.length) {
          var cur = stack.pop();
          if (typeof cur === 'string' && /^https?:\/\/.+\.(png|jpe?g|webp)(\?|$)/i.test(cur)) return cur;
          if (cur && typeof cur === 'object') {
            if (typeof cur.url === 'string' && /^https?:\/\//.test(cur.url) && (cur.url.indexOf('/file=') >= 0 || /\.(png|jpe?g|webp)/i.test(cur.url))) return cur.url;
            Object.keys(cur).forEach(function (k) { if (cur[k] && typeof cur[k] === 'object') stack.push(cur[k]); });
          }
        }
      } catch (e) {}
    }
    var m = /"(https?:\/\/[^"]+\/file=[^"]+)"/.exec(sse || '');
    return m ? m[1] : null;
  }

  async function attemptHfSpace(spaceBase, api, data, waitMs) {
    var callUrl = spaceBase + '/gradio_api/call/' + api;
    var res = await timeoutFetch(callUrl, 15000, { method: 'POST', headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' }, body: JSON.stringify({ data: data }) });
    if (res.status === 429) { var e = new Error('quota'); e.quota = true; throw e; }
    var raw = await res.text();
    if (!res.ok) { var er = new Error('hf ' + res.status); er.quota = /quota|zerogpu|limit/i.test(raw); throw er; }
    var eventId = '';
    try { eventId = (JSON.parse(raw).event_id) || ''; } catch (e) {}
    if (!eventId) { var direct = imageUrlFromSse(raw); if (direct) return direct; throw new Error('hf no event'); }
    var sseRes = await timeoutFetch(callUrl + '/' + eventId, waitMs || 60000, { headers: { 'Accept': 'text/event-stream' } });
    var sse = await sseRes.text();
    var url = imageUrlFromSse(sse);
    if (!url) { var e2 = new Error('hf no image'); e2.quota = /quota|zerogpu|limit/i.test(sse); throw e2; }
    return url;
  }

  async function toDataUrl(url) {
    if (url.indexOf('data:') === 0) return url;
    try {
      var res = await timeoutFetch(url, 20000);
      if (res.ok) {
        var blob = await res.blob();
        if (/^image\//.test(blob.type)) return await blobToDataUrl(blob);
      }
    } catch (e) {}
    return url; // some hosts allow <img> display even without CORS
  }

  I.generate = async function (prompt, meta) {
    prompt = String(prompt || '').slice(0, 700);
    var seed = Math.floor(Math.random() * 1000000);
    var t0 = Date.now();
    var errors = [];
    // 1) OpenAI-compatible SDXL endpoint (CORS *)
    try {
      var dataUrl = await attemptOvh(prompt, 60000);
      var small = await shrink(dataUrl, 768);
      return { ok: true, dataUrl: small, rawUrl: dataUrl, ms: Date.now() - t0, route: 'ovh' };
    } catch (e) { errors.push('ovh:' + (e.message || e)); }
    // 2) Anonymous image spaces (Gradio API)
    var spaces = [
      ['https://mrfakename-z-image-turbo.hf.space', 'generate_image', [prompt, 1024, 1024, 9, seed % 1000, true], 60000],
      ['https://tongyi-mai-z-image-turbo.hf.space', 'generate', [prompt, '1024x1024 ( 1:1 )', seed % 1000, 8, 3.0, true, []], 60000],
      ['https://black-forest-labs-flux-1-schnell.hf.space', 'infer', [prompt, 0, true, 1024, 1024, 4], 30000]
    ];
    for (var i = 0; i < spaces.length; i++) {
      try {
        var sp = spaces[i];
        var url = await attemptHfSpace(sp[0], sp[1], sp[2], sp[3]);
        var durl = await toDataUrl(url);
        var small2 = await shrink(durl, 768);
        return { ok: true, dataUrl: small2, rawUrl: url, ms: Date.now() - t0, route: 'space' + i };
      } catch (e2) { errors.push('space' + i + ':' + (e2.message || e2)); }
    }
    return { ok: false, error: 'Image generation could not be reached right now.', details: errors, ms: Date.now() - t0 };
  };

  Solar.Images = I;
})();
