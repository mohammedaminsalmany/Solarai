// Solar for iOS 1.0.0 — SolarCoreTests (XCTest): visual tokens, the 10 brand-mark states,
// identity + language rules, sanitizer, reply/SSE parser, the 13-route cascade, greetings,
// 30 ideas, daily quota, weather intent/units, news categories/catalog/engine, memory, text
// helpers, the persisted store + App Lock PIN, vision/file extraction and ZIP reading.
import XCTest
import Foundation
@testable import SolarCore

final class SolarCoreTests: XCTestCase {

    // MARK: - Visual tokens

    func testPaletteTokensMatchAndroid347() {
        XCTAssertEqual(SolarPalette.light.bg, "#F0F0F0")
        XCTAssertEqual(SolarPalette.light.bgElevated, "#FFFFFF")
        XCTAssertEqual(SolarPalette.light.userBubble, "#B9E0FD")
        XCTAssertEqual(SolarPalette.light.accent, "#FF6D4D")
        XCTAssertEqual(SolarPalette.dark.bg, "#0A0A0C")
        XCTAssertEqual(SolarPalette.dark.bgElevated, "#1B1B1F")
        XCTAssertEqual(SolarPalette.dark.userBubble, "#1E3A5F")
        XCTAssertEqual(SolarPalette.dark.sheetSurface, "#16161B")
        XCTAssertEqual(SolarPalette.forDark(true), SolarPalette.dark)
        XCTAssertEqual(SolarPalette.resolve(theme: "system", systemDark: false), SolarPalette.light)
        XCTAssertEqual(SolarPalette.resolve(theme: "dark", systemDark: false), SolarPalette.dark)
    }

    func testPillSwitchAndSheetMetrics() {
        XCTAssertEqual(SolarSwitchSpec.trackWidth, 64)
        XCTAssertEqual(SolarSwitchSpec.trackHeight, 28)
        XCTAssertEqual(SolarSwitchSpec.travel, 21)
        XCTAssertEqual(SolarSwitchSpec.onColor, "#0061D2")
        XCTAssertEqual(SolarSwitchSpec.offColor, "#66676B")
        XCTAssertEqual(SolarSwitchSpec.animMs, 200)
        XCTAssertEqual(SolarSheetMetrics.cornerRadius, 34)
        XCTAssertEqual(SolarSheetMetrics.sideMargin, 10)
        XCTAssertEqual(SolarSheetMetrics.topMargin, 14)
        XCTAssertEqual(SolarSheetMetrics.bottomMargin, 13)
        XCTAssertEqual(SolarSheetMetrics.grabberWidth, 30)
        XCTAssertEqual(SolarSheetMetrics.scrimAlphaLight, 0.22)
        XCTAssertEqual(SolarSheetMetrics.scrimAlphaDark, 0.55)
    }

    // MARK: - Tabs

    func testFourTabBarModel() {
        XCTAssertEqual(SolarTabs.all.map(\.id), ["chat", "news", "ideas", "tasks"])
        XCTAssertEqual(SolarTabs.all.map(\.label), ["Chat", "News", "Ideas", "Tasks"])
        XCTAssertEqual(SolarTabs.barHeight, 54)
        XCTAssertEqual(SolarTabs.fogZone, 28)
        XCTAssertEqual(SolarTabs.inactiveTint, "#8E8E93")
        XCTAssertEqual(SolarTabs.normalize("bogus"), "chat")
        XCTAssertEqual(SolarTabs.indexOf("ideas"), 2)
        XCTAssertTrue(SolarTabs.shouldShowTabBar(page: "chat"))
        XCTAssertTrue(SolarTabs.shouldShowTabBar(page: "news"))
        XCTAssertFalse(SolarTabs.shouldShowTabBar(page: "chat", imeOpen: true))
        XCTAssertFalse(SolarTabs.shouldShowTabBar(page: "chat", historyOpen: true))
        XCTAssertFalse(SolarTabs.shouldShowTabBar(page: "chat", plusSheetOpen: true))
        XCTAssertFalse(SolarTabs.shouldShowTabBar(page: "chat", appLockLocked: true))
        // Zero tab-dot: the tab bar model exposes no indicator-dot API at all.
        XCTAssertTrue(SolarPage.isFullScreenSettingsPage(SolarPage.settings))
        XCTAssertFalse(SolarPage.isFullScreenSettingsPage(SolarPage.chat))
    }

    // MARK: - Brand mark states

    func testAllTenBrandMarkStatesExist() {
        XCTAssertEqual(BrandMarkState.allCases.count, 10)
        let names = Set(BrandMarkState.allCases.map(\.assetName))
        XCTAssertEqual(names.count, 10)
        for state in BrandMarkState.allCases {
            XCTAssertFalse(state.assetName.isEmpty)
            XCTAssertFalse(state.label.isEmpty)
        }
    }

