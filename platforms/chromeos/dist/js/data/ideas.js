// Solar Ideas — 36 curated prompt cards across 7 categories (from Solar 6.1.0 IdeasData.cs).
window.Solar = window.Solar || {}; Solar.DATA = Solar.DATA || {};

Solar.DATA.IDEA_CATEGORIES = ["All", "Writing", "Coding", "Research", "Productivity", "Creative", "Daily"];

Solar.DATA.IDEAS = [
  { id: "i1",  cat: "Creative",     icon: "i-palette",             title: "A quiet winter morning, as a painting", prompt: "Generate an image of a quiet winter morning, soft light, photorealistic" },
  { id: "i2",  cat: "Creative",     icon: "i-wand",                title: "An app icon for a notes app",           prompt: "Design an image of a calm notes app icon, minimal and modern" },
  { id: "i3",  cat: "Creative",     icon: "i-magic",               title: "An emblem for a running club",          prompt: "Create a picture of a neighborhood running club emblem, bold and friendly" },
  { id: "i4",  cat: "Creative",     icon: "i-notes",               title: "A lighthouse keeper’s last night",      prompt: "Write a short story about a lighthouse keeper’s last night on the job. Keep it under 300 words." },
  { id: "i5",  cat: "Writing",      icon: "i-pen",                 title: "A boring update, made warm",            prompt: "Turn a boring project update into a warm three-line note. Ask me for the raw details first." },
  { id: "i6",  cat: "Writing",      icon: "i-mail",                title: "Five titles for a newsletter",          prompt: "Give me five strong, specific titles for a personal newsletter about everyday technology." },
  { id: "i7",  cat: "Creative",     icon: "i-chart",               title: "A friendly robot at work",              prompt: "Generate an image of a friendly little robot helping at a sunny desk, warm colors" },
  { id: "i8",  cat: "Writing",      icon: "i-mail",                title: "Follow-up after a meeting",             prompt: "Draft a crisp follow-up email after a meeting. I’ll tell you who I met and what we decided." },
  { id: "i9",  cat: "Productivity", icon: "i-notes",               title: "This week in three bullets",            prompt: "Ask me what I did this week, then summarize it into three clear bullet points." },
  { id: "i10", cat: "Writing",      icon: "i-pen",                 title: "Half as long, twice as clear",          prompt: "Rewrite a long message to be half as long and twice as clear. Paste it below or ask me for it." },
  { id: "i11", cat: "Productivity", icon: "i-help",                title: "Five questions before a big call",      prompt: "Prepare a five-question checklist I can ask before a big client call." },
  { id: "i12", cat: "Productivity", icon: "i-chartBold",           title: "Two offers, one clear table",           prompt: "Help me make a decision matrix to compare two job offers. Ask for the details first." },
  { id: "i13", cat: "Research",     icon: "i-globe",               title: "How GPS knows where you are",           prompt: "Explain how GPS finds your position, in plain words, with one simple analogy." },
  { id: "i14", cat: "Research",     icon: "i-calculator",          title: "The 20% of statistics that matters",    prompt: "Teach me the 20% of statistics that matters most in daily life and at work." },
  { id: "i15", cat: "Research",     icon: "i-globe",               title: "World capitals quiz",                   prompt: "Quiz me on world capitals, one question at a time. Wait for my answer before moving on." },
  { id: "i16", cat: "Productivity", icon: "i-keyboard",            title: "Touch typing in seven days",            prompt: "Give me a practical seven-day plan to learn touch typing in 20 minutes a day." },
  { id: "i17", cat: "Research",     icon: "i-bolt",                title: "Interest rates, explained simply",      prompt: "Explain interest rates like I’m fifteen, with one real example." },
  { id: "i18", cat: "Coding",       icon: "i-code",                title: "Review a function for bugs",            prompt: "Review the code I paste for bugs, edge cases, and readable names. Be specific and kind." },
  { id: "i19", cat: "Coding",       icon: "i-code",                title: "What is a REST API?",                   prompt: "Explain what a REST API is with a tiny example in plain English." },
  { id: "i20", cat: "Coding",       icon: "i-code",                title: "Rename files by date in Python",        prompt: "Write a friendly Python script that renames every file in a folder by its modification date, with a dry-run option." },
  { id: "i21", cat: "Coding",       icon: "i-code",                title: "Bash to readable JavaScript",           prompt: "Turn a small bash command into readable JavaScript with comments. I’ll paste the command." },
  { id: "i22", cat: "Coding",       icon: "i-data",                title: "Design a small database schema",        prompt: "Ask me questions about a small app, then design a clean database schema and explain the choices." },
  { id: "i23", cat: "Productivity", icon: "i-tabTasks",            title: "Plan my day around three priorities",   prompt: "Help me plan my day. Ask about my top three priorities first, then write a simple hour-by-hour plan." },
  { id: "i24", cat: "Daily",        icon: "i-calendar",            title: "A weekend with one long walk",          prompt: "Build me a relaxed weekend plan with one long walk, one long read, and good food — no rushing." },
  { id: "i25", cat: "Productivity", icon: "i-calendar",            title: "A 30-day habit plan",                   prompt: "Outline a 30-day plan to build one small daily habit. Ask me which habit first." },
  { id: "i26", cat: "Daily",        icon: "i-sun",                 title: "A low-cost weekend in New York",        prompt: "Plan a low-cost weekend in New York City with a mix of walks, parks, and good cheap food." },
  { id: "i27", cat: "Daily",        icon: "i-bag",                 title: "Eggs, rice, and tomatoes",              prompt: "What should I cook with eggs, rice, and tomatoes? Give me one easy recipe and a backup idea." },
  { id: "i28", cat: "Writing",      icon: "i-mail",                title: "Reschedule an appointment politely",    prompt: "Draft a polite message to reschedule an appointment by one week. Keep it short and friendly." },
  { id: "i29", cat: "Daily",        icon: "i-notes",               title: "A ten-minute clean-up routine",        prompt: "Give me a realistic ten-minute daily clean-up routine for a small apartment." },
  { id: "i30", cat: "Research",     icon: "i-devices",             title: "Compare two phones honestly",           prompt: "Help me compare two phones by what actually matters: battery, camera, software support, and price. Ask me which two." },
  { id: "i31", cat: "Writing",      icon: "i-sound",               title: "A birthday note that sounds like me",   prompt: "Help me write a short birthday note for a close friend that sounds warm and natural, not cheesy. Ask me about them first." },
  { id: "i32", cat: "Daily",        icon: "i-sun",                 title: "What to wear today, from the weather",  prompt: "What’s the weather like today? What should I wear?" },
  { id: "i33", cat: "Research",     icon: "i-tabNews",             title: "Today’s news in five lines",            prompt: "Summarize the top news stories today and tell me what matters, in five lines." },
  { id: "i34", cat: "Creative",     icon: "i-eye",                 title: "A photo, described and explained",      prompt: "I’ll attach a photo. Describe what is in it and tell me anything interesting about it." },
  { id: "i35", cat: "Coding",       icon: "i-doc",                 title: "Explain this file to me",               prompt: "I’ll attach a file. Explain what it contains, its structure, and anything unusual about it." },
  { id: "i36", cat: "Productivity", icon: "k-shield_check_linear", title: "A simple privacy checklist",            prompt: "Give me a practical weekly privacy checklist for my phone and computer — short and doable." }
];

