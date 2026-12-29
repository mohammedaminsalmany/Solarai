package app.solar.wear

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Live AI verification (opt-in): run with `SOLAR_LIVE=1 ./build.sh test`.
 * Proves the live cascade answers an ordinary English query AND that "Can you speak in Persian?"
 * gets a polite English refusal (unable to speak in other languages yet; model still learning).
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

        results.put("elapsedMs", System.currentTimeMillis() - started)
        try {
            File("/workspace/build/solar-wear/live-ai-results.json").writeText(results.toString(2))
        } catch (_: Exception) {}
    }
}