    func testBrandMarkStatePriority() {
        // anonymous beats everything
        XCTAssertEqual(SolarBrandState.state(generating: true, anonymous: true, listening: true, deviceActive: true), .anonymous)
        // listening beats device / creating image
        XCTAssertEqual(SolarBrandState.state(generating: true, capsuleLabel: "Listening…", deviceActive: true), .listening)
        // device beats creating image
        XCTAssertEqual(SolarBrandState.state(generating: true, deviceActive: true, creatingImage: true), .device)
        XCTAssertEqual(SolarBrandState.state(generating: true, creatingImage: true, readingPages: true), .creatingImage)
        XCTAssertEqual(SolarBrandState.state(generating: true, readingPages: true, reviewingFiles: true), .readingPages)
        XCTAssertEqual(SolarBrandState.state(generating: true, streamingStatus: "Searching the web…", reviewingFiles: true), .searching)
        XCTAssertEqual(SolarBrandState.state(generating: true, streamingStatus: "Searching web…", capsuleLabel: "Searching web…"), .searching)
        XCTAssertEqual(SolarBrandState.state(generating: true, reviewingFiles: true, writing: true), .reviewingFiles)
        XCTAssertEqual(SolarBrandState.state(generating: true, writing: true), .writing)
        XCTAssertEqual(SolarBrandState.state(generating: true, capsuleLabel: "Writing…"), .writing)
        XCTAssertEqual(SolarBrandState.state(generating: true), .thinking)
        XCTAssertEqual(SolarBrandState.state(generating: false), .idle)
    }

    func testBrandMarkAlphasSumToOne() {
        let a = SolarBrandState.alphas(anonBlend: 0.2, painterBlend: 0.3, filesBlend: 0.1, glassBlend: 0.2,
                                       readingBlend: 0.1, writingBlend: 0.1, thinkingBlend: 0.4, deviceBlend: 0.2, listeningBlend: 0.1)
        let sum = a.idle + a.glass + a.files + a.painter + a.reading + a.writing + a.thinking + a.spy + a.listening + a.device
        XCTAssertEqual(sum, 1.0, accuracy: 0.0001)
        XCTAssertEqual(a.spy, 0.2, accuracy: 0.0001)
    }

    // MARK: - Prompts, language rule, sanitizer, parser

    func testIdentityPromptIsVerbatimSolar() {
        let id = SolarPrompts.identityPrompt
        XCTAssertTrue(id.hasPrefix("Behavioral Prompt: Solar"))
        XCTAssertTrue(id.contains("Ranfeld R&D Group"))
        XCTAssertTrue(id.contains("Manhattan, New York City"))
        XCTAssertTrue(id.contains("Solar Ultra"))
        XCTAssertTrue(id.contains("Concise Identity Answers"))
        XCTAssertTrue(id.contains("Never call yourself an assistant"))
        XCTAssertFalse(id.isEmpty)
    }

    func testLanguageRuleAndOtherLanguageRefusal() {
        XCTAssertTrue(SolarPrompts.languageRule.hasPrefix("OUTPUT LANGUAGE — English only:"))
        XCTAssertTrue(SolarPrompts.languageRule.contains("understand it fully, then write your entire reply in clear, natural English"))
        XCTAssertTrue(SolarPrompts.otherLanguageRule.contains("unable to speak in other languages yet"))
        XCTAssertTrue(SolarPrompts.otherLanguageRule.contains("still learning other languages"))
        XCTAssertTrue(SolarPrompts.otherLanguageRule.contains("still answer that underlying question fully in English"))
        XCTAssertTrue(SolarPrompts.otherLanguageRule.contains("never switch to another language"))
        let sys = SolarPrompts.buildSystemPrompt(custom: "Be brief", lastUser: "سلام حال شما؟", context: "ctx", coding: true)
        XCTAssertTrue(sys.contains(SolarPrompts.identityPrompt))
        XCTAssertTrue(sys.contains(SolarPrompts.executionPrompt))
        XCTAssertTrue(sys.contains(SolarPrompts.languageRule))
        XCTAssertTrue(sys.contains(SolarPrompts.otherLanguageRule))
        XCTAssertTrue(sys.contains(SolarPrompts.foreignScriptNote))
        XCTAssertTrue(sys.contains("Be brief"))
        let plain = SolarPrompts.buildSystemPrompt(lastUser: "What is 2+2?")
        XCTAssertFalse(plain.contains(SolarPrompts.foreignScriptNote))
    }

