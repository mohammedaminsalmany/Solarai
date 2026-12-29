using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;
using Solar.Core.Models;

namespace Solar.Core.Services;

/// <summary>
/// Solar 4.4.0 — the mobile AI brain's search intelligence, ported faithfully from the Android
/// Solar app (Tools.shouldRunWebSearch / buildSearchQuery / formatWebSearchContext) into
/// Solar.Core:
///   • <see cref="ShouldRunWebSearch"/> is a SMART gate: it asks for a live web search ONLY when
///     the message genuinely needs current / verifiable external facts (news, weather, prices,
///     scores, releases, explicit search verbs, named real-world entities, year references…),
///     and returns false for greetings, small talk, identity questions, math, explanations,
///     coding tasks, rewrites / translations and creative prompts.
///   • <see cref="BuildSearchQuery"/> turns a conversational message into a clean, effective
///     search query (filler / question words stripped, elliptical follow-ups combined with the
///     previous user turn).
///   • <see cref="FormatWebSearchContext"/> produces the compact grounding block given to the AI
///     model cascade as a system context: today's date, numbered deduplicated sources with
///     snippets and strict instructions to write a natural, concise answer (never a raw list of
///     links, never "I cannot access the internet").
/// </summary>
public static class SearchBrain
{
    private static readonly Regex GREETING_ONLY = new(
        @"^(hi|hello|hey|yo|salam|سلام|درود|صبح بخیر|عصر بخیر|شب بخیر|good (morning|afternoon|evening)|thanks|thank you|thx|ok|okay|ممنون|مرسی|تشکر|سپاس|بله|باشه|اوکی)" +
        @"(?:[\s,!،?؟]+(?:there|how are you(?: doing)?|how's it going|what's up|whats up|who are you|you there|are you there|darlex|solar|چطوری|خوبی|حالت چطوره|سولار))*[!.,،?؟\s]*$",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex GREETING_START = new(
        @"^(hi|hello|hey|yo|good (morning|afternoon|evening)|salam|سلام)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex FOLLOW_UP_ONLY = new(
        @"^(yes|yeah|yep|no|nope|ok|okay|sure|continue|go on|keep going|more|shorter|longer|again|try again|" +
        @"regenerate|explain( more| further)?|elaborate|simplify|summari[sz]e|make it (shorter|longer|simpler|clearer)|" +
        @"more (detail|details)|tell me more|how so|why|really|perfect|great|good|nice|cool|awesome|" +
        @"ادامه( بده)?|بیشتر|کوتاه‌تر|کوتاه تر|توضیح بده|خلاصه کن|بعدی)[!.?؟\s]*$",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    /// <summary>6.1.0 — conceptual “how/why does …” / “explain / define …” questions are answered by
    /// the model directly unless a live signal (freshness, factual lookup, year) is present.</summary>
    private static readonly Regex GENERAL_CONCEPT = new(
        @"^(how|why)\s+(does|do|did|is|are|can|could|should|would|will)\b|" +
        @"^(explain|describe|define|tell me about|compare|summarize|what's the difference between|what is the difference between)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    /// <summary>6.1.0 — evergreen “what is a …” definition questions (checked after the named-entity check,
    /// so “What is the Eiffel Tower?” still searches while “What is a variable?” does not).</summary>
    private static readonly Regex GENERAL_WHAT_IS = new(
        @"^(what|who)\s+(is|are|was|were|does|do|did)\s+(a|an|the)?\s*\w+",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    /// <summary>Questions about Solar itself — answered from the identity prompt, never searched.</summary>
    private static readonly Regex IDENTITY_ONLY = new(
        @"^(who are you|who r u|what are you|what are your (capabilities|abilities|features)|what can you do|" +
        @"what is your name|what's your name|whats your name|who made you|who created you|who developed you|who built you|who owns you|" +
        @"who is your (developer|maker|creator|owner)|what (language )?model are you( using)?|what model (are you|do you use|powers you)|" +
        @"which (language )?model( are you| do you use)?|what company (developed|made|built|owns) you|what company are you from|" +
        @"where are you( based| located| from)?|where do you live|what is your (location|company|developer)|" +
        @"introduce yourself|tell me about yourself|what is your full introduction|give me your (full )?introduction|" +
        @"are you (an? )?(ai|artificial intelligence|human|robot|chatgpt|gpt|gemini|claude)|are you (really )?solar|" +
        @"what is solar( ultra)?|who is solar)\b.*[?.!؟\s]*$",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex SMALL_TALK_ONLY = new(
        @"^(how are you(?: doing)?|how's it going|how do you do|what's up|whats up|who are you|you there|are you there)[!.،?؟\s]*$",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex REWRITE_ONLY = new(
        @"^(rewrite|rephrase|paraphrase|translate|proofread|polish|shorten|summari[sz]e|make (this|it) (more )?" +
        @"(polite|formal|casual|concise|shorter|clearer))\b|" +
        @"^(fix|correct|improve|edit|update)\b.*\b(grammar|spelling|typos|text|paragraph|email|sentence|essay|letter|message|code|prompt)\b|" +
        @"^(ترجمه|بازنویسی|ویرایش|اصلاح|خلاصه)(\s|$)",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    /// <summary>Pure coding requests without a code fence ("Write a Kotlin function that...").</summary>
    private static readonly Regex CODE_TASK = new(
        @"^(write|create|implement|build|fix|debug|refactor|generate|code|make|add|change|modify)\b.*\b(function|class|method|code|script|program|app|component|composable|query|sql|regex|algorithm|bug|error|exception|test|endpoint|api)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex EXPLICIT_SEARCH = new(
        @"\b(search|google|look up|lookup|online|on the internet|news|weather|forecast|price|prices|stock|score|release date|today|tonight|yesterday|tomorrow)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex ADVICE_ONLY = new(
        @"\b(explain|define the concept|how to (write|make|create|build|code|fix|learn)|how (do|can|should) (i|you) (learn|write|make|create|build|code|fix)|write (a|an|some)|give me (an? )?(example|idea)|recipe for|suggest (some )?ideas?|motivat|essay|poem|story)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    /// <summary>Explicit live-fresh wording for a coding task that really needs current info.</summary>
    private static readonly Regex LIVE_CODING = new(
        @"\b(latest|newest|current|release date|changelog|change ?log|what's new|whats new|deprecated|migration|upgrade guide|breaking changes)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex QUESTION_WORD = new(
        @"^(who|what|when|where|which|whose|how|is|are|was|were|did|does|do|has|have|will|can)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex PRONOUN_REF = new(
        @"\b(it|its|it's|they|them|their|theirs|he|him|his|she|her|hers|this|that|these|those|there)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex WEB_STRONG = new(
        @"\b(news|headline|headlines|today|tonight|yesterday|tomorrow|latest|recent|recently|current|currently|now|nowadays|" +
        @"weather|forecast|temperature|humidity|rainfall|snowfall|storm|hurricane|earthquake|" +
        @"price|prices|pricing|cost|stock|stocks|share price|market cap|marketcap|ticker|nasdaq|dow jones|s&p 500|" +
        @"crypto|cryptocurrency|bitcoin|btc|ethereum|eth|dogecoin|solana|xrp|ripple|cardano|tether|binance|" +
        @"exchange rate|exchange rates|forex|usd|eur|gbp|jpy|cny|aed|irr|" +
        @"score|scores|scoreboard|livescore|fixture|fixtures|standings|league table|tournament|match result|match score|live match|final score|" +
        @"release|released|release date|trailer|teaser|premiere|updated|upgraded|version|versions|specs|specifications|launch|launched|announced|announcement|" +
        @"trending|breaking|live (news|scores?|results?|updates?|stream|coverage|match|price)|polls|election|elections|" +
        @"search|google|bing|look up|lookup)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex WEB_TIME = new(
        @"\b(this week|this month|this year|next week|next month|right now|at the moment|as of (today|now)|so far|up to date|up-to-date|these days)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex WEB_FACT = new(
        @"\b(who is|who was|who's|who are|who won|who wins|who will win|who leads|who owns|who made|who created|who invented|who discovered|who wrote|who sings|who plays|" +
        @"what happened|what's happening|what is happening|what is the current|what is the latest|what's the latest|what is the newest|what year|what date|what's new|" +
        @"when did|when is|when was|when's|when will|when does|" +
        @"where is|where was|where's|where are|where can i (find|buy|watch|stream)|" +
        @"how much|how old is|how old was|how tall is|how far is|how big is|how long is|how fast is|how hot is|how cold is|how many people|" +
        @"look up|find online|search online|search the web|on the web|on the internet|check online|" +
        @"population of|capital of|ceo of|founder of|owner of|net worth|president of|prime minister|mayor of|governor of|leader of|head of|richest|" +
        @"weather in|weather for|weather like|forecast for|temperature in|" +
        @"score of|score for|result of|results of|final score|next (game|match|event|release|launch|episode|season)|" +
        @"release date|release time|current version|latest version|newest version|current price|latest price|stock price|share price|market cap|exchange rate)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex WEB_YEAR = new(@"\b20(2[4-9]|30)\b", RegexOptions.Compiled | RegexOptions.CultureInvariant);

    /// <summary>Persian / Arabic live or factual query words.</summary>
    private static readonly Regex WEB_I18N = new(
        @"(اخبار|خبر|امروز|امشب|دیروز|فردا|الان|الآن|اکنون|فعلی|جدیدترین|آخرین|تازه‌ترین|تازه ترین|به‌روزرسانی|بروزرسانی|" +
        @"قیمت|نرخ|قیمت ارز|نرخ ارز|ارز دیجیتال|دلار|یورو|درهم|پوند|بیت‌کوین|بیت کوین|بیتکوین|اتریوم|بورس|سهام|رمزارز|" +
        @"هوا|آب و هوا|آب‌وهوا|پیش‌بینی هوا|پیش بینی هوا|دما|باران|برف|" +
        @"نتیجه|نتایج|بازی|لیگ|امتیاز|جدول|گلزنی|گل اول|" +
        @"نسخه|انتشار|منتشر|رونمایی|معرفی|" +
        @"جستجو|جست‌وجو|سرچ|گوگل|اینترنت|آنلاین|" +
        @"رئیس‌جمهور|رئیس جمهور|نخست‌وزیر|نخست وزیر|مدیرعامل|مدیر عامل|بنیان‌گذار|بنیانگذار|مالک|چه کسی|کیست|چیست|کجاست|چند|چه زمانی|چه موقع|" +
        @"أخبار|اليوم|الآن|الطقس|سعر|أسعار|نتيجة|نتائج|مباراة|أحدث|آخر|بحث|جوجل|رئيس|من هو|متى|أين|نسخة)",
        RegexOptions.Compiled | RegexOptions.CultureInvariant);

    /// <summary>Broad lookup topics that benefit from a live web search.</summary>
    private static readonly Regex WEB_BROAD = new(
        @"\b(meaning|definition|biography|history of|founded|founder|capital|population|net worth|height|born|died|" +
        @"cast|episode|episodes|season|schedule|timetable|timezone|distance|directions|near me|best |top \d+|review|reviews|" +
        @"comparison|compare|vs\.?|versus|symptoms|causes|treatment|side effects|ingredients|recipe|how to|" +
        @"tutorial|guide|requirements|compatibility|specifications|specs|features|pricing|free trial|discount|coupon|" +
        @"open now|opening hours|address|phone number|contact|tickets?|booking|trailer|cast|lyrics|album|box office|" +
        @"election|poll|ranking|rankings|leaderboard|table|fixtures?|results?)\b|" +
        @"(معنی|تعریف|تاریخچه|بنیان‌گذار|جمعیت|قد|متولد|بیوگرافی|بازیگران|فصل|زمان‌بندی|فاصله|آدرس|شماره تلفن|ساعت کاری|قیمت|بلیط|نقد|مقایسه)",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly Regex URL_RE = new(
        @"(?:(?:https?://|www\.)[^\s<>""'\)\]]+|\b[a-z0-9][a-z0-9\-]*(?:\.[a-z0-9\-]+)*\.(?:com|org|net|io|ai|dev|app|ir|co|uk|gov|edu|me|tv|news)(?:/[^\s<>""'\)\]]*)?)",
        RegexOptions.IgnoreCase | RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private static readonly HashSet<string> STOP_WORDS = new(StringComparer.OrdinalIgnoreCase)
    {
        "the", "a", "an", "is", "are", "was", "were", "to", "of", "in", "on", "for", "and", "or", "what", "when", "who", "how", "why",
        "where", "which", "do", "does", "did", "can", "could", "will", "would", "should", "you", "your", "me", "my", "i", "it", "its", "please",
    };

    private static readonly Regex[] QUERY_LEAD_PATTERNS =
    {
        new(@"^(hey|hi|hello|ok|okay|so|well|now)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(please|pls|plz|kindly)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(can|could|would|will|may) you( please)?\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(could|can|may) i (ask|know|get)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(tell|show|give|teach|let) me( please)?( about| what| who| when| where| how| the| if)?\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(i want to know|i'd like to know|i would like to know|i need to know|i'd like to see|do you know|do you have|i'm wondering|i was wondering|i wonder|wondering|let me know|find out|verify)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(explain|describe|summari[sz]e|list|name|define|overview of)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(what is|what's|whats|what are|what was|what were|what will|what would|what does|what do|what did)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(who is|who's|who was|who were|who are|who won|who wins|who will win)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(when is|when was|when did|when will|when does|when do|when's)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(where is|where was|where are|where's|where can i find)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(which|whose|whom)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(how much is|how much are|how much does|how much do|how much was|how much|how many|how old is|how old was|how tall is|how big is|how far is|how long is|how fast is|how hot is|how cold is|how is|how's|how are|how do|how does|how did|how can|how to)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(is|are|was|were|do|does|did|has|have|had|can|could|will|would) (there|it|the|any)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(search( for| the web| online| the internet)?|look up|lookup|google( for)?|bing( for)?|find( online| on the web| information( about| on)?| info( about| on)?| details( about| on)?)?|check online|search online|browse( for)?)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(and|but|also|now|so|ok so)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(about|on|regarding|as for)\b[\s,!]+", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^the\s+(?=\S+\s+\S+)", RegexOptions.IgnoreCase | RegexOptions.Compiled),
        new(@"^(سلام|درود|لطفا|لطفاً|میشه|می‌شه|می‌تونی|می‌تونی برام|می‌خوام بدونم|میخوام بدونم|بگو|برام بگو|بگو به من|به من بگو|آیا|خب|خب پس)(\s+سولار)?[\s،,!؟]+", RegexOptions.Compiled),
        new(@"^(چه|چی|چیه|چیست|کی|کیه|کیست|کجا|کجاست|چگونه|چطور|چطوری|چقدر|چقدره|چنده|چند|چه زمانی|چه موقع|چه خبر)(\s|$)", RegexOptions.Compiled),
    };

    private static readonly Regex QUERY_FILLER = new(
        @"\b(right now|at the moment|at this moment|as of now|as of today|for me|please|pls|plz|thanks|thank you|if possible|currently|today|tonight|now|asap)\b",
        RegexOptions.IgnoreCase | RegexOptions.Compiled);

    private static readonly Regex QUERY_NEWS_ABOUT = new(
        @"\b(news|headlines?|updates?)\s+(about|on|regarding|of)\s+",
        RegexOptions.IgnoreCase | RegexOptions.Compiled);

    private static readonly Regex VERSION_OF = new(
        @"^(?:the\s+)?(?:latest|newest|current|new)\s+version\s+of\s+(.+)$",
        RegexOptions.IgnoreCase | RegexOptions.Compiled);

    /* ------------------------------------------------------------------ URL + math helpers */

    public static List<string> ExtractUrls(string? text)
    {
        var list = new List<string>();
        if (string.IsNullOrWhiteSpace(text)) return list;
        foreach (Match m in URL_RE.Matches(text))
        {
            var u = m.Value.Trim().TrimEnd('.', ',', ';', ':', '!', '?', ')', ']', '\'');
            if (u.Length < 4) continue;
            if (!u.StartsWith("http://", StringComparison.OrdinalIgnoreCase) && !u.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
                u = "https://" + u;
            if (!list.Contains(u, StringComparer.OrdinalIgnoreCase)) list.Add(u);
        }
        return list;
    }

    /// <summary>True when the whole message is just a math question/expression (no research needed).</summary>
    public static bool IsPureMath(string? prompt)
    {
        var raw = (prompt ?? "").Trim();
        if (raw.Length == 0) return false;
        var t = Regex.Replace(raw.ToLowerInvariant(), @"^(what is|what's|whats|what are|calculate|compute|evaluate|solve|how much is|how much|please)\b", "").Trim();
        t = t.Replace("?", "").Replace("=", "").Trim();
        if (t.Length == 0 || !t.Any(char.IsDigit)) return false;
        // percentage questions like "25% of 50" are math too
        var pct = Regex.Match(t, @"^([\d.]+)\s*%\s*of\s*([\d.]+)$");
        if (pct.Success && double.TryParse(pct.Groups[1].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out _) &&
            double.TryParse(pct.Groups[2].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out _)) return true;
        if (!Regex.IsMatch(t, @"^[-+*/%().,\s\d]+$")) return false;
        if (!Regex.IsMatch(t, @"[+\-*/%]")) return false;
        var expr = t.Replace(",", "").Replace("×", "*").Replace("÷", "/");
        return MathEval.TryEvaluate(expr, out _);
    }

    /* ------------------------------------------------------------------ smart search gate */

    /// <summary>
    /// The mobile Solar smart trigger: true only for real-world / current / factual lookup
    /// questions, false for greetings, small talk, follow-ups, identity questions, pure math,
    /// code-fenced work, rewrites/translations and plain coding or explanation prompts.
    /// </summary>
    public static bool ShouldRunWebSearch(string? prompt, IReadOnlyList<ChatMessage>? history = null)
    {
        var raw = (prompt ?? "").Trim();
        if (raw.Length == 0) return false;
        var text = raw.ToLowerInvariant();

        // Pure greetings / thanks (English + Persian / Arabic)
        if (GREETING_ONLY.IsMatch(text)) return false;
        // Short conversational greetings like "hi, how are you?" never search
        if (text.Length <= 48 && GREETING_START.IsMatch(text) && !WEB_STRONG.IsMatch(text) && !WEB_FACT.IsMatch(text)) return false;
        // Short conversational follow-ups ("yes", "continue", "more", …)
        if (FOLLOW_UP_ONLY.IsMatch(text)) return false;
        // Questions about Solar itself are answered from the identity prompt
        if (IDENTITY_ONLY.IsMatch(text)) return false;
        if (SMALL_TALK_ONLY.IsMatch(text)) return false;
        // An explicit URL pasted in the message always triggers page reading
        if (ExtractUrls(raw).Count > 0) return true;
        // Pure math expressions are handled by the automatic calculator
        if (IsPureMath(text)) return false;

        var i18n = WEB_I18N.IsMatch(text);
        var fresh = WEB_STRONG.IsMatch(text) || WEB_TIME.IsMatch(text);
        var fact = WEB_FACT.IsMatch(text) || WEB_YEAR.IsMatch(text);

        // A code fence only skips when no real-world lookup signal is present.
        if (text.Contains("```") && !fresh && !i18n && !EXPLICIT_SEARCH.IsMatch(text) && !fact) return false;
        // Simple rewrites / translations of pasted text
        if (REWRITE_ONLY.IsMatch(text) && !fresh && !i18n && !fact && !raw.Contains('?')) return false;
        // Pure coding tasks without a fence (unless the message asks for live info)
        if (CODE_TASK.IsMatch(text) && !i18n && !fact && !EXPLICIT_SEARCH.IsMatch(text))
        {
            var liveAsk = WEB_TIME.IsMatch(text) || raw.Contains('?') || LIVE_CODING.IsMatch(text);
            if (!liveAsk) return false;
        }
        if (fresh || i18n) return true;
        if (fact) return true;
        // 6.1.0 — conceptual / definition questions never waste a search round-trip.
        if (GENERAL_CONCEPT.IsMatch(text)) return false;
        if (LooksLikeEntityQuestion(raw)) return true;
        if (WEB_BROAD.IsMatch(text)) return true;
        if (GENERAL_WHAT_IS.IsMatch(text) && !fresh && !fact && !i18n) return false;

        // Any real question that is not small talk, identity, math, advice or a pure rewrite/code task.
        if (!ADVICE_ONLY.IsMatch(text) && (raw.Contains('?') || QUESTION_WORD.IsMatch(text)))
        {
            if (Regex.Split(text.Trim(), @"\s+").Length >= 2 && raw.Length is >= 8 and <= 400) return true;
        }
        // Elliptical follow-up that depends on an earlier live question ("and its release date?")
        if (history is { Count: > 0 } && IsEllipticalPrompt(text))
        {
            var prev = PreviousUserText(history, raw);
            if (prev.Length > 0 && ShouldRunWebSearch(prev)) return true;
        }
        return false;
    }

    private static bool LooksLikeEntityQuestion(string raw)
    {
        var t = raw.Trim();
        if (!t.Contains('?') || t.Length > 140) return false;
        var lower = t.ToLowerInvariant();
        if (ADVICE_ONLY.IsMatch(lower)) return false;
        if (!QUESTION_WORD.IsMatch(lower)) return false;
        var words = Regex.Split(t, @"\s+");
        for (int i = 1; i < words.Length; i++)
        {
            var w = words[i].Trim(',', '.', '?', '!', '"', '\'', '(', ')', ':', ';', '،', '؟');
            if (w.Length >= 2 && char.IsUpper(w[0]) && w.Skip(1).Any(char.IsLetter)) return true;
        }
        return false;
    }

    private static List<string> ContentWords(string s)
        => Regex.Split(s.ToLowerInvariant(), @"[^\p{L}\p{N}]+").Where(w => w.Length > 1 && !STOP_WORDS.Contains(w)).ToList();

    private static bool IsEllipticalPrompt(string text)
    {
        if (PRONOUN_REF.IsMatch(text)) return true;
        if (ContentWords(text).Count <= 2) return true;
        return Regex.IsMatch(text, @"^(and|what about|how about|also|but|or|plus)\b", RegexOptions.IgnoreCase);
    }

    private static string PreviousUserText(IReadOnlyList<ChatMessage> history, string current)
    {
        var cur = current.Trim();
        for (int i = history.Count - 1; i >= 0; i--)
        {
            var m = history[i];
            if (m.Role != ChatRole.User) continue;
            var t = (m.Content ?? "").Trim();
            if (t.Length == 0 || t == cur) continue;
            return t;
        }
        return "";
    }

    /* ------------------------------------------------------------------ clean query builder */

    private static string CleanQueryText(string prompt)
    {
        var q = Regex.Replace(prompt ?? "", @"\s+", " ").Trim();
        if (q.Length == 0) return "";
        q = QUERY_NEWS_ABOUT.Replace(q, m => m.Groups[1].Value + " ").Trim();
        for (int guard = 0; guard < 8; guard++)
        {
            bool changed = false;
            foreach (var re in QUERY_LEAD_PATTERNS)
            {
                var m = re.Match(q);
                if (m.Success && m.Index == 0 && m.Length > 0)
                {
                    q = q[m.Length..].Trim();
                    changed = true;
                }
            }
            if (!changed) break;
        }
        q = QUERY_FILLER.Replace(q, " ");
        q = Regex.Replace(q, @"\s+", " ").Trim();
        q = q.Trim('?', '؟', '!', '.', ',', '،', ';', ':', '"', '\'', '(', ')', '-', '—');
        return Regex.Replace(q, @"\s+", " ").Trim();
    }

    /// <summary>
    /// Turns a conversational user message (with optional chat history) into a clean, effective
    /// search query: filler and question words stripped, named entities/dates kept, and
    /// elliptical follow-up questions ("when is it released?") combined with the previous turn.
    /// </summary>
    public static string BuildSearchQuery(string? prompt, IReadOnlyList<ChatMessage>? history = null)
    {
        var raw = (prompt ?? "").Trim();
        if (raw.Length == 0) return "";
        var q = CleanQueryText(raw);
        if (q.Length == 0) q = Regex.Replace(raw, @"\s+", " ").Trim();

        var lowerQ = q.ToLowerInvariant();
        var elliptical = IsEllipticalPrompt(lowerQ) || PRONOUN_REF.IsMatch(lowerQ);
        if (history is { Count: > 0 } && elliptical)
        {
            var prevRaw = PreviousUserText(history, raw);
            if (prevRaw.Length > 0)
            {
                var prevQ = CleanQueryText(prevRaw);
                if (prevQ.Length == 0) prevQ = prevRaw;
                if (prevQ.Length > 0)
                {
                    var seen = new HashSet<string>(Regex.Split(prevQ.ToLowerInvariant(), @"\W+").Where(s => s.Length > 0));
                    var skip = new HashSet<string> { "it", "its", "it's", "they", "them", "their", "theirs", "he", "him", "his", "she", "her", "hers", "this", "that", "these", "those", "there", "one", "ones" };
                    var extra = new List<string>();
                    foreach (var tok in Regex.Split(q, @"\s+"))
                    {
                        if (tok.Length == 0) continue;
                        var key = tok.ToLowerInvariant().Trim('.', ',', '?', '؟');
                        if (key.Length > 1 && !skip.Contains(key) && seen.Add(key)) extra.Add(tok);
                    }
                    q = (prevQ + (extra.Count > 0 ? " " + string.Join(" ", extra) : "")).Trim();
                }
            }
        }

        var versionOf = VERSION_OF.Match(q);
        if (versionOf.Success)
        {
            var entity = versionOf.Groups[1].Value.Trim().TrimEnd('?', '؟').Trim();
            if (entity.Length > 0) q = $"latest {entity} version";
        }
        if (q.Length > 160)
        {
            var cut = q.LastIndexOf(' ', 160);
            q = q[..(cut > 60 ? cut : 160)].Trim();
        }
        return q;
    }

    /* ------------------------------------------------------------------ grounding block for the AI */

    /// <summary>
    /// The grounding block handed to the AI model cascade when a search ran: today's real date,
    /// the cleaned query, numbered deduplicated sources with snippets and instructions to write
    /// one natural, concise, intelligent answer — never a raw list of links.
    /// </summary>
    public static string FormatWebSearchContext(string query, SearchReport report, DateTime? nowUtc = null, int max = 6)
    {
        var items = report.Items.Take(max).ToList();
        var inv = CultureInfo.InvariantCulture;
        var now = (nowUtc ?? DateTime.UtcNow);
        var sb = new StringBuilder();
        sb.Append("[Live web search results — collected just now on ").Append(now.ToString("dddd, d MMMM yyyy 'at' HH:mm 'UTC'", inv))
          .Append(" · Query: \"").Append(query).Append("\"]\n");
        sb.Append("Today's date is ").Append(now.ToString("yyyy-MM-dd", inv)).Append(".\n\n");
        sb.Append("GROUNDING INSTRUCTIONS — follow these for this reply:\n");
        sb.Append("1. These results were fetched live from the internet seconds ago for the user's question. Treat them as the authoritative, up-to-date facts for this answer.\n");
        sb.Append("2. Answer the user's question directly using these facts. Prefer the newest dated information when sources differ, and mention dates when recency matters.\n");
        sb.Append("3. Do NOT say you cannot access the internet, lack real-time information, cannot browse, or only have knowledge up to a cutoff — you already have live results above. Do not tell the user to search elsewhere.\n");
        sb.Append("4. Write ONE natural, direct, concise answer in your own words (a few short sentences or a short list at most). Mention a source name naturally when helpful (e.g. \"according to Reuters\"). Never paste raw URLs, markdown links or [1] citation tags — source links are attached automatically in a Sources card below the reply.\n");
        sb.Append("5. Never dump the results as a bullet list of headlines and links, and never reply that you lack the results — the sources below ARE the live results; summarize what matters from them now. If they only partly answer the question, give what they show and say briefly what is still unclear instead of refusing.\n");
        sb.Append("6. When you use these sources, mention the real website name naturally and never mention the tools, engines or processes used to search.\n\n");
        sb.Append("Sources (numbered, newest and most relevant first):\n");
        int n = 1;
        foreach (var it in items)
        {
            sb.Append('[').Append(n).Append("] ").Append(it.Title);
            if (!string.IsNullOrWhiteSpace(it.Published)) sb.Append(" (").Append(it.Published).Append(')');
            var parts = new List<string>();
            if (!string.IsNullOrWhiteSpace(it.Publisher)) parts.Add("Source: " + it.Publisher);
            if (!string.IsNullOrWhiteSpace(it.Url)) parts.Add(it.Url);
            if (parts.Count > 0) sb.Append(" — ").Append(string.Join(" — ", parts));
            sb.Append('\n');
            if (!string.IsNullOrWhiteSpace(it.Snippet)) sb.Append("Snippet: ").Append(TextUtil.Truncate(it.Snippet, 280)).Append('\n');
            if (n < items.Count) sb.Append('\n');
            n++;
        }
        return sb.ToString().TrimEnd();
    }

    /// <summary>Grounding block for a news digest: the top headlines handed to the AI to summarize.</summary>
    public static string FormatNewsContext(IReadOnlyList<NewsArticle> articles, DateTime nowLocal, int max = 8)
    {
        var inv = CultureInfo.InvariantCulture;
        var sb = new StringBuilder();
        sb.Append("[Today's top news — fetched live on ").Append(nowLocal.ToString("dddd, d MMMM yyyy 'at' HH:mm", inv)).Append("]\n");
        sb.Append("Answer with a short, natural, intelligent briefing: the 3–5 stories that matter most, one crisp line each in your own words, then one closing sentence. Never paste raw URLs or [1] tags.\n\n");
        int n = 1;
        foreach (var a in articles.Take(max))
        {
            sb.Append('[').Append(n).Append("] ").Append(a.Title).Append(" — ").Append(a.Publisher);
            if (a.Published is not null) sb.Append(" (").Append(TextUtil.TimeAgo(a.Published)).Append(')');
            sb.Append('\n');
            if (!string.IsNullOrWhiteSpace(a.Summary)) sb.Append("    ").Append(TextUtil.Truncate(a.Summary, 220)).Append('\n');
            sb.Append("    ").Append(a.Url).Append('\n');
            n++;
        }
        return sb.ToString().TrimEnd();
    }
}
