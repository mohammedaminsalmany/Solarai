// Solar for macOS 6.0.0 — The mobile AI brain's search intelligence, ported faithfully from the
// Android Solar app into SolarCore:
//   • shouldRunWebSearch is a SMART gate: it asks for a live web search ONLY when the message
//     genuinely needs current / verifiable external facts.
//   • buildSearchQuery turns a conversational message into a clean, effective search query.
//   • formatWebSearchContext produces the compact grounding block given to the AI cascade.
// Parity with Solar for Windows 6.0.0 SearchBrain.cs.
import Foundation

public enum SearchBrain {
    private static let greetingOnly = RegexBox(
        "^(hi|hello|hey|yo|salam|سلام|درود|صبح بخیر|عصر بخیر|شب بخیر|good (morning|afternoon|evening)|thanks|thank you|thx|ok|okay|ممنون|مرسی|تشکر|سپاس|بله|باشه|اوکی)" +
        "(?:[\\s,!،?؟]+(?:there|how are you(?: doing)?|how's it going|what's up|whats up|who are you|you there|are you there|darlex|solar|چطوری|خوبی|حالت چطوره|سولار))*[!.,،?؟\\s]*$",
        [.caseInsensitive])

    private static let greetingStart = RegexBox(
        "^(hi|hello|hey|yo|good (morning|afternoon|evening)|salam|سلام)\\b", [.caseInsensitive])

    private static let followUpOnly = RegexBox(
        "^(yes|yeah|yep|no|nope|ok|okay|sure|continue|go on|keep going|more|shorter|longer|again|try again|" +
        "regenerate|explain( more| further)?|elaborate|simplify|summari[sz]e|make it (shorter|longer|simpler|clearer)|" +
        "more (detail|details)|tell me more|how so|why|really|perfect|great|good|nice|cool|awesome|" +
        "ادامه( بده)?|بیشتر|کوتاه‌تر|کوتاه تر|توضیح بده|خلاصه کن|بعدی)[!.?؟\\s]*$",
        [.caseInsensitive])

    /// Questions about Solar itself — answered from the identity prompt, never searched.
    private static let identityOnly = RegexBox(
        "^(who are you|who r u|what are you|what are your (capabilities|abilities|features)|what can you do|" +
        "what is your name|what's your name|whats your name|who made you|who created you|who developed you|who built you|who owns you|" +
        "who is your (developer|maker|creator|owner)|what (language )?model are you( using)?|what model (are you|do you use|powers you)|" +
        "which (language )?model( are you| do you use)?|what company (developed|made|built|owns) you|what company are you from|" +
        "where are you( based| located| from)?|where do you live|what is your (location|company|developer)|" +
        "introduce yourself|tell me about yourself|what is your full introduction|give me your (full )?introduction|" +
        "are you (an? )?(ai|artificial intelligence|human|robot|chatgpt|gpt|gemini|claude)|are you (really )?solar|" +
        "what is solar( ultra)?|who is solar)\\b.*[?.!؟\\s]*$",
        [.caseInsensitive])

    private static let smallTalkOnly = RegexBox(
        "^(how are you(?: doing)?|how's it going|how do you do|what's up|whats up|who are you|you there|are you there)[!.،?؟\\s]*$",
        [.caseInsensitive])

    private static let rewriteOnly = RegexBox(
        "^(rewrite|rephrase|paraphrase|translate|proofread|polish|shorten|summari[sz]e|make (this|it) (more )?" +
        "(polite|formal|casual|concise|shorter|clearer))\\b|" +
        "^(fix|correct|improve|edit|update)\\b.*\\b(grammar|spelling|typos|text|paragraph|email|sentence|essay|letter|message|code|prompt)\\b|" +
        "^(ترجمه|بازنویسی|ویرایش|اصلاح|خلاصه)(\\s|$)",
        [.caseInsensitive])

    /// Pure coding requests without a code fence ("Write a Kotlin function that...").
    private static let codeTask = RegexBox(
        "^(write|create|implement|build|fix|debug|refactor|generate|code|make|add|change|modify)\\b.*\\b(function|class|method|code|script|program|app|component|composable|query|sql|regex|algorithm|bug|error|exception|test|endpoint|api)\\b",
        [.caseInsensitive])

