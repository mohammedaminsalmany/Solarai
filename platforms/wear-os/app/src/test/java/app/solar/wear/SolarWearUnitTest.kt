package app.solar.wear

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SolarWearUnitTest {

    private val forbiddenHost: String = listOf("poll", "ina", "tions").joinToString("")

    // ---------- AI prompt + language rules ----------

    @Test
    fun systemPromptCarriesSolarIdentityAndLanguageRules() {
        val sys = SolarPrompts.buildSystemPrompt(null, "Hello there")
        assertTrue(sys.contains("Solar Ultra"))
        assertTrue(sys.contains("Ranfeld R&D Group"))
        assertTrue(sys.contains("Manhattan, New York City"))
        assertTrue(sys.contains("OUTPUT LANGUAGE \u2014 English only"))
        assertTrue(sys.contains("unable to speak in other languages yet"))
        assertTrue(sys.contains("language model is still learning other languages"))
        assertTrue(sys.contains("Wear OS smartwatch"))
        assertFalse(sys.lowercase().contains(forbiddenHost))
        assertFalse(sys.contains(SolarPrompts.FOREIGN_SCRIPT_NOTE))
    }

    @Test
    fun foreignScriptDetectionAndReminder() {
        assertTrue(SolarLanguage.hasForeignScript("\u0633\u0644\u0627\u0645 \u062F\u0646\u06CC\u0627")) // Persian
        assertTrue(SolarLanguage.hasForeignScript("\u041F\u0440\u0438\u0432\u0435\u0442")) // Cyrillic
        assertTrue(SolarLanguage.hasForeignScript("\u4F60\u597D")) // CJK
        assertFalse(SolarLanguage.hasForeignScript("Hello, how are you? (5 + 3 = 8) \uD83D\uDE00"))
        assertFalse(SolarLanguage.hasForeignScript("```\n\u0633\u0644\u0627\u0645\n```"))
        assertFalse(SolarLanguage.hasForeignScript(""))

        val sys = SolarPrompts.buildSystemPrompt(null, "\u0633\u0644\u0627\u0645")
        assertTrue(sys.contains(SolarPrompts.FOREIGN_SCRIPT_NOTE))
        assertTrue(sys.endsWith(SolarPrompts.LANGUAGE_RULE))

        val messages = SolarBrain.buildMessages(listOf(AiMessage("user", "\u062D\u0627\u0644 \u0634\u0645\u0627 \u0686\u0637\u0648\u0631 \u0627\u0633\u062A\u061F")))
        assertEquals("system", messages[0].role)
        assertTrue(messages[1].content.endsWith(SolarBrain.FOREIGN_REMINDER))
    }

    @Test
    fun otherLanguageRequestHeuristics() {
        assertTrue(SolarLanguage.isOtherLanguageRequest("Can you speak in Persian?"))
        assertTrue(SolarLanguage.isOtherLanguageRequest("Answer in Spanish please"))
        assertTrue(SolarLanguage.isOtherLanguageRequest("Translate the conversation to French"))
        assertTrue(SolarLanguage.isOtherLanguageRequest("Talk to me in German"))
        assertTrue(SolarLanguage.isOtherLanguageRequest("\u0628\u0647 \u0641\u0627\u0631\u0633\u06CC \u062C\u0648\u0627\u0628 \u0628\u062F\u0647"))
        assertFalse(SolarLanguage.isOtherLanguageRequest("What is the weather in New York?"))
        assertFalse(SolarLanguage.isOtherLanguageRequest("Tell me a joke in English"))
    }

    // ---------- Reply parser / sanitizer ----------

    @Test
    fun replyParserStripsThinkBlocksIntoReasoning() {
        val raw = JSONObject().put(
            "choices",
            org.json.JSONArray().put(
                JSONObject()
                    .put("finish_reason", "stop")
                    .put(
                        "message",
                        JSONObject().put("role", "assistant").put("content", "<think>The user greets me.</think>Hello! How can I help?")
                    )
            )
        ).toString()
        val p = SolarReplyParser.parse(raw)
        assertEquals("Hello! How can I help?", p.content)
        assertEquals("The user greets me.", p.reasoning)
    }

    @Test
    fun replyParserReadsReasoningFieldAndContentArray() {
        val raw = JSONObject().put(
            "choices",
            org.json.JSONArray().put(
                JSONObject().put("finish_reason", "stop").put(
                    "message",
                    JSONObject()
                        .put("reasoning_content", "step one")
                        .put("content", org.json.JSONArray().put(JSONObject().put("type", "text").put("text", "Final answer.")))
                )
            )
        ).toString()
        val p = SolarReplyParser.parse(raw)
        assertEquals("Final answer.", p.content)
        assertEquals("step one", p.reasoning)
    }

    @Test
    fun replyParserHandlesUnclosedThinkAndBadJson() {
        val raw = JSONObject().put(
            "choices",
            org.json.JSONArray().put(JSONObject().put("message", JSONObject().put("content", "<think>still thinking..."))).toString()
        ).toString()
        val p = SolarReplyParser.parse(raw)
        assertEquals("", p.content)
        assertEquals("", SolarReplyParser.parse("not json").content)
    }

    @Test
    fun sanitizerRemovesProviderNames() {
        val dirty = "Powered by OpenRouter, Upstage and kilo with solar-mini; also OVHcloud and Gemini. Solar Ultra Solar Ultra"
        val clean = SolarSanitizer.sanitize(dirty)
        assertFalse(clean.contains("OpenRouter"))
        assertFalse(clean.contains("Upstage"))
        assertFalse(clean.contains("kilo"))
        assertFalse(clean.contains("OVHcloud"))
        assertFalse(clean.contains("Gemini"))
        assertTrue(clean.contains("Solar Ultra"))
        assertFalse(clean.contains("Solar Ultra Solar Ultra"))
        // ordinary words containing the fragments stay intact (ChatGPT, Kilobyte)
        assertEquals("ChatGPT works in real time.", SolarSanitizer.sanitize("ChatGPT works in real time."))
    }

    @Test
    fun sanitizeReasoningStripsTagsAndCapsLength() {
        val long = "<think>" + "word ".repeat(400) + "</think>"
        val out = SolarSanitizer.sanitizeReasoning(long)
        assertFalse(out.contains("<think>"))
        assertTrue(out.length <= 701)
    }

    @Test
    fun shortRetryHintParsing() {
        assertEquals(3000L, SolarBrain.shortRetryHintMs("3", ""))
        assertEquals(2000L, SolarBrain.shortRetryHintMs(null, "Please retry in 2 seconds"))
        assertEquals(500L, SolarBrain.shortRetryHintMs(null, "retry after 500ms"))
        assertEquals(1200L, SolarBrain.shortRetryHintMs(null, "Please retry in a second"))
        assertEquals(0L, SolarBrain.shortRetryHintMs(null, "{" + "\"error\":\"quota\"}"))
    }

    // ---------- Routes ----------

    @Test
    fun routesAreTheLiveKeyFreeCascade() {
        val ids = SolarRoutes.ALL.map { it.id }
        assertTrue(ids.containsAll(listOf("flm", "kilo-solar", "kilo-auto", "openrouter-absent".let { "kilo-openrouter" }, "ovh-deepseek")))
        for (r in SolarRoutes.ALL) {
            assertFalse((r.url + r.model).lowercase().contains(forbiddenHost))
            assertTrue(r.url.startsWith("https://"))
        }
        val deep = SolarRoutes.ordered(deep = true, hasContext = false)
        assertEquals(listOf("kilo-auto", "kilo-openrouter"), deep.take(2).map { it.id })
        assertEquals(SolarRoutes.ALL.map { it.id }, SolarRoutes.ordered(deep = true, hasContext = true).map { it.id })
        assertEquals(SolarRoutes.ALL.map { it.id }, SolarRoutes.ordered(deep = false, hasContext = false).map { it.id })
    }

    @Test
    fun deepQuestionHeuristic() {
        assertTrue(SolarBrain.isDeepQuestion("Explain why the sky is blue"))
        assertTrue(SolarBrain.isDeepQuestion("Compare electric and hybrid cars"))
        assertFalse(SolarBrain.isDeepQuestion("hi"))
        assertFalse(SolarBrain.isDeepQuestion("2+2"))
    }

    @Test
    fun messageBuilderTrimsLongHistory() {
        val history = ArrayList<AiMessage>()
        history.add(AiMessage("system", "ignored"))
        for (i in 0 until 30) {
            history.add(AiMessage("user", "Question $i " + "x".repeat(1200)))
            history.add(AiMessage("assistant", "Answer $i " + "y".repeat(1200)))
        }
        history.add(AiMessage("user", "Final question?"))
        val built = SolarBrain.buildMessages(history)
        assertEquals("system", built[0].role)
        assertEquals("Final question?", built.last().content)
        val total = built.sumOf { it.content.length }
        assertTrue("total=$total", total <= SolarBrain.TOTAL_LIMIT + SolarPrompts.buildSystemPrompt(null, "Final question?").length + 500)
        assertTrue(built.size < history.size)
    }

    @Test
    fun plainForSpeechStripsMarkdown() {
        val out = SolarBrain.plainForSpeech("**Hello** there! See [the docs](https://example.com) and `code`.")
        assertFalse(out.contains("**"))
        assertFalse(out.contains("`"))
        assertTrue(out.contains("the docs"))
    }

    // ---------- JSON store ----------

    @Test
    fun storeRoundTripsConversations() {
        val now = 1798570000000L
        val conv = Conversation(
            id = "c1", title = "Hello", createdAt = now, updatedAt = now,
            messages = listOf(
                ChatMessage("m1", "user", "Hello", ts = now),
                ChatMessage("m2", "assistant", "Hi! How can I help?", reasoning = "greeting", thinkMs = 1234, ts = now + 10)
            )
        )
        val encoded = SolarStore.encodeConversations(listOf(conv))
        val decoded = SolarStore.decodeConversations(encoded)
        assertEquals(1, decoded.size)
        assertEquals(conv, decoded[0])
        assertEquals(2, decoded[0].messages.size)
        assertEquals("greeting", decoded[0].messages[1].reasoning)
        assertEquals(1234L, decoded[0].messages[1].thinkMs)
        // corrupt JSON never crashes
        assertTrue(SolarStore.decodeConversations("{not json").isEmpty())
        assertTrue(SolarStore.decodeConversations(null).isEmpty())
        // empty conversations are dropped
        val empty = Conversation("c2", "Empty", now, now, emptyList())
        assertTrue(SolarStore.decodeConversations(SolarStore.encodeConversations(listOf(empty))).isEmpty())
    }

    @Test
    fun storeSortsAndDeletesConversations() {
        val a = Conversation("a", "A", 1, 100, listOf(ChatMessage("1", "user", "a", ts = 1)))
        val b = Conversation("b", "B", 2, 200, listOf(ChatMessage("2", "user", "b", ts = 2)))
        val c = Conversation("c", "C", 3, 300, listOf(ChatMessage("3", "user", "c", ts = 3)))
        val sorted = SolarStore.sortConversations(listOf(a, b, c))
        assertEquals(listOf("c", "b", "a"), sorted.map { it.id })
        assertEquals(listOf("c", "a"), SolarStore.deleteConversation(sorted, "b").map { it.id })
    }

    @Test
    fun storeTasksOperations() {
        val (list1, t1) = SolarStore.addTask(emptyList(), "  Call  the dentist ", 1000L)
        assertEquals("Call the dentist", t1?.text)
        assertEquals(1, list1.size)
        val (list2, t2) = SolarStore.addTask(list1, "Buy milk", 2000L)
        assertEquals(2, list2.size)
        val toggled = SolarStore.toggleTask(list2, t1!!.id)
        assertTrue(toggled.first { it.id == t1.id }.done)
        assertFalse(toggled.first { it.id == t2!!.id }.done)
        val cleared = SolarStore.clearCompleted(toggled)
        assertEquals(1, cleared.size)
        assertEquals(t2!!.id, cleared[0].id)
        // JSON round trip
        val decoded = SolarStore.decodeTasks(SolarStore.encodeTasks(list2))
        assertEquals(list2, decoded)
        assertTrue(SolarStore.decodeTasks("broken").isEmpty())
        // empty task ignored
        val (same, none) = SolarStore.addTask(list2, "   ", 3000L)
        assertNull(none)
        assertEquals(2, same.size)
    }

    @Test
    fun voiceTaskCleaningAndTitles() {
        assertEquals("Call mom", SolarStore.cleanVoiceTask("Add a task to call mom."))
        assertEquals("Buy milk", SolarStore.cleanVoiceTask("remind me to buy milk"))
        assertEquals("Pay rent", SolarStore.cleanVoiceTask("Task: pay rent"))
        assertEquals("Take out the trash", SolarStore.cleanVoiceTask("don't forget to take out the trash!"))
        assertEquals("Call the bank", SolarStore.cleanVoiceTask("call the bank"))
        assertEquals("Hello", SolarStore.titleFor("  hello   world  ").take(5))
        val longTitle = SolarStore.titleFor("a".repeat(60))
        assertTrue(longTitle.endsWith("\u2026"))
        assertTrue(longTitle.length <= 35)
    }

    @Test
    fun storeSettingsRoundTrip() {
        val s = WearSettings(haptics = false, autoRead = true, city = "Tehran", lat = 35.6892, lon = 51.3890)
        val decoded = SolarStore.decodeSettings(SolarStore.encodeSettings(s))
        assertEquals(s, decoded)
        assertEquals(WearSettings(), SolarStore.decodeSettings("garbage"))
        assertEquals(WearSettings(), SolarStore.decodeSettings(null))
    }

    // ---------- Weather ----------

    private val forecastJson = """
        {"latitude":40.71,"longitude":-74.0,"timezone":"America/New_York",
         "current":{"time":"2026-12-29T13:45","temperature_2m":6.0,"relative_humidity_2m":62,"apparent_temperature":1.6,"is_day":1,"weather_code":2,"wind_speed_10m":14.5},
         "hourly":{"time":["2026-12-29T12:00","2026-12-29T13:00","2026-12-29T14:00","2026-12-29T15:00","2026-12-29T16:00","2026-12-29T17:00","2026-12-29T18:00","2026-12-29T19:00"],
                   "temperature_2m":[5.1,5.8,6.4,7.0,7.2,6.9,6.1,5.5],
                   "weather_code":[2,2,3,3,61,61,2,0]},
         "daily":{"time":["2026-12-29","2026-12-30"],"temperature_2m_max":[8.3,7.1],"temperature_2m_min":[2.2,1.0],"weather_code":[3,61]}}
    """.trimIndent()

    @Test
    fun weatherForecastParsing() {
        val snap = SolarWeather.parseForecast(forecastJson, "New York")
        assertNotNull(snap)
        snap!!
        assertEquals("New York", snap.place)
        assertEquals(6.0f, snap.tempC, 0.001f)
        assertEquals(1.6f, snap.feelsC, 0.001f)
        assertEquals(62, snap.humidity)
        assertEquals(2, snap.code)
        assertTrue(snap.isDay)
        assertEquals(8.3f, snap.hiC, 0.01f)
        assertEquals(2.2f, snap.loC, 0.01f)
        // 6-hour strip starts at the current hour ("13:00")
        assertEquals(6, snap.hours.size)
        assertEquals("2026-12-29T13:00", snap.hours[0].time)
        assertEquals("2026-12-29T18:00", snap.hours[5].time)
        assertEquals(14.5f, snap.windKmh, 0.01f)
        assertEquals("3 PM", SolarWeather.hourLabel("2026-12-29T15:00"))
        assertEquals("12 AM", SolarWeather.hourLabel("2026-12-29T00:00"))
        assertEquals("12 PM", SolarWeather.hourLabel("2026-12-29T12:00"))
        assertEquals("Partly cloudy", SolarWeather.weatherLabel(2, true))
        assertEquals("Rain", SolarWeather.weatherLabel(61, true))
        assertEquals("Clear night", SolarWeather.weatherLabel(0, false))
        assertEquals("Thunderstorm", SolarWeather.weatherLabel(95, true))
        assertNull(SolarWeather.parseForecast("{}"))
        assertNull(SolarWeather.parseForecast("not json"))
    }

    @Test
    fun weatherAirQualityAndUnits() {
        val air = SolarWeather.parseAir("""{"current":{"us_aqi":34.4,"pm2_5":7.1}}""")
        assertNotNull(air)
        assertEquals(34, air!!.first)
        assertEquals("Good", air.second)
        assertNull(SolarWeather.parseAir("""{"current":{}}"""))
        assertEquals("Moderate", SolarWeather.aqiCategory(75))
        assertEquals("Sensitive groups", SolarWeather.aqiCategory(130))
        assertEquals("Unhealthy", SolarWeather.aqiCategory(180))
        assertEquals("Very unhealthy", SolarWeather.aqiCategory(250))
        assertEquals("Hazardous", SolarWeather.aqiCategory(350))
        assertEquals("32°", SolarFormat.fmtTempF(0f))
        assertEquals("43°", SolarFormat.fmtTempF(6.0f))
        assertEquals("6°", SolarFormat.fmtTempC(6.0f))
        assertEquals(9, SolarFormat.toMph(14.5f))
        val geo = SolarWeather.parseGeo("""{"results":[{"name":"Tehran","admin1":"Tehran","country":"Iran","latitude":35.6892,"longitude":51.3890}]}""")
        assertEquals("Tehran", geo?.name)
        assertNull(SolarWeather.parseGeo("""{"results":[]}"""))
        assertTrue(SolarWeather.forecastUrl(40.7128, -74.006).contains("latitude=40.7128"))
    }

    // ---------- Markets ----------

    @Test
    fun yahooChartParsing() {
        val json = """{"chart":{"result":[{"meta":{"currency":"USD","symbol":"AAPL","regularMarketPrice":273.42,"chartPreviousClose":271.55,"previousClose":271.55},"indicators":{"quote":[{"close":[271.8,272.5,null,273.42]}]}}],"error":null}}"""
        val q = SolarMarkets.parseYahooChart(json)
        assertNotNull(q)
        q!!
        assertEquals(273.42, q.price, 0.0001)
        assertEquals(271.55, q.prev, 0.0001)
        assertEquals(3, q.spark.size)
        assertEquals(0.6886, q.changePct!!, 0.01)
        assertNull(SolarMarkets.parseYahooChart("""{"chart":{"result":null,"error":{"code":"Not Found"}}}"""))
        assertNull(SolarMarkets.parseYahooChart("nope"))
        // proxy-prefixed text still parses
        val wrapped = "prefix text " + json
        assertNotNull(SolarMarkets.parseYahooChart(wrapped))
    }

    @Test
    fun frankfurterSeriesAndFormatting() {
        val json = """{"amount":1.0,"base":"USD","rates":{"2026-12-26":{"EUR":0.93850,"GBP":0.78310,"JPY":162.10},"2026-12-29":{"EUR":0.93791,"GBP":0.78236,"JPY":162.79}}}"""
        val fx = SolarMarkets.parseFrankfurterSeries(json)
        assertEquals(3, fx.size)
        val eur = fx.first { it.symbol == "EUR/USD" }
        assertEquals(1.0 / 0.93791, eur.price, 0.0001)
        assertEquals(1.0 / 0.93850, eur.prev, 0.0001)
        assertTrue(eur.isFx)
        val jpy = fx.first { it.symbol == "USD/JPY" }
        assertEquals(162.79, jpy.price, 0.001)
        assertEquals(162.10, jpy.prev, 0.001)
        assertTrue((jpy.changePct ?: 0.0) > 0.0)
        assertTrue((eur.changePct ?: 0.0) > 0.0)

        val latest = SolarMarkets.parseFrankfurterLatest("""{"base":"USD","rates":{"EUR":0.94,"GBP":0.78,"JPY":162.8}}""")
        assertEquals(3, latest.size)
        assertTrue(SolarMarkets.parseFrankfurterSeries("{}").isEmpty())

        assertEquals("273.42", SolarMarkets.priceText(273.42, false))
        assertEquals("1.0662", SolarMarkets.priceText(1.0662, true))
        assertEquals("162.79", SolarMarkets.priceText(162.79, true))
        assertEquals("\u2014", SolarMarkets.priceText(0.0, false))
        assertEquals("\u25B2 +0.69%", SolarMarkets.pctText(0.6886))
        assertEquals("\u25BC -0.06%", SolarMarkets.pctText(-0.0629))
        assertEquals("\u2014", SolarMarkets.pctText(null))
    }

    // ---------- News ----------

    @Test
    fun rssParsingAndRelativeTime() {
        val rss = """<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel><title>BBC News</title>
            <item><title><![CDATA[Markets rally as &amp; traders cheer]]></title>
              <description><![CDATA[<p>Stocks rose <b>sharply</b> on Tuesday.</p>]]></description>
              <link>https://www.bbc.co.uk/news/articles/abc123</link>
              <pubDate>Mon, 29 Dec 2026 20:15:33 GMT</pubDate></item>
            <item><title>Second &amp; story</title><description>Plain summary</description>
              <link>https://www.bbc.co.uk/news/articles/def456</link>
              <pubDate>Mon, 29 Dec 2026 18:00:00 GMT</pubDate></item>
            </channel></rss>"""
        val now = SolarNews.parseDate("Mon, 29 Dec 2026 20:15:33 GMT")
        val list = SolarNews.parseRss(rss, "BBC News", now)
        assertEquals(2, list.size)
        assertEquals("Markets rally as & traders cheer", list[0].title)
        assertEquals("Stocks rose sharply on Tuesday.", list[0].snippet)
        assertEquals("https://www.bbc.co.uk/news/articles/abc123", list[0].link)
        assertEquals("Second & story", list[1].title)
        assertEquals("BBC News", list[0].publisher)
        assertTrue(SolarNews.parseRss("", "x").isEmpty())

        assertEquals("just now", SolarFormat.relativeTime(now - 30_000, now))
        assertEquals("5m ago", SolarFormat.relativeTime(now - 5 * 60_000, now))
        assertEquals("2h ago", SolarFormat.relativeTime(now - 2 * 3_600_000, now))
        assertEquals("3d ago", SolarFormat.relativeTime(now - 3 * 86_400_000L, now))
    }

    // ---------- Search grounding ----------

    @Test
    fun searchGroundingHeuristicsAndParsers() {
        assertTrue(SolarSearch.needsGrounding("What is the latest news on AI?"))
        assertTrue(SolarSearch.needsGrounding("Who is the CEO of Nvidia?"))
        assertTrue(SolarSearch.needsGrounding("Bitcoin price today"))
        assertFalse(SolarSearch.needsGrounding("hello"))
        assertFalse(SolarSearch.needsGrounding("Thanks!"))
        assertFalse(SolarSearch.needsGrounding("Tell me a joke"))
        assertEquals("Who is the CEO of Nvidia", SolarSearch.cleanQuery("  Who is the CEO of Nvidia?? "))
        assertEquals("Bitcoin", SolarSearch.parseWikiSearch("""{"query":{"search":[{"title":"Bitcoin"}]}}"""))
        assertEquals("Bitcoin is a cryptocurrency.", SolarSearch.parseWikiSummary("""{"type":"standard","extract":"Bitcoin is a cryptocurrency."}"""))
        assertNull(SolarSearch.parseWikiSummary("""{"type":"disambiguation","extract":"x"}"""))
        assertEquals("Bitcoin is decentralized.", SolarSearch.parseDdgAbstract("""{"AbstractText":"Bitcoin is decentralized."}"""))
        assertEquals("Fallback text", SolarSearch.parseDdgAbstract("""{"AbstractText":"","RelatedTopics":[{"Text":"Fallback text"}]}"""))
        assertNull(SolarSearch.parseDdgAbstract("""{"AbstractText":""}"""))
    }

    // ---------- Formatting ----------

    @Test
    fun greetingAndThoughtFormatting() {
        assertEquals("Good morning", SolarFormat.greetingForHour(8))
        assertEquals("Good afternoon", SolarFormat.greetingForHour(14))
        assertEquals("Good evening", SolarFormat.greetingForHour(20))
        assertEquals("Up late?", SolarFormat.greetingForHour(2))
        assertEquals("1.2s", SolarFormat.thoughtSeconds(1234))
        assertEquals("0.1s", SolarFormat.thoughtSeconds(0))
        assertFalse(SolarFormat.timeShort(1798570000000L).isEmpty())
    }

    // ---------- Zero data-source labels / zero forbidden-host traces in the UI ----------

    @Test
    fun stringsXmlHasNoDataSourceLabelsAndNoForbiddenHost() {
        val strings = File("src/main/res/values/strings.xml").readText()
        val banned = listOf("open-meteo", "openmeteo", "yahoo", "frankfurter", "coingecko", "coin gecko", "nws", "via ", "source:", forbiddenHost, "upstage", "openrouter", "groq", "ovhcloud")
        for (b in banned) {
            assertFalse("strings.xml must not contain '$b'", strings.lowercase().contains(b))
        }
        assertTrue(strings.contains("Live \u00B7 updated"))
        assertTrue(strings.contains("Solar for Wear OS 1.0.0 \u00B7 Ranfeld R&amp;D Group"))
        // zero language pickers: no language selection strings
        assertFalse(strings.lowercase().contains("language picker"))
        assertFalse(strings.contains("Language"))
    }

    @Test
    fun uiScreensHaveNoDataSourceLabels() {
        val uiFiles = listOf("WeatherScreen.kt", "MarketsScreen.kt", "HomeScreen.kt", "ChatScreen.kt")
        val banned = listOf("Open-Meteo", "open-meteo", "Yahoo", "Frankfurter", "CoinGecko", "NWS", forbiddenHost, "Upstage", "OpenRouter", "Groq", "OVH")
        for (f in uiFiles) {
            val src = File("src/main/java/app/solar/wear/$f").readText()
            for (b in banned) {
                assertFalse("$f must not contain '$b'", src.contains(b, ignoreCase = true))
            }
        }
        // Weather and Markets cards only show the neutral "Live · updated …" line (from strings.xml).
        val weather = File("src/main/java/app/solar/wear/WeatherScreen.kt").readText()
        assertTrue(weather.contains("R.string.live_updated"))
        assertTrue(weather.contains("R.string.weather_aqi"))
    }

    @Test
    fun wholeSourceTreeHasZeroForbiddenHost() {
        val roots = listOf(File("src/main"), File("src/test/java"))
        var hits = 0
        for (root in roots) {
            root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }.forEach { f ->
                val text = f.readText()
                // the unit tests themselves assert zero occurrences; skip only those assertion literals
                if (f.name == "SolarWearUnitTest.kt") return@forEach
                if (text.contains(forbiddenHost, ignoreCase = true)) {
                    hits++
                    println("FORBIDDEN HOST HIT: ${f.path}")
                }
            }
        }
        assertEquals(0, hits)
    }
}
