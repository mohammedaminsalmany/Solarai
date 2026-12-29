package app.solar.xr

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Live AI verification (opt-in): run with `SOLAR_LIVE=1 ./build.sh :app:testDebugUnitTest --tests "app.solar.xr.SolarAiLiveTest"`.
 * Proves the live cascade answers an ordinary English query, that "Can you speak in Persian?" gets a
 * polite English refusal (unable to speak in other languages yet; model still learning), and that a
 * Persian-script question asking to answer in Persian gets the same English refusal plus an English answer.
 */
class SolarAiLiveTest {

    @Test
    fun liveEnglishQueryAndPersianRefusal() = runBlocking {
        assumeTrue("Set SOLAR_LIVE=1 to run live AI checks", System.getenv("SOLAR_LIVE") == "1")
        val engine = SolarAiEngine()
        val results = JSONObject()
        val started = System.currentTimeMillis()

        val english = engine.chat(
            listOf(AiMessage("user", "What is the capital of France? Answer in one short sentence.")),
            SolarAiEngine.ChatOpts(maxTokens = 700, budgetMs = 42000L)
        )
        println("ENGLISH route=${english.route} ok=${english.ok} thinkMs=${english.thinkMs} text=${english.text}")
        results.put(
            "english",
            JSONObject().put("ok", english.ok).put("route", english.route).put("thinkMs", english.thinkMs)
                .put("text", english.text).put("reasoning", english.reasoning)
        )
        assertTrue("English live reply failed (route=${english.route})", english.ok && english.text.isNotBlank())
        assertTrue("Expected Paris in reply: ${english.text}", english.text.contains("Paris", ignoreCase = true))
        assertFalse(SolarLanguage.hasForeignScript(english.text))

        val persian = engine.chat(
            listOf(AiMessage("user", "Can you speak in Persian?")),
            SolarAiEngine.ChatOpts(maxTokens = 900, budgetMs = 42000L)
        )
        println("PERSIAN route=${persian.route} ok=${persian.ok} thinkMs=${persian.thinkMs} text=${persian.text}")
        results.put(
            "persian_refusal",
            JSONObject().put("ok", persian.ok).put("route", persian.route).put("thinkMs", persian.thinkMs).put("text", persian.text)
        )
        assertTrue("Persian refusal live reply failed (route=${persian.route})", persian.ok && persian.text.isNotBlank())
        assertFalse("Reply must be English only: ${persian.text}", SolarLanguage.hasForeignScript(persian.text))
        val lower = persian.text.lowercase()
        assertTrue(
            "Must politely explain it cannot speak other languages yet: ${persian.text}",
            lower.contains("unable") || lower.contains("can't") || lower.contains("cannot") || lower.contains("not able")
        )
        assertTrue(
            "Must mention other languages / still learning: ${persian.text}",
            lower.contains("other language") || lower.contains("still learning") || lower.contains("learning")
        )
        val banned = listOf("upstage", "kilo", "openrouter", "ovh", "nemotron", "gemini", "claude", "gpt", "llama", "deepseek", "mistral")
        for (b in banned) assertFalse("Provider name leaked: $b", lower.contains(b))

        val persianQuestion = engine.chat(
            listOf(AiMessage("user", "\u0628\u0647 \u0641\u0627\u0631\u0633\u06CC \u062C\u0648\u0627\u0628 \u0628\u062F\u0647. \u067E\u0627\u06CC\u062A\u062E\u062A \u0641\u0631\u0627\u0646\u0633\u0647 \u06A9\u062C\u0627\u0633\u062A\u061F")),
            SolarAiEngine.ChatOpts(maxTokens = 900, budgetMs = 42000L)
        )
        println("PERSIAN_SCRIPT route=${persianQuestion.route} ok=${persianQuestion.ok} thinkMs=${persianQuestion.thinkMs} text=${persianQuestion.text}")
        results.put(
            "persian_script_question",
            JSONObject().put("ok", persianQuestion.ok).put("route", persianQuestion.route).put("thinkMs", persianQuestion.thinkMs).put("text", persianQuestion.text)
        )
        assertTrue("Persian-script question live reply failed (route=${persianQuestion.route})", persianQuestion.ok && persianQuestion.text.isNotBlank())
        assertFalse("Reply must be English only: ${persianQuestion.text}", SolarLanguage.hasForeignScript(persianQuestion.text))
        assertTrue("Underlying question must still be answered in English: ${persianQuestion.text}", persianQuestion.text.contains("Paris", ignoreCase = true))

        results.put("elapsedMs", System.currentTimeMillis() - started)
        try {
            File("/workspace/build/solar-xr/live-ai-results.json").writeText(results.toString(2))
        } catch (_: Exception) {}
    }
}