    private static let explicitSearch = RegexBox(
        "\\b(search|google|look up|lookup|online|on the internet|news|weather|forecast|price|prices|stock|score|release date|today|tonight|yesterday|tomorrow)\\b",
        [.caseInsensitive])

    private static let adviceOnly = RegexBox(
        "\\b(explain|define the concept|how to (write|make|create|build|code|fix|learn)|how (do|can|should) (i|you) (learn|write|make|create|build|code|fix)|write (a|an|some)|give me (an? )?(example|idea)|recipe for|suggest (some )?ideas?|motivat|essay|poem|story)\\b",
        [.caseInsensitive])

    /// Explicit live-fresh wording for a coding task that really needs current info.
    private static let liveCoding = RegexBox(
        "\\b(latest|newest|current|release date|changelog|change ?log|what's new|whats new|deprecated|migration|upgrade guide|breaking changes)\\b",
        [.caseInsensitive])

    private static let questionWord = RegexBox(
        "^(who|what|when|where|which|whose|how|is|are|was|were|did|does|do|has|have|will|can)\\b", [.caseInsensitive])

    private static let pronounRef = RegexBox(
        "\\b(it|its|it's|they|them|their|theirs|he|him|his|she|her|hers|this|that|these|those|there)\\b", [.caseInsensitive])

    private static let webStrong = RegexBox(
        "\\b(news|headline|headlines|today|tonight|yesterday|tomorrow|latest|recent|recently|current|currently|now|nowadays|" +
        "weather|forecast|temperature|humidity|rainfall|snowfall|storm|hurricane|earthquake|" +
        "price|prices|pricing|cost|stock|stocks|share price|market cap|marketcap|ticker|nasdaq|dow jones|s&p 500|" +
        "crypto|cryptocurrency|bitcoin|btc|ethereum|eth|dogecoin|solana|xrp|ripple|cardano|tether|binance|" +
        "exchange rate|exchange rates|forex|usd|eur|gbp|jpy|cny|aed|irr|" +
        "score|scores|scoreboard|livescore|fixture|fixtures|standings|league table|tournament|match result|match score|live match|final score|" +
        "release|released|release date|trailer|teaser|premiere|updated|upgraded|version|versions|specs|specifications|launch|launched|announced|announcement|" +
        "trending|breaking|live (news|scores?|results?|updates?|stream|coverage|match|price)|polls|election|elections|" +
        "search|google|bing|look up|lookup)\\b",
        [.caseInsensitive])

    private static let webTime = RegexBox(
        "\\b(this week|this month|this year|next week|next month|right now|at the moment|as of (today|now)|so far|up to date|up-to-date|these days)\\b",
        [.caseInsensitive])

    private static let webFact = RegexBox(
        "\\b(who is|who was|who's|who are|who won|who wins|who will win|who leads|who owns|who made|who created|who invented|who discovered|who wrote|who sings|who plays|" +
        "what happened|what's happening|what is happening|what is the current|what is the latest|what's the latest|what is the newest|what year|what date|what's new|" +
        "when did|when is|when was|when's|when will|when does|" +
        "where is|where was|where's|where are|where can i (find|buy|watch|stream)|" +
        "how much|how old is|how old was|how tall is|how far is|how big is|how long is|how fast is|how hot is|how cold is|how many people|" +
        "look up|find online|search online|search the web|on the web|on the internet|check online|" +
        "population of|capital of|ceo of|founder of|owner of|net worth|president of|prime minister|mayor of|governor of|leader of|head of|richest|" +
        "weather in|weather for|weather like|forecast for|temperature in|" +
        "score of|score for|result of|results of|final score|next (game|match|event|release|launch|episode|season)|" +
        "release date|release time|current version|latest version|newest version|current price|latest price|stock price|share price|market cap|exchange rate)\\b",
        [.caseInsensitive])

    private static let webYear = RegexBox("\\b20(2[4-9]|30)\\b")