Solar.DATA.GREETINGS = {
  time: [
    ["Good morning", [5, 6, 7, 8, 9, 10, 11]],
    ["Good afternoon", [12, 13, 14, 15, 16, 17]],
    ["Good evening", [18, 19, 20, 21, 22]],
    ["Good day", [6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18]],
    ["Late-night thoughts?", [22, 23, 0, 1, 2, 3, 4]],
    ["Up late tonight?", [22, 23, 0, 1, 2, 3, 4]]
  ],
  checkIns: ["How are you?", "How's your day going?", "How have you been?", "Hope you're doing well.", "Good to see you.", "Nice to see you again."],
  prompts: ["What's on your mind?", "What are we working on?", "Ready when you are.", "Tell me what you need.", "Where should we start?", "Need a hand with something?", "Got a quick question?", "Thinking through something?", "Fresh page, fresh start.", "What's next today?"],
  anonymous: ["Anonymous chat", "Nothing here is saved", "A quiet, private chat", "Off the record"]
};

Solar.DATA.pickGreeting = function (now, anonymous, index) {
  var pool = [];
  if (anonymous) {
    pool = Solar.DATA.GREETINGS.anonymous.slice();
  } else {
    var h = now.getHours();
    Solar.DATA.GREETINGS.time.forEach(function (g) { if (g[1].indexOf(h) >= 0) pool.push(g[0]); });
    pool = pool.concat(Solar.DATA.GREETINGS.checkIns, Solar.DATA.GREETINGS.prompts);
  }
  return pool[Math.abs(index) % pool.length];
};

