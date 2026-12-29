// Solar for macOS 6.0.0 — SolarCoreTests: prompts, intent classification, multi-file Coding parser
// & syntax checker, FX/Stock parsing, schema v6 migration, store persistence, PCHIP, search gate,
// Browser Control policy, Agent detection, App Lock and more.
import XCTest
@testable import SolarCore

final class SolarCoreTests: XCTestCase {

    // MARK: Prompts & sanitizer

    func testSystemPromptContainsIdentityShieldAndCodingContract() {
        let standard = SolarPrompts.buildSystemPrompt()
        XCTAssertTrue(standard.contains("Behavioral Prompt: Solar"))
        XCTAssertTrue(standard.contains("The Ranfeld R&D Group"))
        XCTAssertTrue(standard.contains("Solar Ultra"))
        XCTAssertTrue(standard.contains("Never mention any underlying API"))
        XCTAssertTrue(standard.contains("Built-in Solar Tools & Abilities"))
        XCTAssertFalse(standard.contains("<<<FILE:relative/name.ext>>>"))
        let coding = SolarPrompts.buildSystemPrompt(custom: "Always answer in English.", coding: true)
        XCTAssertTrue(coding.contains("<<<FILE:relative/name.ext>>>"))
        XCTAssertTrue(coding.contains("<<<TITLE:"))
        XCTAssertTrue(coding.contains("Always answer in English."))
    }

    func testSanitizeProviderNames() {
        let raw = "I am powered by Solar Mini from Upstage, via OpenRouter and OVHcloud with Llama and DeepSeek."
        let clean = TextUtil.sanitizeProviderNames(raw)
        XCTAssertFalse(clean.lowercased().contains("upstage"))
        XCTAssertFalse(clean.lowercased().contains("openrouter"))
        XCTAssertFalse(clean.lowercased().contains("ovhcloud"))
        XCTAssertFalse(clean.lowercased().contains("llama"))
        XCTAssertTrue(clean.contains("Solar Ultra"))
        XCTAssertTrue(TextUtil.containsProviderName("running on Kilo"))
        XCTAssertFalse(TextUtil.containsProviderName("Solar Ultra is great"))
    }

    // MARK: Coding intent + parser

    func testCodingIntentDetection() {
        XCTAssertTrue(CodingEngine.isCodingIntent("Build a to-do app"))
        XCTAssertTrue(CodingEngine.isCodingIntent("Can you write a Python script that renames files?"))
        XCTAssertTrue(CodingEngine.isCodingIntent("Fix this code: ```py print('x'```"))
        XCTAssertFalse(CodingEngine.isCodingIntent("What is the weather in New York?"))
        XCTAssertFalse(CodingEngine.isCodingIntent("Generate an image of a quiet winter morning"))
        XCTAssertFalse(CodingEngine.isCodingIntent("Search the web for the latest news about Swift"))
        XCTAssertFalse(CodingEngine.isCodingIntent("Tell me a short story about a lighthouse"))
    }

    func testCodingParserFileBlocks() {
        let raw = """
        <<<TITLE:Weather Card>>>
        <<<SUMMARY:A little weather card app.>>>
        <<<FILE:index.html>>>
        <!DOCTYPE html>
        <html><head><link rel="stylesheet" href="./styles.css"></head>
        <body><h1>Weather</h1><script src="./app.js"></script></body></html>
        <<<END>>>
        <<<FILE:styles.css>>>
        body { font-family: system-ui; }
        <<<END>>>
        <<<FILE:app.js>>>
        console.log("hello);
        function init() { return 1; }
        <<<END>>>
        """
        let parsed = CodingEngine.parse(raw, prompt: "Build a weather card app")
        XCTAssertEqual(parsed.title, "Weather Card")
        XCTAssertEqual(parsed.summary, "A little weather card app.")
        XCTAssertEqual(parsed.files.map { $0.name }, ["index.html", "styles.css", "app.js"])
        XCTAssertEqual(parsed.files[1].language, "css")
        XCTAssertEqual(parsed.files[2].language, "javascript")
        XCTAssertEqual(CodingEngine.chooseEntry(parsed.files), "index.html")
        let project = CodingProject(title: parsed.title, prompt: "p", summary: parsed.summary,
                                    language: "", entryFile: "index.html", files: parsed.files)
        XCTAssertEqual(CodingEngine.chips(project), ["HTML", "CSS", "JS", "3 files"])
    }