    /// Persian / Arabic live or factual query words.
    private static let webI18n = RegexBox(
        "(اخبار|خبر|امروز|امشب|دیروز|فردا|الان|الآن|اکنون|فعلی|جدیدترین|آخرین|تازه‌ترین|تازه ترین|به‌روزرسانی|بروزرسانی|" +
        "قیمت|نرخ|قیمت ارز|نرخ ارز|ارز دیجیتال|دلار|یورو|درهم|پوند|بیت‌کوین|بیت کوین|بیتکوین|اتریوم|بورس|سهام|رمزارز|" +
        "هوا|آب و هوا|آب‌وهوا|پیش‌بینی هوا|پیش بینی هوا|دما|باران|برف|" +
        "نتیجه|نتایج|بازی|لیگ|امتیاز|جدول|گلزنی|گل اول|" +
        "نسخه|انتشار|منتشر|رونمایی|معرفی|" +
        "جستجو|جست‌وجو|سرچ|گوگل|اینترنت|آنلاین|" +
        "رئیس‌جمهور|رئیس جمهور|نخست‌وزیر|نخست وزیر|مدیرعامل|مدیر عامل|بنیان‌گذار|بنیانگذار|مالک|چه کسی|کیست|چیست|کجاست|چند|چه زمانی|چه موقع|" +
        "أخبار|اليوم|الآن|الطقس|سعر|أسعار|نتيجة|نتائج|مباراة|أحدث|آخر|بحث|جوجل|رئيس|من هو|متى|أين|نسخة)")

    private static let webBroad = RegexBox(
        "\\b(meaning|definition|biography|history of|founded|founder|capital|population|net worth|height|born|died|" +
        "cast|episode|episodes|season|schedule|timetable|timezone|distance|directions|near me|best |top \\d+|review|reviews|" +
        "comparison|compare|vs\\.?|versus|symptoms|causes|treatment|side effects|ingredients|recipe|how to|" +
        "tutorial|guide|requirements|compatibility|specifications|specs|features|pricing|free trial|discount|coupon|" +
        "open now|opening hours|address|phone number|contact|tickets?|booking|trailer|cast|lyrics|album|box office|" +
        "election|poll|ranking|rankings|leaderboard|table|fixtures?|results?)\\b|" +
        "(معنی|تعریف|تاریخچه|بنیان‌گذار|جمعیت|قد|متولد|بیوگرافی|بازیگران|فصل|زمان‌بندی|فاصله|آدرس|شماره تلفن|ساعت کاری|قیمت|بلیط|نقد|مقایسه)",
        [.caseInsensitive])

    private static let urlRx = RegexBox(
        "(?:(?:https?://|www\\.)[^\\s<>\"'\\)\\]]+|\\b[a-z0-9][a-z0-9\\-]*(?:\\.[a-z0-9\\-]+)*\\.(?:com|org|net|io|ai|dev|app|ir|co|uk|gov|edu|me|tv|news)(?:/[^\\s<>\"'\\)\\]]*)?)",
        [.caseInsensitive])

    private static let stopWords: Set<String> = [
        "the", "a", "an", "is", "are", "was", "were", "to", "of", "in", "on", "for", "and", "or", "what", "when", "who", "how", "why",
        "where", "which", "do", "does", "did", "can", "could", "will", "would", "should", "you", "your", "me", "my", "i", "it", "its", "please",
    ]