// WMO weather codes → label + glyph key (from WeatherEngine.cs)
Solar.DATA.WMO = {
  0: ["Clear sky", "sun"], 1: ["Mainly clear", "sun"], 2: ["Partly cloudy", "partly"], 3: ["Overcast", "cloud"],
  45: ["Fog", "fog"], 48: ["Fog", "fog"], 51: ["Drizzle", "drizzle"], 53: ["Drizzle", "drizzle"], 55: ["Drizzle", "drizzle"],
  56: ["Freezing drizzle", "drizzle"], 57: ["Freezing drizzle", "drizzle"], 61: ["Light rain", "rain"], 63: ["Rain", "rain"],
  66: ["Light rain", "rain"], 67: ["Rain", "rain"], 71: ["Snow", "snow"], 73: ["Snow", "snow"], 75: ["Snow", "snow"],
  77: ["Snow", "snow"], 80: ["Rain showers", "rain"], 81: ["Rain showers", "rain"], 82: ["Rain showers", "rain"],
  85: ["Snow showers", "snow"], 86: ["Snow showers", "snow"], 95: ["Thunderstorm", "storm"], 96: ["Thunderstorm", "storm"], 99: ["Thunderstorm", "storm"]
};
Solar.DATA.weatherLabel = function (code, isDay) {
  var w = Solar.DATA.WMO[code];
  if (!w) return ["Partly cloudy", "partly"];
  var glyph = w[1];
  if (isDay === false && code <= 1) glyph = "moon";
  return [w[0], glyph];
};

Solar.DATA.MARKET_TICKERS = [
  { key: "sp500",  symbol: "^GSPC",  name: "S&P 500",   quote: ".INX:INDEXSP",  google: "https://www.google.com/finance/quote/.INX:INDEXSP" },
  { key: "nasdaq", symbol: "^IXIC",  name: "NASDAQ",    quote: ".IXIC:INDEXNASDAQ", google: "https://www.google.com/finance/quote/.IXIC:INDEXNASDAQ" },
  { key: "dow",    symbol: "^DJI",   name: "Dow Jones", quote: ".DJI:INDEXDJX",  google: "https://www.google.com/finance/quote/.DJI:INDEXDJX" },
  { key: "aapl",   symbol: "AAPL",   name: "Apple",     quote: "AAPL",           google: "https://www.google.com/finance/quote/AAPL:NASDAQ" },
  { key: "nvda",   symbol: "NVDA",   name: "NVIDIA",    quote: "NVDA",           google: "https://www.google.com/finance/quote/NVDA:NASDAQ" },
  { key: "btc",    symbol: "BTC-USD", name: "Bitcoin",  quote: "BTC-USD",        google: "https://www.google.com/finance/quote/BTC-USD" }
];

Solar.DATA.FX_PAIRS = [
  { key: "eurusd", symbol: "EURUSD=X", name: "EUR/USD", base: "EUR", quote: "USD", invert: false, google: "https://www.google.com/finance/quote/EUR-USD" },
  { key: "gbpusd", symbol: "GBPUSD=X", name: "GBP/USD", base: "GBP", quote: "USD", invert: false, google: "https://www.google.com/finance/quote/GBP-USD" },
  { key: "usdjpy", symbol: "JPY=X",    name: "USD/JPY", base: "USD", quote: "JPY", invert: false, google: "https://www.google.com/finance/quote/USD-JPY" },
  { key: "usdchf", symbol: "CHF=X",    name: "USD/CHF", base: "USD", quote: "CHF", invert: false, google: "https://www.google.com/finance/quote/USD-CHF" },
  { key: "usdcad", symbol: "CAD=X",    name: "USD/CAD", base: "USD", quote: "CAD", invert: false, google: "https://www.google.com/finance/quote/USD-CAD" },
  { key: "usdaud", symbol: "AUDUSD=X", name: "USD/AUD", base: "USD", quote: "AUD", invert: true,  google: "https://www.google.com/finance/quote/USD-AUD" }
];

Solar.DATA.NEWS_CATEGORIES = [
  { key: "top", label: "Top" }, { key: "world", label: "World" }, { key: "technology", label: "Tech" },
  { key: "business", label: "Business" }, { key: "science", label: "Science" }, { key: "sports", label: "Sports" },
  { key: "health", label: "Health" }, { key: "culture", label: "Culture" }
];