    func testForeignScriptAndOtherLanguageDetection() {
        XCTAssertTrue(SolarLanguage.hasForeignScript("سلام، حال شما چطور است؟"))
        XCTAssertTrue(SolarLanguage.hasForeignScript("Привет"))
        XCTAssertFalse(SolarLanguage.hasForeignScript("Hello, how are you?"))
        XCTAssertFalse(SolarLanguage.hasForeignScript("Use `for x in y` here"))
        XCTAssertTrue(SolarLanguage.isOtherLanguageRequest("Speak in Persian please"))
        XCTAssertTrue(SolarLanguage.isOtherLanguageRequest("Reply in Spanish"))
        XCTAssertTrue(SolarLanguage.isOtherLanguageRequest("به فارسی جواب بده"))
        XCTAssertFalse(SolarLanguage.isOtherLanguageRequest("What's the weather in New York?"))
    }

    func testSanitizerHidesProviderNames() {
        XCTAssertEqual(SolarSanitizer.sanitize("I am powered by Kilo and OVHcloud."), "I am powered by Solar Ultra and Solar Ultra.")
        XCTAssertEqual(SolarSanitizer.sanitize("Solar Ultra Solar Ultra answers."), "Solar Ultra answers.")
        XCTAssertEqual(SolarSanitizer.sanitize("Model: DeepSeek-V4 via OpenRouter"), "Model: Solar Ultra-V4 via Solar Ultra")
        let reasoning = SolarSanitizer.sanitizeReasoning("<think>Use Kilo to plan</think> then answer")
        XCTAssertFalse(reasoning.contains("Kilo"))
    }

    func testReplyParserStripsThinkAndCapturesReasoning() {
        let raw = """
        {"choices":[{"finish_reason":"stop","message":{"content":"<think>Let me think about 2+2</think>4","reasoning_content":"hidden chain"}}]}
        """
        let parsed = SolarReplyParser.parse(raw)
        XCTAssertEqual(parsed.content, "4")
        XCTAssertTrue(parsed.reasoning.contains("Let me think about 2+2"))
        XCTAssertTrue(parsed.reasoning.contains("hidden chain"))
        XCTAssertEqual(parsed.finish, "stop")

        let unclosed = SolarReplyParser.parse("{\"choices\":[{\"message\":{\"content\":\"<think>still going\"}}]}")
        XCTAssertEqual(unclosed.content, "")

        let chunk = SolarReplyParser.parseSSEChunk("{\"choices\":[{\"delta\":{\"content\":\"Hel\"}}]}")
        XCTAssertEqual(chunk.content, "Hel")
        let done = SolarReplyParser.parseSSEChunk("[DONE]")
        XCTAssertEqual(done.content, "")
    }

    // MARK: - AI cascade

    func testThirteenRouteCascadeInExactOrder() {
        let ids = SolarRoutes.routeIds
        XCTAssertEqual(ids, ["flm", "kilo-solar", "kilo-auto", "apiaifree", "apisfreellm", "apillmfree", "freeai",
                             "kilo-super", "kilo-openrouter", "kilo-lightning", "ovh-deepseek", "ovh-gptoss", "ovh-mistral"])
        XCTAssertEqual(SolarRoutes.all.count, 13)
        for route in SolarRoutes.all {
            XCTAssertTrue(route.url.hasPrefix("https://"), route.id)
            XCTAssertFalse(route.model.isEmpty)
            XCTAssertGreaterThan(route.maxTokens, 0)
            XCTAssertGreaterThan(route.timeoutMs, 0)
        }
    }

    func testRouteOrderingAndDeepQuestion() {
        let deep = SolarRoutes.ordered(deep: true, hasContext: false)
        XCTAssertEqual(deep.first?.id, "kilo-auto")
        XCTAssertEqual(deep[1].id, "kilo-openrouter")
        let normal = SolarRoutes.ordered(deep: false, hasContext: false)
        XCTAssertEqual(normal.first?.id, "flm")
        let grounded = SolarRoutes.ordered(deep: true, hasContext: true)
        XCTAssertEqual(grounded.first?.id, "flm")
        XCTAssertTrue(SolarBrain.isDeepQuestion("Explain the difference between TCP and UDP step by step"))
        XCTAssertFalse(SolarBrain.isDeepQuestion("Hi"))
        XCTAssertEqual(SolarBrain.shortRetryHintMs(retryAfter: "2", body: nil), 2000)
        XCTAssertEqual(SolarBrain.shortRetryHintMs(retryAfter: nil, body: "please retry in 2s"), 2000)
        XCTAssertEqual(SolarBrain.shortRetryHintMs(retryAfter: nil, body: "nope"), 0)
    }