    private static let queryLeadPatterns: [RegexBox] = [
        RegexBox("^(hey|hi|hello|ok|okay|so|well|now)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(please|pls|plz|kindly)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(can|could|would|will|may) you( please)?\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(could|can|may) i (ask|know|get)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(tell|show|give|teach|let) me( please)?( about| what| who| when| where| how| the| if)?\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(i want to know|i'd like to know|i would like to know|i need to know|i'd like to see|do you know|do you have|i'm wondering|i was wondering|i wonder|wondering|let me know|find out|verify)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(explain|describe|summari[sz]e|list|name|define|overview of)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(what is|what's|whats|what are|what was|what were|what will|what would|what does|what do|what did)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(who is|who's|who was|who were|who are|who won|who wins|who will win)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(when is|when was|when did|when will|when does|when do|when's)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(where is|where was|where are|where's|where can i find)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(which|whose|whom)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(how much is|how much are|how much does|how much do|how much was|how much|how many|how old is|how old was|how tall is|how big is|how far is|how long is|how fast is|how hot is|how cold is|how is|how's|how are|how do|how does|how did|how can|how to)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(is|are|was|were|do|does|did|has|have|had|can|could|will|would) (there|it|the|any)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(search( for| the web| online| the internet)?|look up|lookup|google( for)?|bing( for)?|find( online| on the web| information( about| on)?| info( about| on)?| details( about| on)?)?|check online|search online|browse( for)?)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(and|but|also|now|so|ok so)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^(about|on|regarding|as for)\\b[\\s,!]+", [.caseInsensitive]),
        RegexBox("^the\\s+(?=\\S+\\s+\\S+)", [.caseInsensitive]),
        RegexBox("^(سلام|درود|لطفا|لطفاً|میشه|می‌شه|می‌تونی|می‌تونی برام|می‌خوام بدونم|میخوام بدونم|بگو|برام بگو|بگو به من|به من بگو|آیا|خب|خب پس)(\\s+سولار)?[\\s،,!؟]+"),
        RegexBox("^(چه|چی|چیه|چیست|کی|کیه|کیست|کجا|کجاست|چگونه|چطور|چطوری|چقدر|چقدره|چنده|چند|چه زمانی|چه موقع|چه خبر)(\\s|$)"),
    ]

    private static let queryFiller = RegexBox(
        "\\b(right now|at the moment|at this moment|as of now|as of today|for me|please|pls|plz|thanks|thank you|if possible|currently|today|tonight|now|asap)\\b",
        [.caseInsensitive])

    private static let queryNewsAbout = RegexBox("\\b(news|headlines?|updates?)\\s+(about|on|regarding|of)\\s+", [.caseInsensitive])
    private static let versionOf = RegexBox("^(?:the\\s+)?(?:latest|newest|current|new)\\s+version\\s+of\\s+(.+)$", [.caseInsensitive])

    /* ------------------------------------------------------------------ URL + math helpers */

    public static func extractUrls(_ text: String?) -> [String] {
        var list: [String] = []
        guard let text = text, !text.trimmingCharacters(in: .whitespaces).isEmpty else { return list }
        for m in urlRx.allMatches(text) {
            var u = urlRx.group(m, 0, in: text).trimmingCharacters(in: .whitespaces)
            u = u.trimmingCharacters(in: CharacterSet(charactersIn: ".,;:!?)]'"))
            if u.count < 4 { continue }
            let l = u.lowercased()
            if !l.hasPrefix("http://") && !l.hasPrefix("https://") { u = "https://" + u }
            if !list.contains(where: { $0.lowercased() == u.lowercased() }) { list.append(u) }
        }
        return list
    }

    private static let mathLeadRx = RegexBox("^(what is|what's|whats|what are|calculate|compute|evaluate|solve|how much is|how much|please)\\b")
    private static let mathPctRx = RegexBox("^([\\d.]+)\\s*%\\s*of\\s*([\\d.]+)$")
    private static let mathCharsRx = RegexBox("^[-+*/%().,\\s\\d]+$")
    private static let mathOpRx = RegexBox("[+\\-*/%]")