Solar.DATA.NEWS_QUERIES = {
  top: 'sourcelang:english (breaking OR "top stories" OR headlines OR world)',
  world: 'sourcelang:english (world OR international OR diplomacy OR conflict)',
  technology: 'sourcelang:english (technology OR software OR "artificial intelligence" OR cyber)',
  business: 'sourcelang:english (business OR economy OR markets OR finance)',
  science: 'sourcelang:english (science OR researchers OR spacecraft OR climate)',
  sports: 'sourcelang:english (sports OR football OR basketball OR tennis)',
  health: 'sourcelang:english (health OR medicine OR hospital OR disease)',
  culture: 'sourcelang:english (culture OR arts OR music OR film OR books)'
};

// ===================================================================================
// Solar 6.5.0 — Android 3.4.7 IdeasCatalog (IdeasCatalog.kt) + HomeGreetings (3.3.2)
// Used by the mobile (< 900 px) layout so the Ideas tab and the empty Chat greeting
// match the real Solar for Android 3.4.7 app (six sections, Pinned, 26-line pool).
// ===================================================================================
Solar.DATA.ANDROID_IDEAS = {
  sections: [
    { title: "Daily Starters", tagline: "A quick, useful start to your day", ideas: [
      { id: "daily-brief", title: "My day at a glance", text: "Give me a short, useful brief for today: the date, a one-line motivation, and the three most important things I should focus on. Keep it under 120 words." },
      { id: "daily-plan", title: "Plan my day", text: "Help me plan today. Ask me for my top priorities if I haven't listed them, then build a simple hour-by-hour plan with short breaks." },
      { id: "daily-explain", title: "Explain something simply", text: "Pick one interesting idea from science or technology and explain it to me in plain language, like I'm hearing it for the first time." },
      { id: "daily-quote", title: "Thought for the day", text: "Share one short, practical idea or habit that can make today better, and one concrete way to try it." },
      { id: "daily-recap", title: "End-of-day recap", text: "Ask me three quick questions about my day, then summarize what went well and one small thing to improve tomorrow." }
    ]},
    { title: "Research & News", tagline: "Search-aware prompts that pull live sources", ideas: [
      { id: "res-brief", title: "Topic briefing", text: "Give me a clear briefing on a topic I name: the key facts, why it matters now, the main opposing views, and the latest developments. Use live sources and keep it structured with short headings." },
      { id: "res-compare", title: "Compare two things", text: "Compare two things I name side by side: strengths, weaknesses, cost, and a plain recommendation for who each one is best for." },
      { id: "res-factcheck", title: "Check a claim", text: "Check this claim against reliable, recent sources and tell me whether it is true, false, misleading, or unverified — with a short explanation of the evidence." },
      { id: "res-news", title: "Explain the news", text: "Summarize the top news stories about a subject I name today: three to five bullet points, each with what happened and why it matters." },
      { id: "res-deep", title: "Go deeper", text: "Take a question I ask and give me a beginner answer first, then a deeper technical explanation, then three follow-up questions worth asking." }
    ]},
    { title: "Writing & Editing", tagline: "Sharper words, faster", ideas: [
      { id: "wri-polish", title: "Polish my text", text: "Rewrite the text I paste so it is clear, natural and concise. Keep my meaning and tone, fix grammar, and show the final version only." },
      { id: "wri-email", title: "Draft an email", text: "Write a short, polite email for the situation I describe. Give me a clear subject line and a version I can send as-is." },
      { id: "wri-summary", title: "Summarize a text", text: "Summarize the text I paste in 3 to 5 bullet points, then give me one sentence I could use to describe it to someone else." },
      { id: "wri-rewrite", title: "Change the tone", text: "Rewrite what I give you in a different tone (more formal, friendlier, or shorter — I'll say which). Keep the facts the same." },
      { id: "wri-outline", title: "Outline an article", text: "Create a clean outline for an article or post about the topic I give you: a working title, an introduction hook, three to five sections, and a closing point." }
    ]},
    { title: "Code & Tech", tagline: "Debug, learn and build faster", ideas: [
      { id: "code-review", title: "Review my code", text: "Review the code I paste for bugs, edge cases, performance and readability. List issues by severity, then give a corrected version." },
      { id: "code-explain", title: "Explain this code", text: "Explain how the code I paste works, step by step, in plain language — and point out anything risky or unusual." },
      { id: "code-build", title: "Build a small app", text: "Help me build a small project: ask what platform I want if needed, then give me a step-by-step plan and the starter code." },
      { id: "code-error", title: "Fix an error", text: "I'll paste an error message or stack trace. Explain what it means in one paragraph, then give the most likely fix and how to verify it." },
      { id: "code-learn", title: "Learn a concept", text: "Teach me a programming concept I name with a tiny working example, a common mistake beginners make, and one short exercise." }
    ]},
    { title: "Planning & Productivity", tagline: "Turn intentions into clear next steps", ideas: [
      { id: "plan-project", title: "Break down a project", text: "Break a goal I describe into milestones, tasks and a realistic timeline. Put the very next step first." },
      { id: "plan-trip", title: "Plan a trip", text: "Plan a short trip for the destination and dates I give you: a day-by-day outline, travel tips, and a checklist of what to pack and book." },
      { id: "plan-prioritize", title: "Prioritize my tasks", text: "I'll list everything I need to do. Sort it by impact and urgency, tell me what to do first, and what I can safely drop or delay." },
      { id: "plan-meal", title: "Meal plan", text: "Make a simple 3-day meal plan for the preferences I give you, including a short shopping list." },
      { id: "plan-habit", title: "Build a habit", text: "Design a small daily habit plan for a goal I name: the trigger, the minimum action, and how to track it for 30 days." }
    ]},
    { title: "Creative & Fun", tagline: "Ideas, stories and a little fun", ideas: [
      { id: "cre-brainstorm", title: "Brainstorm 10 ideas", text: "Give me 10 creative but practical ideas for the topic I give you. One line each, the boldest idea last." },
      { id: "cre-story", title: "Start a story", text: "Write a short, vivid opening paragraph for a story with the theme or setting I give you — then ask me what should happen next." },
      { id: "cre-name", title: "Name something", text: "Suggest 10 strong names for the project, business or thing I describe, with a one-line reason for each." },
      { id: "cre-image", title: "Create an image", text: "Create an image of a cozy sunset over a calm sea with soft clouds, in a clean, warm style." },
      { id: "cre-joke", title: "Tell me something light", text: "Tell me a short, clever joke or fun fact about a topic I choose — then one more if I liked it." }
    ]}
  ]
};