    func testBrainBuildsMessagesWithEnglishRuleForPersian() {
        let history = [AiTurn(role: "user", content: "سلام"), AiTurn(role: "assistant", content: "Hello!"), AiTurn(role: "user", content: "حال شما چطور است؟")]
        let messages = SolarBrain.buildMessages(history: history, context: "some context")
        XCTAssertEqual(messages.first?.role, "system")
        XCTAssertTrue(messages.first?.content.contains(SolarPrompts.languageRule) == true)
        XCTAssertFalse(messages.first?.content.contains("OUTPUT LANGUAGE") == false)
        let last = messages.last?.content ?? ""
        XCTAssertTrue(last.hasSuffix(SolarPrompts.foreignReminder))
        XCTAssertEqual(SolarBrain.plainForSpeech("**Hello** `world`"), "Hello world")
    }

    // MARK: - Greetings & ideas

    func testGreetingPoolIs26LinesAndTimeAware() {
        XCTAssertEqual(HomeGreetings.poolSize, 26)
        XCTAssertEqual(HomeGreetings.timeGreetings.count, 6)
        XCTAssertEqual(HomeGreetings.checkIns.count, 6)
        XCTAssertEqual(HomeGreetings.prompts.count, 14)
        XCTAssertEqual(HomeGreetings.anonymousPool.count, 6)
        XCTAssertTrue(HomeGreetings.isAllowedAt("Good morning", hour: 8))
        XCTAssertFalse(HomeGreetings.isAllowedAt("Good morning", hour: 23))
        XCTAssertTrue(HomeGreetings.isAllowedAt("Late-night thoughts?", hour: 1))
        XCTAssertTrue(HomeGreetings.isAllowedAt("What's on your mind?", hour: 3))
        let nightPool = HomeGreetings.poolFor(hour: 23)
        XCTAssertFalse(nightPool.contains("Good morning"))
        XCTAssertFalse(nightPool.contains("Good evening"))
        XCTAssertTrue(HomeGreetings.poolFor(hour: 21).contains("Good evening"))
        let a = HomeGreetings.pickGreeting(hour: 10, previous: "Good morning", seed: 7)
        XCTAssertNotEqual(a, "Good morning")
        XCTAssertTrue(HomeGreetings.poolFor(hour: 10).contains(a))
        XCTAssertTrue(HomeGreetings.anonymousTexts.contains(HomeGreetings.pickGreeting(hour: 10, anonymous: true, seed: 3)))
        XCTAssertLessThanOrEqual(HomeGreetings.allTexts.map(\.count).max() ?? 0, 48)
    }

    func testThirtyIdeasInSixSections() {
        XCTAssertEqual(IdeasCatalog.count, 30)
        XCTAssertEqual(IdeasCatalog.sections.count, 6)
        XCTAssertTrue(IdeasCatalog.sections.allSatisfy { $0.ideas.count == 5 })
        XCTAssertEqual(IdeasCatalog.sections.map(\.title), ["Daily Starters", "Research & News", "Writing & Editing", "Code & Tech", "Planning & Productivity", "Creative & Fun"])
        XCTAssertEqual(IdeasCatalog.find("daily-brief")?.title, "My day at a glance")
        var favs = IdeasCatalog.toggleFavorite([], "cre-image")
        XCTAssertEqual(favs, ["cre-image"])
        favs = IdeasCatalog.toggleFavorite(favs, "cre-image")
        XCTAssertEqual(favs, [])
        XCTAssertEqual(IdeasCatalog.normalizeFavorites(["cre-image", "bogus", "daily-brief", "daily-brief"]), ["daily-brief", "cre-image"])
        XCTAssertEqual(IdeasCatalog.search("email").count, 1)
        XCTAssertTrue(IdeasCatalog.byCategory(IdeasCatalog.code).allSatisfy { $0.category == IdeasCatalog.code })
    }

    // MARK: - Daily quota