    /// True when the whole message is just a math question/expression (no research needed).
    public static func isPureMath(_ prompt: String?) -> Bool {
        let raw = (prompt ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if raw.isEmpty { return false }
        var t = mathLeadRx.replace(raw.lowercased(), with: "").trimmingCharacters(in: .whitespaces)
        t = t.replacingOccurrences(of: "?", with: "").replacingOccurrences(of: "=", with: "")
        t = t.replacingOccurrences(of: "×", with: "*").replacingOccurrences(of: "÷", with: "/")
        t = t.trimmingCharacters(in: .whitespaces)
        if t.isEmpty || !t.contains(where: { $0.isNumber }) { return false }
        if let pm = mathPctRx.firstMatch(t), Double(mathPctRx.group(pm, 1, in: t)) != nil, Double(mathPctRx.group(pm, 2, in: t)) != nil {
            return true
        }
        if !mathCharsRx.matches(t) { return false }
        if !mathOpRx.matches(t) { return false }
        let expr = t.replacingOccurrences(of: ",", with: "").replacingOccurrences(of: "×", with: "*").replacingOccurrences(of: "÷", with: "/")
        return MathEval.tryEvaluate(expr) != nil
    }

    /* ------------------------------------------------------------------ smart search gate */

    public static func shouldRunWebSearch(_ prompt: String?, history: [ChatMessage]? = nil) -> Bool {
        let raw = (prompt ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if raw.isEmpty { return false }
        let text = raw.lowercased()

        if greetingOnly.matches(text) { return false }
        if text.count <= 48 && greetingStart.matches(text) && !webStrong.matches(text) && !webFact.matches(text) { return false }
        if followUpOnly.matches(text) { return false }
        if identityOnly.matches(text) { return false }
        if smallTalkOnly.matches(text) { return false }
        if !extractUrls(raw).isEmpty { return true }
        if isPureMath(text) { return false }

        let i18n = webI18n.matches(text)
        let fresh = webStrong.matches(text) || webTime.matches(text)
        let fact = webFact.matches(text) || webYear.matches(text)

        if text.contains("```") && !fresh && !i18n && !explicitSearch.matches(text) && !fact { return false }
        if rewriteOnly.matches(text) && !fresh && !i18n && !fact && !raw.contains("?") { return false }
        if codeTask.matches(text) && !i18n && !fact && !explicitSearch.matches(text) {
            let liveAsk = webTime.matches(text) || raw.contains("?") || liveCoding.matches(text)
            if !liveAsk { return false }
        }
        if fresh || i18n { return true }
        if fact { return true }
        if looksLikeEntityQuestion(raw) { return true }
        if webBroad.matches(text) { return true }

        // Any real question that is not small talk, identity, math, advice or a pure rewrite/code task.
        if !adviceOnly.matches(text) && (raw.contains("?") || questionWord.matches(text)) {
            let words = text.trimmingCharacters(in: .whitespaces).components(separatedBy: " ").filter { !$0.isEmpty }
            if words.count >= 2 && raw.count >= 8 && raw.count <= 400 { return true }
        }
        // Elliptical follow-up that depends on an earlier live question ("and its release date?")
        if let history = history, !history.isEmpty, isEllipticalPrompt(text) {
            let prev = previousUserText(history, current: raw)
            if !prev.isEmpty && shouldRunWebSearch(prev) { return true }
        }
        return false
    }

    private static func looksLikeEntityQuestion(_ raw: String) -> Bool {
        let t = raw.trimmingCharacters(in: .whitespaces)
        if !t.contains("?") || t.count > 140 { return false }
        let lower = t.lowercased()
        if adviceOnly.matches(lower) { return false }
        if !questionWord.matches(lower) { return false }
        let words = t.components(separatedBy: " ").filter { !$0.isEmpty }
        for i in 1..<max(1, words.count) {
            let w = words[i].trimmingCharacters(in: CharacterSet(charactersIn: ",.!?\"'():;،؟"))
            if w.count >= 2, let first = w.first, first.isUppercase, w.dropFirst().contains(where: { $0.isLetter }) {
                return true
            }
        }
        return false
    }

    private static let contentWordRx = RegexBox("[^\\p{L}\\p{N}]+")
    private static let ellipticalLeadRx = RegexBox("^(and|what about|how about|also|but|or|plus)\\b", [.caseInsensitive])

    private static func contentWords(_ s: String) -> [String] {
        contentWordRx.replace(s.lowercased(), with: " ")
            .components(separatedBy: " ")
            .filter { $0.count > 1 && !stopWords.contains($0) }
    }

    private static func isEllipticalPrompt(_ text: String) -> Bool {
        if pronounRef.matches(text) { return true }
        if contentWords(text).count <= 2 { return true }
        return ellipticalLeadRx.matches(text)
    }

    private static func previousUserText(_ history: [ChatMessage], current: String) -> String {
        let cur = current.trimmingCharacters(in: .whitespaces)
        for m in history.reversed() where m.role == .user {
            let t = m.content.trimmingCharacters(in: .whitespaces)
            if t.isEmpty || t == cur { continue }
            return t
        }
        return ""
    }

    /* ------------------------------------------------------------------ clean query builder */

    private static let wsRx = RegexBox("\\s+")

    private static func cleanQueryText(_ prompt: String) -> String {
        var q = wsRx.replace(prompt, with: " ").trimmingCharacters(in: .whitespaces)
        if q.isEmpty { return "" }
        q = queryNewsAbout.replace(q) { m, _ in
            queryNewsAbout.group(m, 1, in: q) + " "
        }.trimmingCharacters(in: .whitespaces)
        for _ in 0..<8 {
            var changed = false
            for re in queryLeadPatterns {
                if let m = re.firstMatch(q), m.range.location == 0, m.range.length > 0 {
                    if let r = Range(m.range, in: q) {
                        q = String(q[r.upperBound...]).trimmingCharacters(in: .whitespaces)
                        changed = true
                    }
                }
            }
            if !changed { break }
        }
        q = queryFiller.replace(q, with: " ")
        q = wsRx.replace(q, with: " ").trimmingCharacters(in: .whitespaces)
        q = q.trimmingCharacters(in: CharacterSet(charactersIn: "?؟!.,،;:\"'()-—"))
        return wsRx.replace(q, with: " ").trimmingCharacters(in: .whitespaces)
    }

    /// Turns a conversational user message (with optional chat history) into a clean, effective
    /// search query: filler and question words stripped, named entities/dates kept, and
    /// elliptical follow-up questions combined with the previous turn.
    public static func buildSearchQuery(_ prompt: String?, history: [ChatMessage]? = nil) -> String {
        let raw = (prompt ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if raw.isEmpty { return "" }
        var q = cleanQueryText(raw)
        if q.isEmpty { q = wsRx.replace(raw, with: " ").trimmingCharacters(in: .whitespaces) }

        let lowerQ = q.lowercased()
        let elliptical = isEllipticalPrompt(lowerQ) || pronounRef.matches(lowerQ)
        if let history = history, !history.isEmpty, elliptical {
            let prevRaw = previousUserText(history, current: raw)
            if !prevRaw.isEmpty {
                var prevQ = cleanQueryText(prevRaw)
                if prevQ.isEmpty { prevQ = prevRaw }
                if !prevQ.isEmpty {
                    let seen = Set(RegexBox("\\W+").replace(prevQ.lowercased(), with: " ").components(separatedBy: " "))
                    let skip: Set<String> = ["it", "its", "it's", "they", "them", "their", "theirs", "he", "him", "his", "she", "her", "hers", "this", "that", "these", "those", "there", "one", "ones", ""]
                    var seenMutable = seen
                    var extra: [String] = []
                    for tok in wsRx.replace(q, with: " ").components(separatedBy: " ") where !tok.isEmpty {
                        let key = tok.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: ".,?؟"))
                        if key.count > 1 && !skip.contains(key) && seenMutable.insert(key).inserted {
                            extra.append(tok)
                        }
                    }
                    q = (prevQ + (extra.isEmpty ? "" : " " + extra.joined(separator: " "))).trimmingCharacters(in: .whitespaces)
                }
            }
        }

        if let vm = versionOf.firstMatch(q) {
            let entity = versionOf.group(vm, 1, in: q).trimmingCharacters(in: CharacterSet(charactersIn: " ?؟"))
            if !entity.isEmpty { q = "latest \(entity) version" }
        }
        if q.count > 160 {
            let head = String(q.prefix(160))
            if let space = head.lastIndex(of: " "), head.distance(from: head.startIndex, to: space) > 60 {
                q = String(head[..<space]).trimmingCharacters(in: .whitespaces)
            } else {
                q = head.trimmingCharacters(in: .whitespaces)
            }
        }
        return q
    }

    /* ------------------------------------------------------------------ grounding block for the AI */

    private static let contextDateFormatter: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f
    }()