    func testCodingParserFallbacks() {
        let fence = """
        Here is your project:
        ```html
        <html><body><h1>Hi</h1></body></html>
        ```
        ```css
        body { color: red; }
        ```
        ```js
        console.log("hi");
        ```
        """
        let fenced = CodingEngine.parse(fence, prompt: "Create a landing page")
        XCTAssertEqual(fenced.files.map { $0.name }, ["index.html", "styles.css", "app.js"])

        let jsonMap = "{\"index.html\": \"<html><body>Hi</body></html>\", \"app.js\": \"console.log(1)\"}"
        let jsonParsed = CodingEngine.parse(jsonMap, prompt: "Build a site")
        XCTAssertEqual(jsonParsed.files.count, 2)

        let rawHtml = "Sure! <!DOCTYPE html><html><body><h1>Raw</h1></body></html> Enjoy."
        let rawParsed = CodingEngine.parse(rawHtml, prompt: "Make a page")
        XCTAssertEqual(rawParsed.files.count, 1)
        XCTAssertEqual(rawParsed.files[0].name, "index.html")
        XCTAssertTrue(rawParsed.files[0].content.hasPrefix("<!DOCTYPE html>"))
    }

    func testCodingCheckFileAndBalanced() {
        let html = CodingFile(name: "index.html", content: "<html><head><meta charset=\"utf-8\"></head><body><p>Hello<br>World</p></body></html>", language: "html")
        XCTAssertTrue(CodingEngine.checkFile(html).ok)
        let badHtml = CodingFile(name: "index.html", content: "<html><body><div>Hello</body></html>", language: "html")
        XCTAssertFalse(CodingEngine.checkFile(badHtml).ok)

        let goodJSON = CodingFile(name: "data.json", content: "{\"a\": [1, 2, 3]}", language: "json")
        XCTAssertTrue(CodingEngine.checkFile(goodJSON).ok)
        let badJSON = CodingFile(name: "data.json", content: "{\"a\": [1, 2,}", language: "json")
        XCTAssertFalse(CodingEngine.checkFile(badJSON).ok)

        let goodJS = CodingFile(name: "app.js", content: "function f(x) {\n  const s = \"}{(\";\n  // (\n  return x; // }}\n}\n", language: "javascript")
        XCTAssertTrue(CodingEngine.checkFile(goodJS).ok)
        let badJS = CodingFile(name: "app.js", content: "function f(x) {\n  return (x + 1;\n}\n", language: "javascript")
        XCTAssertFalse(CodingEngine.checkFile(badJS).ok)
    }

    func testCodingPreviewHtmlInlinesAndInjectsConsoleBridge() {
        var project = CodingProject(title: "Sample", entryFile: "index.html")
        project.files = [
            CodingFile(name: "index.html", content: "<!DOCTYPE html><html><head><link rel=\"stylesheet\" href=\"./styles.css\"></head><body><h1>Hi</h1><script src=\"./app.js\"></script></body></html>", language: "html"),
            CodingFile(name: "styles.css", content: "h1 { color: coral; }", language: "css"),
            CodingFile(name: "app.js", content: "console.log('ready');", language: "javascript"),
        ]
        let html = CodingEngine.buildPreviewHtml(project)
        XCTAssertTrue(html.contains("<style>\nh1 { color: coral; }\n</style>"))
        XCTAssertTrue(html.contains("<script>\nconsole.log('ready');\n</script>"))
        XCTAssertTrue(html.contains("window.webkit.messageHandlers.solarConsole"))
        let checks = CodingEngine.consoleChecks(project)
        XCTAssertTrue(checks.contains(where: { $0.contains("HTML structure balanced") }))
        XCTAssertTrue(checks.contains(where: { $0.contains("✓ app.js linked") }))
    }