// HomeGreetings.kt (Solar 3.3.2) — time-aware + check-ins + open prompts + anonymous pool
Solar.DATA.ANDROID_GREETINGS = {
  time: [
    ["Good morning", [5, 6, 7, 8, 9, 10, 11]],
    ["Good afternoon", [12, 13, 14, 15, 16, 17]],
    ["Good evening", [18, 19, 20, 21, 22]],
    ["Good day", [6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18]],
    ["Late-night thoughts?", [22, 23, 0, 1, 2, 3, 4]],
    ["Up late tonight?", [22, 23, 0, 1, 2, 3, 4]]
  ],
  checkIns: ["How are you?", "How's your day going?", "How have you been?", "Hope you're doing well.", "Good to see you.", "Nice to see you again."],
  prompts: ["What's on your mind?", "What are we working on?", "Ready when you are.", "Tell me what you need.", "Where should we start?", "Anything I can take off your plate?", "Need a hand with something?", "Got a quick question?", "Let's figure something out.", "Thinking through something?", "Fresh page, fresh start.", "What's next today?", "Just say the word.", "Here if you need anything."],
  anonymous: ["Private chat ready.", "Nothing saved here.", "How can I help?", "Off the record.", "Nothing kept here.", "Quiet and private."]
};

/** Android 3.3.2 greeting picker: eligible pool for the local hour, never repeats `previous`. */
Solar.DATA.pickAndroidGreeting = function (now, anonymous, previous) {
  var G = Solar.DATA.ANDROID_GREETINGS;
  var pool;
  if (anonymous) {
    pool = G.anonymous.slice();
  } else {
    var h = now.getHours();
    pool = [];
    G.time.forEach(function (g) { if (g[1].indexOf(h) >= 0) pool.push(g[0]); });
    pool = pool.concat(G.checkIns, G.prompts);
  }
  var fresh = pool;
  if (pool.length > 1 && previous) {
    fresh = pool.filter(function (x) { return x !== previous; });
    if (!fresh.length) fresh = pool;
  }
  return fresh[Math.floor(Math.random() * fresh.length)];
};