    func testDailyQuotaWeightsResetAndFormatting() {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC")!
        let zone = TimeZone(identifier: "UTC")!
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX"); f.timeZone = zone; f.dateFormat = "yyyy-MM-dd HH:mm"
        let at0359 = f.date(from: "2026-12-25 03:59")!
        let at0401 = f.date(from: "2026-12-25 04:01")!
        XCTAssertEqual(DailyQuota.windowKey(at0359, timeZone: zone), "2026-12-24")
        XCTAssertEqual(DailyQuota.windowKey(at0401, timeZone: zone), "2026-12-25")

        var state = DailyQuotaState(used: 0, windowKey: DailyQuota.windowKey(at0401, timeZone: zone))
        state = DailyQuota.record(state, action: .chat, now: at0401, timeZone: zone)
        state = DailyQuota.record(state, action: .web, now: at0401, timeZone: zone)
        state = DailyQuota.record(state, action: .files, now: at0401, timeZone: zone)
        XCTAssertEqual(state.used, 6)
        XCTAssertEqual(state.breakdown.chat, 1)
        XCTAssertEqual(state.breakdown.web, 2)
        XCTAssertEqual(state.breakdown.files, 3)
        let usage = DailyQuota.usage(state, now: at0401, timeZone: zone)
        XCTAssertEqual(usage.usedPercent, 0)
        XCTAssertEqual(usage.remainingUnits, 994)
        XCTAssertEqual(usage.usedLabel, "used 0%")
        XCTAssertEqual(usage.resetLabel, "The limit resets every day at 4 AM")
        // Window rollover resets cleanly.
        let next = DailyQuota.usage(state, now: f.date(from: "2026-12-26 04:00")!, timeZone: zone)
        XCTAssertEqual(next.used, 0)
        XCTAssertEqual(DailyQuota.formatUnits(1000), "1,000")
        XCTAssertEqual(DailyQuota.countdown(at0401, timeZone: zone), "Resets in 23h 59m")
        var full = DailyQuotaState(used: 1000, windowKey: DailyQuota.windowKey(at0401, timeZone: zone))
        XCTAssertFalse(DailyQuota.allowed(full, now: at0401, timeZone: zone))
        full = DailyQuota.record(full, action: .image, now: at0401, timeZone: zone)
        XCTAssertEqual(full.used, 1005)
        XCTAssertEqual(DailyQuota.breakdownRows(full, now: at0401, timeZone: zone).count, 5)
        _ = cal
    }

    // MARK: - Weather

    func testWeatherUnitsLabelsAndIntent() {
        XCTAssertEqual(SolarWeatherEngine.conditionLabel(0), "Clear")
        XCTAssertEqual(SolarWeatherEngine.conditionLabel(61), "Light rain")
        XCTAssertEqual(SolarWeatherEngine.iconFor(code: 0, isDay: false), .clearNight)
        XCTAssertEqual(SolarWeatherEngine.iconFor(code: 95, isDay: true), .storm)
        XCTAssertEqual(SolarWeatherEngine.toFahrenheit(0), 32, accuracy: 0.001)
        XCTAssertEqual(SolarWeatherEngine.tempWithUnit(0, unit: .f), "32°F")
        XCTAssertEqual(SolarWeatherEngine.tempWithUnit(21.4, unit: .c), "21°C")
        XCTAssertEqual(SolarWeatherEngine.formatWind(16.09, unit: .f), "10 mph")
        XCTAssertEqual(SolarWeatherEngine.compass(90), "E")
        XCTAssertEqual(SolarWeatherEngine.hourLabel(0), "12 AM")
        XCTAssertEqual(SolarWeatherEngine.clockLabel("2026-12-26T07:18"), "7:18 AM")
        XCTAssertEqual(SolarWeatherEngine.aqiLevel(42), "Good")
        XCTAssertEqual(SolarWeatherEngine.aqiLevel(120), "Unhealthy for sensitive groups")

        let intent = SolarWeatherEngine.parse("What's the weather in New York tomorrow?")
        XCTAssertNotNil(intent)
        XCTAssertEqual(intent?.city, "New York")
        XCTAssertEqual(intent?.dayHint, .tomorrow)
        XCTAssertEqual(intent?.focus, .temperature)
        XCTAssertEqual(SolarWeatherEngine.parse("Will it rain in Paris?")?.focus, .precipitation)
        XCTAssertEqual(SolarWeatherEngine.parse("Is it windy in Chicago?")?.focus, .wind)
        XCTAssertEqual(SolarWeatherEngine.parse("weather in nyc")?.city, "New York")
        XCTAssertNil(SolarWeatherEngine.parse("I'm under the weather today"))
        XCTAssertNil(SolarWeatherEngine.parse("What is 2+2?"))
        let fa = SolarWeatherEngine.parse("هوای تهران در Parisa فردا چطوره؟")
        XCTAssertEqual(fa?.persian, true)
        XCTAssertEqual(fa?.dayHint, .tomorrow)

        var report = WeatherReport()
        report.location = "New York"
        report.now = WeatherNow(tempC: 5, feelsC: 3, humidity: 60, isDay: true, code: 2, icon: .partlyCloudyDay, windKmh: 12, windDir: 180)
        report.days = [WeatherDay(date: "2026-12-30", label: "Today", code: 2, icon: .partlyCloudyDay, maxC: 8, minC: 1, precipProb: 10)]
        XCTAssertEqual(SolarWeatherEngine.summaryLine(report, unit: .c), "High: 8°  Low: 1°  Precip: 10%")
        let reply = SolarWeatherEngine.summaryReply(report, intent: nil, unit: .c)
        XCTAssertTrue(reply.contains("New York"))
        XCTAssertTrue(SolarWeatherEngine.groundingBlock(report, intent: nil).contains("Live weather"))
        XCTAssertEqual(SolarWeatherEngine.failureReply(.notFound), SolarWeatherEngine.notFoundReply)
    }