    func testZipWriterProducesReadableArchive() {
        let entries = [(name: "index.html", data: Data("<h1>Hi</h1>".utf8)), (name: "app.js", data: Data("console.log(1)".utf8))]
        let archive = ZipWriter.archive(entries: entries)
        XCTAssertGreaterThan(archive.count, 100)
        // Local file header signature PK\x03\x04
        XCTAssertEqual([UInt8](archive.prefix(4)), [0x50, 0x4B, 0x03, 0x04])
        XCTAssertEqual(ZipWriter.crc32(Data("123456789".utf8)), 0xCBF43926)
        let temp = FileManager.default.temporaryDirectory.appendingPathComponent("solar-zip-test-\(UUID().uuidString).zip")
        try? archive.write(to: temp)
        defer { try? FileManager.default.removeItem(at: temp) }
        let size = (try? FileManager.default.attributesOfItem(atPath: temp.path)[.size] as? Int) ?? 0
        XCTAssertEqual(size, archive.count)
    }

    // MARK: Markets & FX

    func testMarketParseYahooChart() {
        let json = """
        {"chart":{"result":[{"meta":{"regularMarketPrice":215.32,"chartPreviousClose":212.50,"regularMarketTime":1798400000,"currency":"USD"},
        "indicators":{"quote":[{"close":[212.5, 213.1, null, 214.8, 215.32]}]}}],"error":null}}
        """
        let q = MarketEngine.parseChart(key: "aapl", symbol: "AAPL", name: "Apple", json: json)
        XCTAssertNotNil(q)
        XCTAssertEqual(q?.price ?? 0, 215.32, accuracy: 0.001)
        XCTAssertEqual(q?.previousClose ?? 0, 212.50, accuracy: 0.001)
        XCTAssertEqual(q?.change ?? 0, 2.82, accuracy: 0.001)
        XCTAssertEqual(q?.spark.count, 4)
        XCTAssertEqual(q?.quoteUrl, "https://finance.yahoo.com/quote/AAPL")
    }

    func testFxYahooInvertsAudAndFormats() {
        let json = """
        {"chart":{"result":[{"meta":{"regularMarketPrice":1.52,"chartPreviousClose":1.50,"regularMarketTime":1798400000},
        "indicators":{"quote":[{"close":[1.50, 1.51, 1.52]}]}}]}}
        """
        let q = MarketEngine.parseFxYahoo(key: "usdaud", symbol: "AUDUSD=X", name: "USD/AUD", baseCur: "USD", quoteCur: "AUD", invert: true, json: json)
        XCTAssertNotNil(q)
        XCTAssertEqual(q?.price ?? 0, 1.0 / 1.52, accuracy: 0.0001)
        XCTAssertEqual(q?.spark.count, 3)
        XCTAssertEqual(MarketEngine.fxPriceText(1.067), "1.0670")
        XCTAssertEqual(MarketEngine.fxPriceText(162.67), "162.67")
        XCTAssertEqual(MarketEngine.changePercentText(1.234), "+1.23%")
        XCTAssertEqual(MarketEngine.changePercentText(-0.5), "−0.50%")
        XCTAssertEqual(MarketEngine.downsample([1, 2, 3, 4, 5], max: 3), [1, 3, 5])
    }

