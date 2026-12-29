// Solar Web 6.8.0 — Coding Studio engine: intent, multi-file parser, live preview builder, console checks
window.Solar = window.Solar || {};

(function () {
  var C = {};

  var ImageNounRx = /\b(image|images|picture|pictures|photo|photos|photograph|photographs|photorealistic|illustration|illustrations|artwork|art|painting|drawing|sketch|poster|wallpaper|portrait|landscape|logo|emblem|icon|rendering|graphic|concept\s+art|scene)\b/i;
  var QuestionRx = /\b(describe|explain|analy[sz]e|read|translate|summari[sz]e|what('s|\s+is)\s+in|what\s+does|ocr|extract\s+text|how\s+do\s+i|how\s+to)\b/i;
  var CommandStartRx = /^\s*(?:please\s+|hey\s+solar[,:]?\s+|solar[,:]?\s+|can\s+you\s+|could\s+you\s+|would\s+you\s+|will\s+you\s+|i\s+want\s+you\s+to\s+|i'?d\s+like\s+you\s+to\s+)?(?:generate|create|make|draw|design|sketch|paint|produce|render|illustrate|imagine|show\s+me|give\s+me|build)\b/i;
  var DrawStartRx = /^\s*(?:please\s+|hey\s+solar[,:]?\s+|solar[,:]?\s+|can\s+you\s+|could\s+you\s+|would\s+you\s+)?(?:draw|sketch|paint|illustrate)\b/i;

  C.isImageIntent = function (prompt) {
    var t = String(prompt || '').trim();
    if (!t) return false;
    if (/^\/search\s/i.test(t)) return false;
    if (QuestionRx.test(t)) return false;
    if (DrawStartRx.test(t)) return true;
    if (CommandStartRx.test(t) && ImageNounRx.test(t)) return true;
    if (/^\s*(?:a|an)\s+(?:photo|photograph|picture|image|painting|drawing|illustration)\s+of\b/i.test(t)) return true;
    if (/\b(show\s+me|give\s+me|imagine)\b.*\b(photo|photograph|picture|image|painting|drawing|illustration|artwork|wallpaper)\b/i.test(t)) return true;
    return false;
  };

  C.cleanImagePrompt = function (prompt) {
    var original = String(prompt || '').trim().replace(/\s+/g, ' ');
    if (!original) return '';
    var t = original;
    t = t.replace(/^\s*(?:please\s+|hey\s+solar[,:]?\s+|solar[,:]?\s+|can\s+you\s+|could\s+you\s+|would\s+you\s+|will\s+you\s+|i\s+want\s+you\s+to\s+|i'?d\s+like\s+you\s+to\s+)/i, '');
    t = t.replace(/^(?:generate|create|make|draw|design|sketch|paint|produce|render|illustrate|imagine|show\s+me|give\s+me|build)\b[\s,:-]*/i, '');
    t = t.replace(/^(?:(?:me|us)\s+)?(?:(?:a|an|the)\s+)?(?:(?:real|realistic|photorealistic|high[- ]quality|high[- ]res|hd|4k|ai|digital|detailed|happy|little|small|big|large|cute|beautiful|calm|simple|modern|minimal|svg|vector)\s+)*(?:image|images|picture|pictures|photo|photos|photograph|illustration|artwork|painting|drawing|sketch|poster|wallpaper|portrait|render|rendering|graphic|icon|logo|emblem)?\s*(?:of|for|about|showing|with|depicting)?\s*/i, '');
    t = t.replace(/\b(svg|vector\s+graphic|vector\s+art|vector)\b/gi, '');
    t = t.replace(/\s+/g, ' ').trim().replace(/^["“”‘’'.,;]+|["“”‘’'.,;]+$/g, '');
    if (!t) t = original.replace(/\b(svg|vector)\b/gi, '').replace(/\s+/g, ' ').trim();
    if (!t) t = original;
    return t.slice(0, 700);
  };

  var BuildVerbRx = /\b(build|create|make|write|code|develop|design|generate|scaffold|program|implement|craft|fix|debug|refactor|complete|finish|rewrite|improve|convert|clone)\b/i;
  var CodeNounRx = /\b(code|coding|program|script|app|apps|application|website|web\s?site|web\s?app|web\s?page|landing\s?page|game|calculator|dashboard|tool|component|widget|portfolio|to-?do(?:\s+app)?|timer|stopwatch|clock|converter|editor|viewer|tracker|planner|form|api|server|bot|extension|plugin|interface|ui|html5?|css3?|js|javascript|ts|typescript|python|py|py3|c#|csharp|java|kotlin|swift|sql|json|xml|react|vue|angular|node\.?js|regex|algorithm|function|class|method|endpoint|database|canvas|svg|markdown)\b/i;
  var LangRx = /\b(html5?|css3?|js|ts|py|py3|python|typescript|c#|csharp|\.net|kotlin|swift|rust|golang|php|ruby|sql|react|vue|angular|node\.?js|canvas|svg|json|xml|markdown|java)\b/i;

  C.isCodingIntent = function (text) {
    var t = String(text || '').trim();
    if (t.length < 3) return false;
    var lower = t.toLowerCase();
    if (/^(\/search\b|search\s+(?:the\s+)?(?:web|internet|online)\s+for\b|search\s+for\b|web\s+search\b|google\b)/.test(lower)) return false;
    if (C.isImageIntent(t)) return false;
    if (/\b(fix|debug|complete|finish|refactor|rewrite|optimi[sz]e|review|check)\s+(this|my|the)\s+(code|bug|error|script|function|program|app|website)\b/.test(lower)) return true;
    if ((t.indexOf('```') >= 0 || t.indexOf('function ') >= 0 || t.indexOf('def ') >= 0 || t.indexOf('class ') >= 0) && /\b(fix|debug|complete|finish|refactor|rewrite|optimi[sz]e|convert|explain|review|check)\b/.test(lower)) return true;
    var verb = BuildVerbRx.test(lower);
    if (verb && CodeNounRx.test(lower)) return true;
    if (verb && LangRx.test(lower)) return true;
    if (/^(?:please\s+)?(?:can\s+you\s+|could\s+you\s+|i\s+want\s+(?:you\s+)?to\s+)?(?:code|program)\b/.test(lower)) return true;
    if (/\b(i\s+(?:want|need)|give\s+me|let'?s\s+(?:build|make|create))\b/.test(lower) && CodeNounRx.test(lower)) return true;
    return false;
  };

  C.buildCodingPrompt = function (userRequest, existing) {
    var s = 'Build the following project completely and return the files in the required format:\n\n' + String(userRequest || '').trim();
    if (existing) s += '\n\nCurrent project files (update, fix or extend them as needed):\n' + existing;
    return s;
  };

  C.titleFromPrompt = function (prompt) {
    var t = String(prompt || '').trim();
    t = t.replace(/^(?:please\s+)?(?:(?:can|could|would)\s+you\s+)?(?:build|create|make|write|code|develop|design|generate|implement|craft|program|fix|debug)\b\s*/i, '');
    t = t.replace(/^(?:me|us)\s+/i, '');
    t = t.replace(/^(?:a|an|the|some)\s+/i, '');
    for (var i = 0; i < 4; i++) {
      var next = t.replace(/^(?:complete|full|simple|modern|beautiful|interactive|responsive|polished|runnable|working|small|nice|awesome|basic|clean|entire|whole|new)\s+/i, '');
      if (next === t) break; t = next;
    }
    var cut = t.split(/\s+(?:with|using|in|for|that|which|where|from|by|and\s+with)\b/i)[0].replace(/^[\s.,!?:;"']+|[\s.,!?:;"']+$/g, '');
    var words = cut.split(/\s+/).filter(Boolean).slice(0, 5);
    if (!words.length) return 'Solar Project';
    var title = words.map(function (w) { return w.charAt(0).toUpperCase() + w.slice(1); }).join(' ');
    if (title.length > 48) title = title.slice(0, 48).trim();
    return title || 'Solar Project';
  };

  C.languageOf = function (name) {
    var ext = (name.split('.').pop() || '').toLowerCase();
    var map = { html: 'HTML', htm: 'HTML', css: 'CSS', js: 'JavaScript', mjs: 'JavaScript', cjs: 'JavaScript', ts: 'TypeScript', tsx: 'TypeScript', jsx: 'JavaScript',
      py: 'Python', cs: 'C#', java: 'Java', kt: 'Kotlin', swift: 'Swift', php: 'PHP', rb: 'Ruby', sql: 'SQL', json: 'JSON', xml: 'XML', svg: 'SVG', md: 'Markdown', sh: 'Shell', txt: 'Text' };
    return map[ext] || 'Text';
  };

  function normalizeFileName(raw) {
    var n = String(raw || '').trim().replace(/\\/g, '/').replace(/^\.?\//, '').replace(/[<>:"|?*\x00-\x1f]/g, '-');
    n = n.split('/').filter(function (p) { return p && p !== '.' && p !== '..'; }).join('/');
    return n || 'file.txt';
  }

  function addFile(files, rawName, body) {
    var name = normalizeFileName(rawName);
    var content = String(body == null ? '' : body).replace(/\r\n/g, '\n').replace(/^\n+|\n+$/g, '');
    var fence = /^```[A-Za-z0-9#+.\-]*\n([\s\S]*?)\n?```$/.exec(content);
    if (fence) content = fence[1].replace(/^\n+|\n+$/g, '');
    if (!content.length) return;
    var existing = files.filter(function (f) { return f.name.toLowerCase() === name.toLowerCase(); })[0];
    if (existing) {
      if (content.length > existing.content.length) existing.content = content;
      return;
    }
    files.push({ name: name, content: content, language: C.languageOf(name), updatedAt: new Date().toISOString() });
  }

  C.fixBrokenReferences = function (files) {
    if (files.length < 2) return;
    var entry = files.filter(function (f) { return f.name.toLowerCase() === 'index.html'; })[0] || files.filter(function (f) { return f.language === 'HTML'; })[0];
    if (!entry) return;
    var rx = /(?:href|src)\s*=\s*["'](?!https?:|\/\/|data:|#|mailto:)([^"']+)["']/gi;
    var m;
    while ((m = rx.exec(entry.content))) {
      var rawRef = m[1].split('?')[0].split('#')[0].trim();
      if (!rawRef) continue;
      var refName = normalizeFileName(rawRef);
      var ext = (refName.split('.').pop() || '').toLowerCase();
      if (ext !== 'css' && ext !== 'js' && ext !== 'mjs') continue;
      if (files.some(function (f) { return f.name.toLowerCase() === refName.toLowerCase() || f.name.toLowerCase().endsWith('/' + refName.toLowerCase()); })) continue;
      var stray = files.filter(function (f) {
        return f !== entry && (f.name.split('.').pop() || '').toLowerCase() === ext && entry.content.toLowerCase().indexOf(f.name.split('/').pop().toLowerCase()) < 0;
      });
      if (stray.length !== 1) continue;
      var oldName = stray[0].name;
      stray[0].name = refName;
      stray[0].language = C.languageOf(refName);
      files.forEach(function (f) { if (f.language === 'HTML' && f !== stray[0]) f.content = f.content.split(oldName).join(refName); });
    }
  };

  C.parse = function (raw, prompt) {
    var text = String(raw || '');
    var files = [], title = null, summary = null;
    var tm = /<<<TITLE:\s*([^>\r\n]+?)\s*>>>/.exec(text);
    if (tm) title = tm[1];
    var sm = /<<<SUMMARY:\s*([^>\r\n]+?)\s*>>>/.exec(text);
    if (sm) summary = sm[1];

    var fileBlockRx = /<<<FILE:\s*([^>\r\n]+?)\s*>>>\r?\n?([\s\S]*?)<<<END(?::[^>]*)?>>>/g, m;
    while ((m = fileBlockRx.exec(text))) addFile(files, m[1], m[2]);

    if (text.indexOf('<<<FILE:') >= 0) {
      var looseRx = /<<<FILE:\s*([^>\r\n]+?)\s*>>>\r?\n?([\s\S]*?)(?=<<<FILE:|<<<TITLE:|<<<SUMMARY:|$)/g;
      while ((m = looseRx.exec(text))) {
        var rawName = String(m[1]).trim().replace(/^[`"' ]+|[`"' ]+$/g, '');
        var fm = /[A-Za-z0-9_\-./]+\.[A-Za-z0-9]{1,8}/.exec(rawName);
        if (fm && fm[0].length >= 3) rawName = fm[0];
        var nm = normalizeFileName(rawName);
        if (files.some(function (f) { return f.name.toLowerCase() === nm.toLowerCase(); })) continue;
        var body = m[2].replace(/<<<END(?::[^>]*)?>>>\s*$/, '').trim();
        addFile(files, rawName, body);
      }
    }

    // fenced code blocks
    if (!files.length) {
      var fenceRx = /```([A-Za-z0-9#+.\-]*)\s*\r?\n([\s\S]*?)```/g;
      var counts = { html: 0, css: 0, js: 0, py: 0, cs: 0, sql: 0, json: 0, other: 0 };
      while ((m = fenceRx.exec(text))) {
        var lang = (m[1] || '').trim().toLowerCase(), code = m[2];
        if (!code.trim()) continue;
        var name;
        if (/^[a-z0-9_\-./]+\.(html?|css|js|mjs|cjs|ts|tsx|jsx|py|cs|java|kt|swift|php|rb|sql|json|xml|svg|md|sh|txt)$/.test(lang)) name = normalizeFileName(lang);
        else if (lang === 'html' || lang === 'htm') name = counts.html++ === 0 ? 'index.html' : 'page' + (counts.html) + '.html';
        else if (lang === 'css') name = counts.css++ === 0 ? 'styles.css' : 'styles' + (counts.css) + '.css';
        else if (lang === 'js' || lang === 'javascript') name = counts.js++ === 0 ? 'app.js' : 'script' + (counts.js) + '.js';
        else if (lang === 'ts' || lang === 'typescript') name = 'app.ts';
        else if (lang === 'python' || lang === 'py') name = counts.py++ === 0 ? 'main.py' : 'script' + (counts.py) + '.py';
        else if (lang === 'csharp' || lang === 'cs' || lang === 'c#') name = counts.cs++ === 0 ? 'Program.cs' : 'Class' + (counts.cs) + '.cs';
        else if (lang === 'sql') name = counts.sql++ === 0 ? 'query.sql' : 'query' + (counts.sql) + '.sql';
        else if (lang === 'json') name = counts.json++ === 0 ? 'data.json' : 'data' + (counts.json) + '.json';
        else if (lang === 'svg') name = 'image.svg';
        else if (lang === 'markdown' || lang === 'md') name = 'README.md';
        else if (lang === 'bash' || lang === 'sh' || lang === 'shell') name = 'script.sh';
        else name = counts.other++ === 0 ? 'code.txt' : 'code' + (counts.other) + '.txt';
        addFile(files, name, code);
      }
    }

    // raw HTML document
    if (!files.length && /<!DOCTYPE\s+html|<html[\s>]/i.test(text)) {
      var start = text.search(/<!DOCTYPE\s+html|<html[\s>]/i);
      var end = text.toLowerCase().lastIndexOf('</html>');
      var html = start >= 0 ? (end > start ? text.slice(start, end + 7) : text.slice(start)) : text;
      addFile(files, 'index.html', html);
    }

    C.fixBrokenReferences(files);

    if (!summary) {
      var outside = text.replace(/<<<FILE:[\s\S]*?<<<END(?::[^>]*)?>>>/g, ' ').replace(/<<<TITLE:[^>]*>>>/g, '').replace(/<<<SUMMARY:[^>]*>>>/g, '').replace(/```[\s\S]*?```/g, ' ').replace(/\s+/g, ' ').trim();
      if (outside.length > 4) summary = outside.length > 160 ? outside.slice(0, 157).trim() + '…' : outside;
    }
    var fallbackTitle = C.titleFromPrompt(prompt);
    var cleanTitle = String(title || fallbackTitle).replace(/[<>:"/\\|?*]/g, '').replace(/\s+/g, ' ').trim().slice(0, 60) || fallbackTitle;
    var finalSummary = summary || ('Built ' + files.length + ' ' + (files.length === 1 ? 'file' : 'files') + ' — ' + files.slice(0, 6).map(function (f) { return f.name; }).join(', '));
    return { files: files, title: cleanTitle, summary: finalSummary.replace(/\s+/g, ' ') };
  };

  C.needsContinuation = function (raw) {
    var t = String(raw || '');
    if (!t.trim()) return true;
    var opens = (t.match(/<<<FILE:/g) || []).length;
    var closes = (t.match(/<<<END(?::[^>]*)?>>>/g) || []).length;
    if (t.indexOf('<<<FILE:') >= 0) return opens > closes || closes === 0;
    var hasHtml = /<!DOCTYPE\s+html|<html[\s>]/i.test(t);
    if (hasHtml && !/<\/html>/i.test(t)) return true;
    return false;
  };

  C.joinContinuation = function (a, b) {
    a = String(a || ''); b = String(b || '');
    if (!a) return b;
    if (!b) return a;
    // if the cut happened mid-line, don't insert a newline
    if (/[^\n]$/.test(a) && !/^<<</.test(b)) return a + b;
    return a.replace(/\n+$/, '\n') + b.replace(/^\n+/, '');
  };

  C.consoleChecks = function (project) {
    var out = [];
    var files = project.files || [];
    files.forEach(function (f) {
      if (f.language === 'HTML') {
        var opens = (f.content.match(/<(?!\/|!|br|hr|img|input|meta|link|source|area|base|col|embed|param|track|wbr)[A-Za-z][A-Za-z0-9-]*(\s[^>]*)?>/g) || []).length;
        var closes = (f.content.match(/<\/[A-Za-z][A-Za-z0-9-]*>/g) || []).length;
        var bal = Math.abs(opens - closes) <= 2 ? 'structure balanced' : 'check nesting';
        var rx = /(?:href|src)\s*=\s*["'](?!https?:|data:|#|mailto:)([^"']+)["']/gi, m;
        var links = [];
        while ((m = rx.exec(f.content))) { var n = m[1].split('?')[0].split('#')[0]; if (n) links.push(n); }
        out.push({ kind: 'ok', text: '/' + f.name + ' — HTML ' + bal + ' · ' + links.length + ' linked assets' });
        links.forEach(function (link) {
          var found = files.some(function (x) { return x.name === normalizeFileName(link) || x.name.endsWith('/' + normalizeFileName(link)); });
          out.push({ kind: found ? 'ok' : 'warn', text: link + (found ? ' linked' : ' missing') });
        });
      } else if (f.language === 'CSS') {
        var blocks = (f.content.match(/\{/g) || []).length, close = (f.content.match(/\}/g) || []).length;
        out.push({ kind: blocks === close ? 'ok' : 'warn', text: '/' + f.name + ' — CSS braces ' + (blocks === close ? 'balanced' : 'mismatch') + ' · ' + blocks + ' blocks' });
      } else if (f.language === 'JavaScript') {
        var logs = (f.content.match(/console\.(log|warn|error|info)\s*\(/g) || []).length;
        out.push({ kind: 'ok', text: '/' + f.name + ' — JavaScript parsed · ' + logs + ' console calls' });
      } else {
        out.push({ kind: 'ok', text: '/' + f.name + ' — ' + f.language + ' · ' + f.content.split('\n').length + ' lines' });
      }
    });
    return out;
  };

  C.buildPreviewHtml = function (project) {
    var files = project.files || [];
    var entry = files.filter(function (f) { return f.name.toLowerCase() === 'index.html'; })[0] || files.filter(function (f) { return f.language === 'HTML'; })[0];
    if (!entry) {
      return '<!doctype html><html><head><meta charset="utf-8"><style>body{font-family:system-ui;padding:24px;color:#333}pre{background:#f4f5f7;padding:14px;border-radius:10px;overflow:auto}</style></head><body><h3>' + Solar.U.esc(project.title) + '</h3><p>No HTML entry file — showing the first file:</p><pre>' + Solar.U.esc((files[0] || {}).content || '') + '</pre></body></html>';
    }
    var html = entry.content;
    // inline local stylesheets
    html = html.replace(/<link\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>/gi, function (m, href) {
      if (/^(https?:)?\/\//i.test(href)) return m;
      var name = normalizeFileName(href.split('?')[0].split('#')[0]);
      var css = files.filter(function (f) { return f.name === name || f.name.endsWith('/' + name); })[0];
      return css ? '<style data-from="' + Solar.U.esc(css.name) + '">\n' + css.content + '\n</style>' : m;
    });
    // inline local scripts
    html = html.replace(/<script\b([^>]*?)src\s*=\s*["']([^"']+)["']([^>]*)><\/script>/gi, function (m, a, src, b) {
      if (/^(https?:)?\/\//i.test(src)) return m;
      var name = normalizeFileName(src.split('?')[0].split('#')[0]);
      var js = files.filter(function (f) { return f.name === name || f.name.endsWith('/' + name); })[0];
      if (!js) return m;
      return '<script' + a + b + '>\n' + js.content.replace(/<\/script>/gi, '<\\/script>') + '\n<\/script>';
    });
    return html;
  };

  C.formatBytes = function (n) {
    if (n < 1024) return n + ' B';
    if (n < 1048576) return (n / 1024).toFixed(1) + ' KB';
    return (n / 1048576).toFixed(2) + ' MB';
  };

  Solar.Coding = C;
})();