    // MARK: - News

    func testNewsCategoriesAndCatalog() {
        XCTAssertEqual(NewsCategories.all.count, 8)
        XCTAssertEqual(NewsCategories.all.map(\.label), ["Top", "World", "Tech", "Business", "Science", "Sports", "Health", "Culture"])
        XCTAssertEqual(NewsCategories.normalize("tech"), NewsCategories.technology)
        XCTAssertEqual(NewsCategories.normalize("nonsense"), NewsCategories.top)
        XCTAssertEqual(NewsCategories.labelFor("technology"), "Tech")
        XCTAssertEqual(NewsCategories.classify("football transfer news"), NewsCategories.sports)
        XCTAssertEqual(NewsCategories.classify("new AI software release"), NewsCategories.technology)
        XCTAssertEqual(GlobalNewsCatalog.feeds.count, 525)
        XCTAssertEqual(GlobalNewsCatalog.editions.count, 79)
        XCTAssertEqual(GlobalNewsCatalog.summary(), "525 feeds · \(GlobalNewsCatalog.publishers.count) publishers · 79 editions")
        XCTAssertTrue(GlobalNewsCatalog.googleTopicUrl(.defaultEdition, category: NewsCategories.technology).contains("/headlines/section/topic/TECHNOLOGY"))
        XCTAssertTrue(GlobalNewsCatalog.bingNewsUrl("solar energy").hasPrefix("https://www.bing.com/news/search?q=solar%20energy"))
        XCTAssertFalse(GlobalNewsCatalog.matchFeeds("bbc").isEmpty)
        XCTAssertTrue(GlobalNewsCatalog.feedsForPublisher("BBC").count > 0)
        XCTAssertFalse(SolarNewsEngine.feedsFor(category: NewsCategories.top).isEmpty)
    }

    func testNewsParserAndRanking() {
        let rss = """
        <rss><channel>
        <item><title>Solar reaches new milestone</title><link>https://example.com/news/solar?utm_source=rss</link><description><![CDATA[<p>Solar <b>news</b> &amp; update</p>]]></description><pubDate>Wed, 30 Dec 2026 10:00:00 +0000</pubDate></item>
        <item><title>Second story about energy</title><link>https://another.org/story</link><description>Energy story</description><pubDate>Tue, 29 Dec 2026 09:00:00 +0000</pubDate></item>
        </channel></rss>
        """
        let feed = NewsSourceFeed(url: "https://example.com/rss", name: "Example", category: NewsCategories.top)
        let articles = SolarNewsEngine.parseRSS(rss, feed: feed)
        XCTAssertEqual(articles.count, 2)
        XCTAssertEqual(articles.first?.title, "Solar reaches new milestone")
        XCTAssertEqual(articles.first?.snippet, "Solar news & update")
        XCTAssertNotNil(articles.first?.publishedAt)

        let dupA = NewsArticle(title: "Solar reaches new milestone", url: "https://news.google.com/rss/articles/abc", source: "Google News", category: "top", snippet: "", imageURL: nil, publishedAt: Date(), domain: "news.google.com")
        let dupB = NewsArticle(title: "Solar reaches new milestone", url: "https://example.com/news/solar?utm_source=rss", source: "Example", category: "top", snippet: "", imageURL: nil, publishedAt: Date(), domain: "example.com")
        let merged = SolarNewsEngine.dedupeAndRank([dupA, dupB] + articles, now: Date())
        XCTAssertTrue(merged.contains { $0.url == "https://example.com/news/solar?utm_source=rss" })
        XCTAssertEqual(SolarNewsEngine.filterByCategory(articles, category: NewsCategories.top).count, 2)
        XCTAssertEqual(SolarNewsEngine.search(articles, query: "energy").count, 1)
        XCTAssertEqual(SolarNewsEngine.canonicalURL("https://www.Example.com/a/?q=1"), "example.com/a")
        XCTAssertTrue(SolarNewsEngine.isWrapperURL("https://news.google.com/rss/articles/abc"))
    }

    // MARK: - Memory