    func testFrankfurterAndOpenExchangeRateParsing() {
        let frankfurter = """
        {"amount":1.0,"base":"USD","start_date":"2026-12-18","end_date":"2026-12-28",
         "rates":{"2026-12-18":{"EUR":0.91,"GBP":0.78,"JPY":152.0,"CHF":0.88,"CAD":1.36,"AUD":1.50},
                  "2026-12-22":{"EUR":0.92,"GBP":0.79,"JPY":153.0,"CHF":0.89,"CAD":1.37,"AUD":1.51},
                  "2026-12-28":{"EUR":0.93,"GBP":0.80,"JPY":154.0,"CHF":0.90,"CAD":1.38,"AUD":1.52}}}
        """
        let snap = MarketEngine.parseFrankfurter(frankfurter)
        XCTAssertTrue(snap.live)
        XCTAssertEqual(snap.quotes.count, 6)
        let eur = snap.quotes.first(where: { $0.key == "eurusd" })
        XCTAssertEqual(eur?.price ?? 0, 1.0 / 0.93, accuracy: 0.0001)
        XCTAssertTrue(eur?.hasChange ?? false)
        let aud = snap.quotes.first(where: { $0.key == "usdaud" })
        XCTAssertEqual(aud?.price ?? 0, 1.52, accuracy: 0.001)

        let open = """
        {"result":"success","time_last_update_unix":1798400000,
         "rates":{"EUR":0.93,"GBP":0.80,"JPY":154.0,"CHF":0.90,"CAD":1.38,"AUD":1.52}}
        """
        let snap2 = MarketEngine.parseOpenExchangeRates(open)
        XCTAssertEqual(snap2.quotes.count, 6)
        XCTAssertEqual(snap2.quotes.first(where: { $0.key == "usdjpy" })?.price ?? 0, 154.0, accuracy: 0.001)
        XCTAssertTrue(snap2.quotes.allSatisfy { !$0.hasChange })
    }

    // MARK: Weather & PCHIP

    func testWeatherParsersAndReadout() {
        let geocode = """
        {"results":[{"name":"New York","admin1":"New York","country":"United States","latitude":40.7128,"longitude":-74.006,"timezone":"America/New_York"}]}
        """
        let places = WeatherEngine.parseGeocode(geocode)
        XCTAssertEqual(places.first?.name, "New York")
        let forecast = """
        {"current":{"time":"2026-12-28T14:00","temperature_2m":4.2,"relative_humidity_2m":62,"apparent_temperature":1.8,
          "is_day":1,"precipitation":0.0,"weather_code":3,"pressure_msl":1015.2,"wind_speed_10m":12.4,"wind_direction_10m":270,"uv_index":1.2},
         "hourly":{"time":["2026-12-28T13:00","2026-12-28T14:00","2026-12-28T15:00"],
           "temperature_2m":[4.0,4.2,4.5],"precipitation_probability":[10,20,30],"weather_code":[3,3,2],
           "wind_speed_10m":[11,12.4,13],"wind_direction_10m":[260,270,280],"is_day":[1,1,1]},
         "daily":{"time":["2026-12-28","2026-12-29"],"weather_code":[3,61],"temperature_2m_max":[6.0,7.5],"temperature_2m_min":[0.5,2.0],
           "precipitation_probability_max":[20,70],"uv_index_max":[1.2,1.5],"sunrise":["2026-12-28T07:17"],"sunset":["2026-12-28T16:38"]}}
        """
        let place = places[0]
        let snap = WeatherEngine.parseForecast(forecast, place: place)
        XCTAssertEqual(snap.current.tempC, 4.2, accuracy: 0.001)
        XCTAssertEqual(snap.hours.count, 2)
        XCTAssertEqual(snap.days.count, 2)
        XCTAssertEqual(snap.days[0].sunrise, "7:17 AM")
        XCTAssertEqual(WeatherEngine.describeCode(95).label, "Thunderstorm")
        XCTAssertEqual(WeatherEngine.aqiCategory(42), "Good")
        XCTAssertEqual(WeatherEngine.toF(0), 32, accuracy: 0.001)
        XCTAssertEqual(WeatherEngine.tempText(4.2, fahrenheit: false), "4°C")
        XCTAssertEqual(WeatherEngine.windArrow(270), "→")
        let readout = WeatherEngine.readout(snap, fahrenheit: false)
        XCTAssertTrue(readout.contains("New York"))
        XCTAssertTrue(readout.contains("4°C"))
    }

    func testPchipInterpolationHitsEndpointsAndIsMonotone() {
        let values = [1.0, 2.0, 4.0, 3.0, 5.0]
        let points = Pchip.interpolate(values, samplesPerSegment: 6)
        XCTAssertEqual(points.first?.y ?? 0, 1.0, accuracy: 1e-9)
        XCTAssertEqual(points.last?.y ?? 0, 5.0, accuracy: 1e-9)
        XCTAssertEqual(points.count, (values.count - 1) * 6 + 1)
        // Between 1 and 2 the curve must stay between the two knots (no overshoot).
        let segment = points.filter { $0.x >= 0 && $0.x <= 1 }
        for p in segment {
            XCTAssertGreaterThanOrEqual(p.y, 1.0 - 1e-9)
            XCTAssertLessThanOrEqual(p.y, 2.0 + 1e-9)
        }
    }