    /// The grounding block handed to the AI model cascade when a search ran.
    public static func formatWebSearchContext(_ query: String, report: SearchReport, nowUtc: Date = Date(), max: Int = 6) -> String {
        let items = Array(report.items.prefix(max))
        let itemsFmt = DateFormatter()
        itemsFmt.locale = Locale(identifier: "en_US_POSIX")
        itemsFmt.dateFormat = "EEEE, d MMMM yyyy 'at' HH:mm 'UTC'"
        itemsFmt.timeZone = TimeZone(identifier: "UTC")

        var sb = ""
        sb += "[Live web search results — collected just now on \(itemsFmt.string(from: nowUtc)) · Query: \"\(query)\"]\n"
        sb += "Today's date is \(contextDateFormatter.string(from: nowUtc)).\n\n"
        sb += "GROUNDING INSTRUCTIONS — follow these for this reply:\n"
        sb += "1. These results were fetched live from the internet seconds ago for the user's question. Treat them as the authoritative, up-to-date facts for this answer.\n"
        sb += "2. Answer the user's question directly using these facts. Prefer the newest dated information when sources differ, and mention dates when recency matters.\n"
        sb += "3. Do NOT say you cannot access the internet, lack real-time information, cannot browse, or only have knowledge up to a cutoff — you already have live results above. Do not tell the user to search elsewhere.\n"
        sb += "4. Write ONE natural, direct, concise answer in your own words (a few short sentences or a short list at most). Mention a source name naturally when helpful (e.g. \"according to Reuters\"). Never paste raw URLs, markdown links or [1] citation tags — source links are attached automatically in a Sources card below the reply.\n"
        sb += "5. Never dump the results as a bullet list of headlines and links, and never reply that you lack the results — the sources below ARE the live results; summarize what matters from them now. If they only partly answer the question, give what they show and say briefly what is still unclear instead of refusing.\n"
        sb += "6. When you use these sources, mention the real website name naturally and never mention the tools, engines or processes used to search.\n\n"
        sb += "Sources (numbered, newest and most relevant first):\n"
        var n = 1
        for it in items {
            sb += "[\(n)] \(it.title)"
            if let pub = it.published, !pub.trimmingCharacters(in: .whitespaces).isEmpty { sb += " (\(pub))" }
            var parts: [String] = []
            if !it.publisher.trimmingCharacters(in: .whitespaces).isEmpty { parts.append("Source: " + it.publisher) }
            if !it.url.trimmingCharacters(in: .whitespaces).isEmpty { parts.append(it.url) }
            if !parts.isEmpty { sb += " — " + parts.joined(separator: " — ") }
            sb += "\n"
            if !it.snippet.trimmingCharacters(in: .whitespaces).isEmpty {
                sb += "Snippet: " + TextUtil.truncate(it.snippet, 280) + "\n"
            }
            if n < items.count { sb += "\n" }
            n += 1
        }
        return sb.trimmingCharacters(in: CharacterSet(charactersIn: " \n"))
    }

    /// Grounding block for a news digest: the top headlines handed to the AI to summarize.
    public static func formatNewsContext(_ articles: [NewsArticle], nowLocal: Date = Date(), max: Int = 8) -> String {
        let fmt = DateFormatter()
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.dateFormat = "EEEE, d MMMM yyyy 'at' HH:mm"
        var sb = "[Today's top news — fetched live on \(fmt.string(from: nowLocal))]\n"
        sb += "Answer with a short, natural, intelligent briefing: the 3–5 stories that matter most, one crisp line each in your own words, then one closing sentence. Never paste raw URLs or [1] tags.\n\n"
        var n = 1
        for a in articles.prefix(max) {
            sb += "[\(n)] \(a.title) — \(a.publisher)"
            if let p = a.published { sb += " (\(TextUtil.timeAgo(p)))" }
            sb += "\n"
            if !a.summary.trimmingCharacters(in: .whitespaces).isEmpty {
                sb += "    " + TextUtil.truncate(a.summary, 220) + "\n"
            }
            sb += "    " + a.url + "\n"
            n += 1
        }
        return sb.trimmingCharacters(in: CharacterSet(charactersIn: " \n"))
    }
}
