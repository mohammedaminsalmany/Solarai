// Solar Web 6.8.0 — live global news (CORS-friendly feeds) with a curated snapshot fallback
window.Solar = window.Solar || {};

(function () {
  var N = {};
  var memCache = {}; // category → {articles, fetchedAt, live}

  var PUBLISHER_BY_DOMAIN = {
    'bbc.com': 'BBC', 'bbc.co.uk': 'BBC', 'theguardian.com': 'The Guardian', 'cbsnews.com': 'CBS News', 'npr.org': 'NPR',
    'nbcnews.com': 'NBC News', 'abcnews.go.com': 'ABC News', 'aljazeera.com': 'Al Jazeera', 'reuters.com': 'Reuters',
    'apnews.com': 'Associated Press', 'nytimes.com': 'The New York Times', 'cnbc.com': 'CNBC', 'theverge.com': 'The Verge',
    'techcrunch.com': 'TechCrunch', 'arstechnica.com': 'Ars Technica', 'wsj.com': 'The Wall Street Journal', 'ft.com': 'Financial Times',
    'cnn.com': 'CNN', 'foxnews.com': 'Fox News', 'scmp.com': 'South China Morning Post', 'abc.net.au': 'ABC News Australia',
    'spaceflightnewsapi.net': 'Spaceflight News', 'news.ycombinator.com': 'Hacker News', 'thehill.com': 'The Hill', 'axios.com': 'Axios',
    'politico.com': 'Politico', 'bloomberg.com': 'Bloomberg', 'forbes.com': 'Forbes', 'time.com': 'TIME', 'washingtonpost.com': 'The Washington Post',
    'usatoday.com': 'USA Today', 'latimes.com': 'Los Angeles Times', 'sky.com': 'Sky News', 'news.sky.com': 'Sky News', 'independent.co.uk': 'The Independent',
    'telegraph.co.uk': 'The Telegraph', 'economist.com': 'The Economist', 'nature.com': 'Nature', 'science.org': 'Science', 'nasa.gov': 'NASA',
    'espn.com': 'ESPN', 'si.com': 'Sports Illustrated', 'variety.com': 'Variety', 'hollywoodreporter.com': 'The Hollywood Reporter',
    'rollingstone.com': 'Rolling Stone', 'pitchfork.com': 'Pitchfork', 'wired.com': 'WIRED', 'engadget.com': 'Engadget', 'zdnet.com': 'ZDNET',
    'venturebeat.com': 'VentureBeat', '9to5mac.com': '9to5Mac', 'macrumors.com': 'MacRumors', 'tomshardware.com': 'Tom\'s Hardware',
    'theverge.com': 'The Verge', 'cnn.com': 'CNN', 'usnews.com': 'U.S. News', 'newsweek.com': 'Newsweek', 'thediplomat.com': 'The Diplomat',
    'france24.com': 'France 24', 'dw.com': 'DW', 'euronews.com': 'Euronews', 'japantimes.co.jp': 'The Japan Times',
    'straitstimes.com': 'The Straits Times', 'hindustantimes.com': 'Hindustan Times', 'thehindu.com': 'The Hindu', 'timesofindia.indiatimes.com': 'The Times of India',
    'cbc.ca': 'CBC', 'ctvnews.ca': 'CTV News', 'globalnews.ca': 'Global News', 'smh.com.au': 'The Sydney Morning Herald', 'theage.com.au': 'The Age',
    'irishexaminer.com': 'Irish Examiner', 'irishtimes.com': 'The Irish Times', 'rte.ie': 'RTÉ', 'scotsman.com': 'The Scotsman',
    'heraldscotland.com': 'Herald Scotland', 'theadvocate.com.au': 'The Advocate', 'express.co.uk': 'Daily Express', 'mirror.co.uk': 'Daily Mirror',
    'dailymail.co.uk': 'Daily Mail', 'thesun.co.uk': 'The Sun', 'nypost.com': 'New York Post', 'nydailynews.com': 'New York Daily News',
    'sciencealert.com': 'ScienceAlert', 'space.com': 'Space.com', 'spacenews.com': 'SpaceNews', 'phys.org': 'Phys.org', 'sciencedaily.com': 'ScienceDaily',
    'medicalxpress.com': 'Medical Xpress', 'statnews.com': 'STAT', 'kffhealthnews.org': 'KFF Health News', 'medpagetoday.com': 'MedPage Today',
    'coindesk.com': 'CoinDesk', 'cointelegraph.com': 'Cointelegraph', 'marketwatch.com': 'MarketWatch', 'barrons.com': 'Barron\'s',
    'investing.com': 'Investing.com', 'seekingalpha.com': 'Seeking Alpha', 'benzinga.com': 'Benzinga'
  };

  N.publisherFromDomain = function (domain) {
    var d = String(domain || '').toLowerCase().replace(/^www\./, '');
    if (PUBLISHER_BY_DOMAIN[d]) return PUBLISHER_BY_DOMAIN[d];
    var root = d.split('.')[0] || d;
    if (d.endsWith('.co.uk') || d.endsWith('.com.au') || d.endsWith('.co.jp')) root = d.split('.')[0];
    root = root.replace(/[-_]+/g, ' ');
    return root.replace(/\b\w/g, function (m) { return m.toUpperCase(); }) || d;
  };

  function timeoutFetch(url, ms, opts) {
    var ctrl = new AbortController();
    var to = setTimeout(function () { ctrl.abort(); }, ms || 9000);
    opts = opts || {};
    opts.signal = ctrl.signal;
    return fetch(url, opts).finally(function () { clearTimeout(to); });
  }

  function parseGdeltDate(s) {
    // "20261229T084500Z"
    var m = /^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})Z$/.exec(s || '');
    if (!m) return new Date().toISOString();
    return new Date(Date.UTC(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], +m[6])).toISOString();
  }

  async function fetchGdelt(category) {
    var q = (Solar.DATA.NEWS_QUERIES || {})[category] || Solar.DATA.NEWS_QUERIES.top;
    var url = 'https://api.gdeltproject.org/api/v2/doc/doc?query=' + encodeURIComponent(q) + '&mode=artlist&maxrecords=20&format=json&sort=datedesc&timespan=1d&showcover=1';
    var res = await timeoutFetch(url, 9000, { headers: { 'Accept': 'application/json' } });
    if (!res.ok) throw new Error('gdelt ' + res.status);
    var text = await res.text();
    var j;
    try { j = JSON.parse(text); } catch (e) { throw new Error('gdelt parse'); }
    var list = Array.isArray(j.articles) ? j.articles : [];
    return list.map(function (a, i) {
      var domain = String(a.domain || '').toLowerCase();
      return {
        id: 'g' + (a.url || i).length + '_' + i,
        title: String(a.title || '').trim(),
        url: a.url,
        publisher: N.publisherFromDomain(domain),
        domain: domain,
        cats: [category],
        published: parseGdeltDate(a.seendate),
        image: a.socialimage || '',
        summary: '',
        live: true
      };
    }).filter(function (a) { return a.title && /^https?:\/\//.test(a.url); });
  }

  async function fetchHn() {
    var res = await timeoutFetch('https://hn.algolia.com/api/v1/search?tags=front_page&hitsPerPage=10', 8000, { headers: { 'Accept': 'application/json' } });
    if (!res.ok) throw new Error('hn ' + res.status);
    var j = await res.json();
    return (j.hits || []).map(function (h, i) {
      return {
        id: 'hn' + (h.objectID || i), title: String(h.title || '').trim(),
        url: h.url || ('https://news.ycombinator.com/item?id=' + h.objectID),
        publisher: 'Hacker News', domain: 'news.ycombinator.com', cats: ['technology'],
        published: h.created_at || new Date().toISOString(), image: '', summary: '', live: true
      };
    }).filter(function (a) { return a.title; });
  }

  async function fetchSpaceflight() {
    var res = await timeoutFetch('https://api.spaceflightnewsapi.net/v4/articles/?limit=8', 8000, { headers: { 'Accept': 'application/json' } });
    if (!res.ok) throw new Error('sf ' + res.status);
    var j = await res.json();
    return (j.results || []).map(function (a, i) {
      return {
        id: 'sf' + (a.id || i), title: String(a.title || '').trim(), url: a.url,
        publisher: a.news_site || 'Spaceflight News', domain: 'spaceflightnewsapi.net', cats: ['science'],
        published: a.published_at || new Date().toISOString(), image: a.image_url || '', summary: (a.summary || '').slice(0, 200), live: true
      };
    }).filter(function (a) { return a.title && a.url; });
  }

  // Live BBC category feeds through the verified browser CORS relay (no provider names in UI).
  var BBC_BY_CAT = {
    top: 'https://feeds.bbci.co.uk/news/rss.xml',
    world: 'https://feeds.bbci.co.uk/news/world/rss.xml',
    technology: 'https://feeds.bbci.co.uk/news/technology/rss.xml',
    business: 'https://feeds.bbci.co.uk/news/business/rss.xml',
    science: 'https://feeds.bbci.co.uk/news/science_and_environment/rss.xml',
    sports: 'https://feeds.bbci.co.uk/sport/rss.xml',
    health: 'https://feeds.bbci.co.uk/news/health/rss.xml',
    culture: 'https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml'
  };

  async function fetchBbc(category) {
    var feed = BBC_BY_CAT[category] || BBC_BY_CAT.top;
    var res = await timeoutFetch('https://proxy.cors.dev/' + feed, 8000, { headers: { 'Accept': 'text/xml' } });
    if (!res.ok) throw new Error('bbc ' + res.status);
    var text = await res.text();
    var doc = new DOMParser().parseFromString(text, 'text/xml');
    if (!doc || doc.getElementsByTagName('parsererror').length) throw new Error('bbc parse');
    var nodes = doc.getElementsByTagName('item'), out = [];
    function txt(n, tag) {
      var el = n.getElementsByTagName(tag)[0];
      return el ? String(el.textContent || '').replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim() : '';
    }
    for (var i = 0; i < nodes.length && out.length < 12; i++) {
      var n = nodes[i];
      var title = txt(n, 'title');
      var link = txt(n, 'link');
      if (!title || !/^https?:\/\//i.test(link)) continue;
      var pub = txt(n, 'pubDate');
      var summary = txt(n, 'description');
      var media = n.getElementsByTagName('media:thumbnail')[0] || n.getElementsByTagName('thumbnail')[0];
      out.push({
        id: 'bbc' + category + i, title: title, url: link, publisher: 'BBC News', domain: domainOf(link) || 'bbc.com', cats: [category],
        published: pub ? new Date(pub).toISOString() : new Date().toISOString(), image: (media && media.getAttribute('url')) || '', summary: summary.slice(0, 220), live: true
      });
    }
    return out;
  }

  function domainOf(url) {
    try { return new URL(url).hostname.toLowerCase().replace(/^www\./, ''); } catch (e) { return ''; }
  }

  function snapshotFor(category) {
    var all = Solar.DATA.NEWS_FALLBACK || [];
    var out = all.filter(function (a) { return (a.cats || []).indexOf(category) >= 0; });
    return out.map(function (a) {
      return { id: a.id, title: a.title, url: a.url, publisher: a.publisher, domain: a.domain, cats: a.cats, published: a.published, image: /^https?:\/\//i.test(a.image || '') ? a.image : '', summary: a.summary, live: false };
    });
  }

  function dedupeSort(list) {
    var seen = {}, out = [];
    list.forEach(function (a) {
      var k = String(a.url || '').split('?')[0].replace(/\/+$/, '');
      if (!k || seen[k]) return;
      seen[k] = true; out.push(a);
    });
    out.sort(function (x, y) { return new Date(y.published) - new Date(x.published); });
    return out;
  }

  N.getCached = function (category) {
    if (memCache[category]) return memCache[category];
    var c = Solar.Store.state.cache || {};
    if (c.news && c.newsCat === category && c.news.length) return { articles: c.news, fetchedAt: c.newsAt || 0, live: false };
    return null;
  };

  N.getList = function (category) {
    var cached = N.getCached(category);
    if (cached && cached.articles && cached.articles.length) return cached.articles;
    return snapshotFor(category);
  };

  N.fetchNews = async function (category, force) {
    category = category || 'top';
    if (!force && memCache[category] && Date.now() - memCache[category].fetchedAt < 3 * 60000) return memCache[category];
    var liveSets = await Promise.all([
      fetchBbc(category).catch(function () { return []; }),
      category === 'technology' ? fetchHn().catch(function () { return []; }) : Promise.resolve([]),
      (category === 'science' || category === 'technology') ? fetchSpaceflight().catch(function () { return []; }) : Promise.resolve([])
    ]);
    var live = [];
    liveSets.forEach(function (arr) { if (arr && arr.length) live = live.concat(arr); });
    var liveCount = live.length;
    var snap = snapshotFor(category).map(function (a) { return Object.assign({}, a, { live: false }); });
    var merged = dedupeSort(live.concat(snap)).slice(0, 48);
    var result = { articles: merged, fetchedAt: Date.now(), live: liveCount > 0, liveCount: liveCount, category: category };
    memCache[category] = result;
    try {
      var st = Solar.Store.state;
      st.cache.news = merged.slice(0, 24);
      st.cache.newsAt = result.fetchedAt;
      st.cache.newsCat = category;
      Solar.Store.save();
    } catch (e) {}
    return result;
  };

  N.search = function (query, category) {
    var q = String(query || '').trim().toLowerCase();
    var list = N.getList(category || 'top');
    if (!q) return list;
    return list.filter(function (a) {
      return (a.title || '').toLowerCase().indexOf(q) >= 0 || (a.publisher || '').toLowerCase().indexOf(q) >= 0 || (a.summary || '').toLowerCase().indexOf(q) >= 0;
    });
  };

  N.PUBLISHER_BY_DOMAIN = PUBLISHER_BY_DOMAIN;
  Solar.News = N;
})();