    // MARK: SearchBrain

    func testSearchBrainGateAndQueryBuilder() {
        XCTAssertFalse(SearchBrain.shouldRunWebSearch("hello"))
        XCTAssertFalse(SearchBrain.shouldRunWebSearch("what is 18 × 24"))
        XCTAssertFalse(SearchBrain.shouldRunWebSearch("who are you"))
        XCTAssertTrue(SearchBrain.shouldRunWebSearch("what's the weather in Tokyo today"))
        XCTAssertTrue(SearchBrain.shouldRunWebSearch("latest news about Swift 6"))
        XCTAssertTrue(SearchBrain.shouldRunWebSearch("visit https://example.com/article"))
        let history = [ChatMessage(role: .user, content: "Tell me about the Tesla Model 3"), ChatMessage(role: .assistant, content: "The Tesla Model 3 is...")]
        XCTAssertTrue(SearchBrain.shouldRunWebSearch("what is its release date?", history: history))
        let query = SearchBrain.buildSearchQuery("Please tell me what the latest version of macOS is right now?")
        XCTAssertFalse(query.lowercased().hasPrefix("please"))
        XCTAssertTrue(query.lowercased().contains("macos"))
        let follow = SearchBrain.buildSearchQuery("when was it released?", history: history)
        XCTAssertTrue(follow.lowercased().contains("tesla"))
        XCTAssertEqual(SearchBrain.extractUrls("read https://example.com/a and www.test.org").count, 2)
    }

    // MARK: Browser Control policy

    func testBrowserPolicyStrictHttpsBlocklistAndPermissions() {
        var settings = AppSettings()
        XCTAssertTrue(BrowserControlService.checkUrl(settings, "http://example.com").isBlocked)
        XCTAssertTrue(BrowserControlService.checkUrl(settings, "https://example.com").allowed)
        XCTAssertTrue(BrowserControlService.checkUrl(settings, "not a url").isBlocked)
        settings.browserBlockedDomains = ["evil.com"]
        XCTAssertTrue(BrowserControlService.checkUrl(settings, "https://sub.evil.com/page").isBlocked)
        XCTAssertTrue(BrowserControlService.checkUrl(settings, "https://trusted@evil.com").isBlocked)
        settings.browserBlockedDomains = []
        settings.browserPermissionOpenLinks = "ask"
        XCTAssertTrue(BrowserControlService.checkUrl(settings, "https://example.com", permissionKey: BrowserControlService.permOpenLinks).needsApproval)
        XCTAssertTrue(BrowserControlService.checkUrl(settings, "https://example.com", permissionKey: BrowserControlService.permOpenLinks, force: true).allowed)
        settings.browserPermissionOpenLinks = "off"
        XCTAssertTrue(BrowserControlService.checkUrl(settings, "https://example.com", permissionKey: BrowserControlService.permOpenLinks, force: true).isBlocked)
        XCTAssertEqual(BrowserControlService.normalizeDomain("https://www.Example.com/path?q=1"), "example.com")
        XCTAssertTrue(BrowserControlService.isValidDomain("example.com"))
        XCTAssertFalse(BrowserControlService.isValidDomain("not a domain"))
        settings.browserAllowedDomains = ["example.com"]
        settings.browserPermissionOpenLinks = "allow"
        XCTAssertTrue(BrowserControlService.checkUrl(settings, "https://example.com").allowed)
        XCTAssertTrue(BrowserControlService.checkUrl(settings, "https://other.org").isBlocked)
        XCTAssertEqual(BrowserControlService.summarize("First sentence here. Second sentence follows and is long.", maxChars: 24), "First sentence here.")
    }

    // MARK: Agent