    func testMemoryCommandsScrubbingAndRetrieval() {
        XCTAssertEqual(SolarMemoryService.parseCommand("Remember that I prefer dark coffee"), .remember("I prefer dark coffee"))
        XCTAssertEqual(SolarMemoryService.parseCommand("forget that I prefer dark coffee"), .forget("I prefer dark coffee"))
        XCTAssertNil(SolarMemoryService.parseCommand("What is the weather?"))
        let scrubbed = SolarMemoryService.scrubSecrets("my key sk-abcdef1234567890 and card 4111 1111 1111 1111 and otp 123456")
        XCTAssertFalse(scrubbed.contains("sk-abcdef1234567890"))
        XCTAssertFalse(scrubbed.contains("4111 1111"))
        XCTAssertFalse(scrubbed.contains("123456"))
        var items: [MemoryItem] = []
        items = SolarMemoryService.add(items: items, text: "I prefer dark coffee")
        items = SolarMemoryService.add(items: items, text: "My favorite editor is Neovim")
        items = SolarMemoryService.add(items: items, text: "I prefer dark coffee")   // dedupe
        XCTAssertEqual(items.count, 2)
        let hits = SolarMemoryService.retrieve("Which coffee do I like?", items: items)
        XCTAssertEqual(hits.first?.text, "I prefer dark coffee")
        XCTAssertFalse(SolarMemoryService.contextBlock("coffee", items: items).isEmpty)
        let remaining = SolarMemoryService.remove(items: items, matching: "coffee")
        XCTAssertEqual(remaining.count, 1)
        for i in 0..<250 { items = SolarMemoryService.add(items: items, text: "fact number \(i)") }
        XCTAssertLessThanOrEqual(items.filter { $0.kind != "summary" }.count, 200)
    }

    // MARK: - Text helpers

    func testTextUtilHelpers() {
        XCTAssertEqual(TextUtil.stripHTML("<p>Hello <b>Solar</b> &amp; friends</p><script>x()</script>"), "Hello Solar & friends")
        XCTAssertEqual(TextUtil.decodeEntities("Tom &amp; Jerry &#39;s"), "Tom & Jerry 's")
        let links = TextUtil.extractLinks(from: "Check https://example.com/a and www.bbc.com/news and nope")
        XCTAssertEqual(links.first, "https://example.com/a")
        XCTAssertTrue(links.contains("https://www.bbc.com/news"))
        XCTAssertTrue(TextUtil.isHTTPURL("https://example.com"))
        XCTAssertFalse(TextUtil.isHTTPURL("ftp://example.com"))
        XCTAssertEqual(TextUtil.domainOf("https://www.example.com/x"), "example.com")
        XCTAssertEqual(TextUtil.stripMarkdownToPlain("**Hi** there `code` [link](https://x.com)"), "Hi there code link")
        XCTAssertEqual(TextUtil.splitForSpeech("First sentence. Second sentence! Third?", max: 20).count, 3)
        XCTAssertEqual(TextUtil.titleFromMessage("  Hello   world  "), "Hello world")
        let (quote, body) = TextUtil.splitReplyQuote("[Replying to You]\n> earlier\n\nnew reply")
        XCTAssertEqual(quote, "Replying to You")
        XCTAssertEqual(body, "new reply")
    }

    // MARK: - Store, App Lock, Welcome

    func testStorePersistenceAndAppLockPIN() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("solar-tests-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = SolarStore(directory: dir)
        var conv = Conversation(title: "New chat")
        conv.messages.append(ChatMessage(role: .user, content: "Hello"))
        store.saveConversation(conv)
        XCTAssertEqual(store.conversations.count, 1)
        let reloaded = SolarStore(directory: dir)
        XCTAssertEqual(reloaded.conversations.first?.messages.first?.content, "Hello")

        XCTAssertTrue(reloaded.setPin("1234"))
        XCTAssertTrue(reloaded.verifyPin("1234"))
        XCTAssertFalse(reloaded.verifyPin("4321"))
        XCTAssertFalse(reloaded.setPin("12"))
        XCTAssertFalse(reloaded.setPin("abcd"))
        XCTAssertTrue(reloaded.settings.appLockEnabled)
        let backup = reloaded.backupJSON() ?? ""
        XCTAssertFalse(backup.contains(reloaded.settings.pinHash))
        XCTAssertFalse(reloaded.settingsJSON()?.contains(reloaded.settings.pinHash) ?? true)
        XCTAssertTrue(reloaded.clearPin())
        XCTAssertFalse(reloaded.verifyPin("1234"))

        reloaded.updateSettings { $0.theme = "dark"; $0.weatherUnit = "f" }
        XCTAssertEqual(reloaded.settings.theme, "dark")
        XCTAssertEqual(SolarStore(directory: dir).settings.weatherUnit, "f")

        let now = Date()
        let before = reloaded.usage
        reloaded.recordUsage(.chat, now: now)
        XCTAssertEqual(reloaded.usage.used, before.used + 1)
        XCTAssertEqual(reloaded.favoriteIdeaIDs, [])
        XCTAssertEqual(reloaded.toggleFavoriteIdea("cre-image"), ["cre-image"])
    }