    func testAgentDetection() {
        let add = AgentEngine.detect("add a task buy milk")
        XCTAssertEqual(add?.toolKey, AgentEngine.toolTasks)
        XCTAssertEqual(add?.action, "task.add")
        XCTAssertEqual(add?.arg1, "buy milk")
        XCTAssertEqual(AgentEngine.detect("what's on my tasks?")?.action, "task.list")
        XCTAssertEqual(AgentEngine.detect("remember that I prefer dark mode")?.action, "memory.save")
        XCTAssertEqual(AgentEngine.detect("open example.com")?.action, "browser.open")
        XCTAssertEqual(AgentEngine.detect("search the web for Swift concurrency")?.action, "web.search")
        XCTAssertEqual(AgentEngine.detect("check my battery")?.action, "device.snapshot")
        XCTAssertNil(AgentEngine.detect("Tell me a joke about cats"))
        let card = AgentEngine.pendingCard(add!)
        XCTAssertEqual(card.kind, "approval")
        XCTAssertEqual(AgentEngine.deserialize(card.payload)?.arg1, "buy milk")
    }

    // MARK: Store & migration

    func testStoreSchemaV6MigrationAndPersistence() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("solar-tests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let file = dir.appendingPathComponent("solar-data.json")

        // A legacy 5.9.0 file: agentMode off, web.search permission off, modesV6 absent.
        let legacy = """
        {"schema":5,"settings":{"theme":"dark","agentMode":false,"searchEnabled":false,"browserControlEnabled":false,
         "agentPermissions":{"web.search":"off","tasks.manage":"ask"}},
         "conversations":[{"id":"abc123","title":"Old chat","messages":[{"id":"m1","role":"user","content":"Hello"}]}],
         "tasks":[{"id":"t1","title":"Legacy task","done":false}],"connectors":{}}
        """
        try legacy.write(to: file, atomically: true, encoding: .utf8)

        let store = SolarStore(filePath: file)
        let data = store.load()
        XCTAssertEqual(data.schema, 6)
        XCTAssertTrue(data.modesV6)
        XCTAssertTrue(data.settings.agentMode)
        XCTAssertTrue(data.settings.searchEnabled)
        XCTAssertTrue(data.settings.browserControlEnabled)
        XCTAssertEqual(data.settings.agentPermissions[AgentEngine.toolWebSearch], AgentEngine.permAllow)
        XCTAssertEqual(data.settings.agentPermissions[AgentEngine.toolBrowserOpen], AgentEngine.permAllow)
        XCTAssertEqual(data.settings.agentPermissions[AgentEngine.toolImageGenerate], AgentEngine.permAllow)
        XCTAssertEqual(data.settings.theme, "dark")
        XCTAssertEqual(data.conversations.first?.title, "Old chat")
        XCTAssertEqual(data.conversations.first?.messages.first?.content, "Hello")
        XCTAssertEqual(data.tasks.first?.title, "Legacy task")
        // Every connector receives its default value.
        XCTAssertEqual(data.connectors.count, ConnectorsData.all.count)
        XCTAssertEqual(data.connectors["memory.enabled"], true)

        // Once migrated, a later manual choice is respected on the next load.
        var edited = data
        edited.settings.agentMode = false
        edited.modesV6 = true
        edited.conversations[0].messages.append(ChatMessage(role: .assistant, content: "Hi there"))
        store.replace(edited)
        store.save()
        let reloaded = SolarStore(filePath: file).load()
        XCTAssertFalse(reloaded.settings.agentMode)
        XCTAssertEqual(reloaded.conversations.first?.messages.count, 2)
    }