    func testWelcomeGateVersion() {
        XCTAssertEqual(WelcomeGate.version, 5)
        XCTAssertEqual(WelcomeCopy.next, "Next  →")
        XCTAssertEqual(WelcomeCopy.getStarted, "Get started")
        XCTAssertTrue(WelcomeGate.needed(onboarded: false, welcomeVersionSeen: 0))
        XCTAssertTrue(WelcomeGate.needed(onboarded: true, welcomeVersionSeen: 4))
        XCTAssertFalse(WelcomeGate.needed(onboarded: true, welcomeVersionSeen: 5))
    }

    // MARK: - Vision / file extraction / ZIP

    func testFileExtractionTextHTMLCodeAndZip() {
        let txt = SolarVisionEngine.extractFile(data: Data("Hello Solar".utf8), name: "notes.txt")
        XCTAssertEqual(txt.kind, "text")
        XCTAssertEqual(txt.text, "Hello Solar")

        let csv = SolarVisionEngine.extractFile(data: Data("a,b\n1,2".utf8), name: "data.csv")
        XCTAssertEqual(csv.kind, "data")

        let code = SolarVisionEngine.extractFile(data: Data("print('hi')".utf8), name: "app.py")
        XCTAssertEqual(code.kind, "code")

        let html = SolarVisionEngine.extractFile(data: Data("<html><body><h1>Title</h1><p>Body text</p></body></html>".utf8), name: "page.html")
        XCTAssertEqual(html.kind, "html")
        XCTAssertTrue(html.text.contains("Title"))

        // Stored ZIP with hello.txt
        let zipB64 = "UEsDBBQAAAAAAGMQnl27PxEBHgAAAB4AAAAJAAAAaGVsbG8udHh0SGVsbG8gU29sYXIgZnJvbSBhIHppcCBhcmNoaXZlUEsBAhQDFAAAAAAAYxCeXbs/EQEeAAAAHgAAAAkAAAAAAAAAAAAAAIABAAAAAGhlbGxvLnR4dFBLBQYAAAAAAQABADcAAABFAAAAAAA="
        let zipData = Data(base64Encoded: zipB64)!
        let entries = ZipReader.unzip(zipData)
        XCTAssertEqual(entries.count, 1)
        XCTAssertEqual(entries.first?.name, "hello.txt")
        XCTAssertEqual(String(data: entries.first?.data ?? Data(), encoding: .utf8), "Hello Solar from a zip archive")
        let zipExtraction = SolarVisionEngine.extractFile(data: zipData, name: "archive.zip")
        XCTAssertEqual(zipExtraction.kind, "zip")
        XCTAssertTrue(zipExtraction.text.contains("Hello Solar"))

        // Stored DOCX-style archive
        let docxB64 = "UEsDBBQAAAAAAGMQnl1NpZPKWgAAAFoAAAARAAAAd29yZC9kb2N1bWVudC54bWw8dzpkb2N1bWVudD48dzpib2R5Pjx3OnA+PHc6cj48dzp0PlNvbGFyIERPQ1ggdGV4dDwvdzp0PjwvdzpyPjwvdzpwPjwvdzpib2R5Pjwvdzpkb2N1bWVudD5QSwECFAMUAAAAAABjEJ5dTaWTyloAAABaAAAAEQAAAAAAAAAAAAAAgAEAAAAAd29yZC9kb2N1bWVudC54bWxQSwUGAAAAAAEAAQA/AAAAiQAAAAAA"
        let docx = SolarVisionEngine.extractFile(data: Data(base64Encoded: docxB64)!, name: "letter.docx")
        XCTAssertEqual(docx.kind, "docx")
        XCTAssertTrue(docx.text.contains("Solar DOCX text"))

        var report = VisionReport(ocrText: "HELLO", labels: ["sun"], barcodes: ["123"], faces: 1, cloudText: "A sunny scene")
        XCTAssertTrue(report.hasAnySignal)
        XCTAssertTrue(report.groundingBlock.contains("OCR"))
        let blocks = SolarVisionEngine.attachmentBlocks([String(repeating: "a", count: 10000), String(repeating: "b", count: 10000)])
        XCTAssertLessThanOrEqual(blocks.count, SolarVisionEngine.attachmentBudget)
        report = VisionReport()
        XCTAssertFalse(report.hasAnySignal)
    }
}