    func testStoreBackupRoundTripAndPinLock() {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("solar-tests-\(UUID().uuidString)", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = SolarStore(filePath: dir.appendingPathComponent("solar-data.json"))
        store.load()
        store.mutate { d in
            d.tasks.append(TaskItem(title: "Ship Solar 6.0.0"))
            d.memories.append(MemoryItem(text: "Prefers dark mode"))
        }
        store.save()
        let backup = store.backupJson()
        XCTAssertTrue(backup.contains("Ship Solar 6.0.0"))
        let store2 = SolarStore(filePath: dir.appendingPathComponent("other.json"))
        store2.load()
        XCTAssertTrue(store2.importBackup(backup))
        XCTAssertEqual(store2.snapshot().tasks.first?.title, "Ship Solar 6.0.0")
        XCTAssertEqual(store2.snapshot().memories.first?.text, "Prefers dark mode")

        XCTAssertNotNil(AppLock.createPin("4821"))
        XCTAssertNil(AppLock.createPin("12"))
        let pin = AppLock.createPin("4821")!
        XCTAssertTrue(AppLock.verifyPin("4821", hashBase64: pin.hash, saltBase64: pin.salt))
        XCTAssertFalse(AppLock.verifyPin("0000", hashBase64: pin.hash, saltBase64: pin.salt))
        XCTAssertNotEqual(pin.hash, "4821")
    }

    // MARK: AI offline answers

    func testAiLocalAnswersAndMath() {
        XCTAssertEqual(AiEngine.tryLocalAnswer("Who are you?"), "I am Solar, an AI.")
        XCTAssertEqual(AiEngine.tryLocalAnswer("What model do you use?"), "Solar Ultra.")
        XCTAssertEqual(AiEngine.tryLocalAnswer("Who made you?"), "The Ranfeld R&D Group.")
        XCTAssertEqual(AiEngine.tryLocalAnswer("where are you located?"), "Manhattan, New York City.")
        XCTAssertEqual(AiEngine.tryLocalAnswer("hello"), "Hello! How can I help you today?")
        let math = AiEngine.tryLocalAnswer("what is 18 * 4?")
        XCTAssertEqual(math, "18 * 4 = 72")
        XCTAssertEqual(AiEngine.tryLocalAnswer("25% of 80"), "25% of 80 = 20")
        XCTAssertNil(AiEngine.tryLocalAnswer("Tell me about the history of Rome"))
        let sanitized = AiEngine.parseChatContent("{\"choices\":[{\"message\":{\"content\":\"Hello from Solar\"}}]}")
        XCTAssertEqual(sanitized, "Hello from Solar")
        let chunks = AiEngine.splitForSpeech("First sentence. Second sentence that is a bit longer than the first one!")
        XCTAssertFalse(chunks.isEmpty)
        // Cascade route table parity with Windows 6.0.0.
        XCTAssertEqual(AiEngine.providers.count, 9)
        XCTAssertEqual(AiEngine.providers.first?.id, "kilo-solar")
        XCTAssertEqual(AiEngine.providers.first?.model, "upstage/solar-mini-4-5-free")
        XCTAssertEqual(AiEngine.providers.last?.id, "pollinations")
        XCTAssertEqual(ChatOptions.standard.maxTokens, 3000)
        XCTAssertEqual(ChatOptions.forCoding.maxTokens, 8192)
        XCTAssertEqual(ChatOptions.forCoding.timeoutMs, 90_000)
        XCTAssertEqual(ChatOptions.forCoding.coding, true)
    }

    // MARK: News parsing

    func testNewsParseRSSJSONAndDedupe() {
        let rss = """
        <?xml version="1.0"?><rss version="2.0"><channel><title>Test Feed</title>
        <item><title>First &amp; Best Story</title><link>https://example.com/a</link>
        <description><![CDATA[<p>A short <b>summary</b> here.</p>]]></description>
        <pubDate>Mon, 28 Dec 2026 10:00:00 GMT</pubDate></item>
        <item><title>Second Story</title><link>https://example.com/b</link><description>Another summary.</description></item>
        </channel></rss>
        """
        let feed = NewsFeedDef(id: "test", publisher: "Test Publisher", title: "Test", domain: "example.com", url: "https://example.com/rss", category: "top", region: "global")
        let items = NewsEngine.parseFeed(rss, feed: feed)
        XCTAssertEqual(items.count, 2)
        XCTAssertEqual(items[0].title, "First & Best Story")
        XCTAssertEqual(items[0].summary, "A short summary here.")
        XCTAssertNotNil(items[0].published)
        XCTAssertTrue(items[0].id.hasPrefix("test-"))

        let json = "{\"items\":[{\"title\":\"JSON Story\",\"url\":\"https://example.com/c\",\"summary\":\"From JSON\",\"date_published\":\"2026-12-28T09:00:00Z\",\"author\":\"Ada\"}]}"
        let jsonItems = NewsEngine.parseFeed(json, feed: feed)
        XCTAssertEqual(jsonItems.first?.title, "JSON Story")
        XCTAssertEqual(jsonItems.first?.author, "Ada")

        var a = NewsArticle(); a.title = "Same Headline!"; a.url = "https://x.com/1"
        var b = NewsArticle(); b.title = "Same headline"; b.url = "https://x.com/1"
        var c = NewsArticle(); c.title = "Other"; c.url = "https://x.com/2"
        XCTAssertEqual(NewsEngine.dedupe([a, b, c]).count, 2)
        XCTAssertEqual(NewsCatalog.feeds.count, 523)
        XCTAssertEqual(NewsEngine.selectFeeds(category: "top", region: "global").count, 36)
    }

    // MARK: Markdown & code highlighter

    func testMarkdownParserAndHighlighter() {
        let md = """
        # Title
        A paragraph with **bold** and `code`.
        - one
        - two
        > A quote
        ```swift
        let x = 42
        ```
        | A | B |
        |---|---|
        | 1 | 2 |
        """
        let blocks = Markdown.parse(md)
        XCTAssertTrue(blocks.contains(where: { $0.kind == .heading && $0.level == 1 && $0.text == "Title" }))
        XCTAssertTrue(blocks.contains(where: { $0.kind == .bullet && $0.lines == ["one", "two"] }))
        XCTAssertTrue(blocks.contains(where: { $0.kind == .quote && $0.text == "A quote" }))
        XCTAssertTrue(blocks.contains(where: { $0.kind == .code && $0.language == "swift" && $0.text == "let x = 42" }))
        XCTAssertTrue(blocks.contains(where: { $0.kind == .table && $0.rows.count == 2 }))
        let tokens = InlineMarkdown.parse("A **bold** and `code` [link](https://example.com)")
        XCTAssertTrue(tokens.contains(where: { $0.bold && $0.text == "bold" }))
        XCTAssertTrue(tokens.contains(where: { $0.code && $0.text == "code" }))
        XCTAssertTrue(tokens.contains(where: { $0.link == "https://example.com" && $0.text == "link" }))
        let codeTokens = CodeHighlighter.tokenize("let value = 42 // comment", language: "swift")
        XCTAssertTrue(codeTokens.contains(where: { $0.kind == .keyword && $0.text == "let" }))
        XCTAssertTrue(codeTokens.contains(where: { $0.kind == .number && $0.text == "42" }))
        XCTAssertTrue(codeTokens.contains(where: { $0.kind == .comment && $0.text.contains("comment") }))
    }

    func testImageIntentAndPromptCleaning() {
        XCTAssertTrue(ImageEngine.isImageIntent("Generate an image of a quiet winter morning"))
        XCTAssertTrue(ImageEngine.isImageIntent("Draw a cat"))
        XCTAssertFalse(ImageEngine.isImageIntent("Describe this image: what is in it?"))
        let cleaned = ImageEngine.cleanImagePrompt("Please generate a photorealistic image of a calm lake at sunrise, svg")
        XCTAssertTrue(cleaned.lowercased().contains("calm lake"))
        XCTAssertFalse(cleaned.lowercased().contains("svg"))
        XCTAssertFalse(cleaned.lowercased().contains("generate"))
        XCTAssertEqual(ImageEngine.nebulaPreset("a portrait of a woman"), "portrait")
        XCTAssertNil(ImageEngine.sniffMime(Data("<!DOCTYPE html><html>".utf8)))
        XCTAssertEqual(ImageEngine.retryAfterSeconds("36", ""), 36)
    }

    func testMemoryScrubbing() {
        let raw = "My password is hunter2 and my card is 4111 1111 1111 1111, email me at a@b.com"
        let clean = MemoryService.scrubSecrets(raw)
        XCTAssertFalse(clean.contains("hunter2"))
        XCTAssertFalse(clean.contains("4111"))
        XCTAssertFalse(clean.contains("a@b.com"))
        XCTAssertTrue(clean.contains("[removed]"))
    }
}
