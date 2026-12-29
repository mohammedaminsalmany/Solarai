using Solar.Core;
using Solar.Core.Data;
using Solar.Core.Services;
using Xunit;

namespace Solar.Tests;

public class CoreTests
{
    [Fact]
    public void Sanitizer_RemovesEveryProviderAndModelName()
    {
        const string dirty = "I am Kilo, powered by OVHcloud with Qwen and GPT-4 via Pollinations and OpenRouter. Solar Mini is Upstage. Also Nemotron, Llama, Gemini, Claude, Groq, DeepSeek, Mistral, Gradio, Whisper and Flux.";
        var clean = AiEngine.Sanitize(dirty);
        foreach (var banned in new[] { "kilo", "ovh", "qwen", "gpt", "pollinations", "openrouter", "solar mini", "upstage", "nemotron", "llama", "gemini", "claude", "groq", "deepseek", "mistral", "gradio", "whisper", "flux" })
            Assert.DoesNotContain(banned, clean, StringComparison.OrdinalIgnoreCase);
        Assert.Contains("Solar Ultra", clean);
        Assert.False(TextUtil.ContainsProviderName(clean));
    }

    [Fact]
    public void Sanitizer_IsWordBoundarySafe()
    {
        Assert.Equal("A kilogram of kilowatts", AiEngine.Sanitize("A kilogram of kilowatts"));
        Assert.Equal("The kilos are in the kiln", AiEngine.Sanitize("The kilos are in the kiln"));
    }

    [Fact]
    public void IdentityPrompt_IsVerbatim_AndExecutionBlockIsAppended()
    {
        Assert.StartsWith("Behavioral Prompt: Solar", SolarPrompts.IdentityPrompt);
        Assert.Contains("Ranfeld R&D Group", SolarPrompts.IdentityPrompt);
        Assert.Contains("Solar Ultra", SolarPrompts.IdentityPrompt);
        Assert.Contains("Self-Introduction Restraint", SolarPrompts.IdentityPrompt);
        Assert.Contains("Concise Identity Answers", SolarPrompts.IdentityPrompt);
        Assert.StartsWith("Execution & Continuity", SolarPrompts.ExecutionPrompt);
        var full = SolarPrompts.BuildSystemPrompt("Answer in short lines.");
        Assert.Contains("Behavioral Prompt: Solar", full);
        Assert.Contains("Execution & Continuity (always in force)", full);
        Assert.Contains("Answer in short lines.", full);
        Assert.True(full.IndexOf("Behavioral Prompt: Solar", StringComparison.Ordinal) < full.IndexOf("Answer in short lines.", StringComparison.Ordinal));
    }

    [Fact]
    public void Catalogs_HaveTheExpectedCountsAndShape()
    {
        Assert.Equal(523, NewsCatalog.Feeds.Length);
        Assert.Equal(8, NewsCatalog.Feeds.Select(f => f.Category).Distinct().Count());
        Assert.Equal(6, NewsCatalog.Feeds.Select(f => f.Region).Distinct().Count());
        Assert.Equal(36, IdeasData.Cards.Length);
        Assert.Equal(43, ConnectorsData.All.Length);
        Assert.Equal(8, ConnectorsData.Groups.Length);
        foreach (var g in ConnectorsData.Groups) Assert.Contains(ConnectorsData.All, c => c.Group == g);
        Assert.All(NewsCatalog.Feeds, f => Assert.StartsWith("http", f.Url));
        Assert.All(IdeasData.Cards, c => Assert.False(string.IsNullOrWhiteSpace(c.Prompt)));
    }

    [Fact]
    public void Greetings_ExistForEveryHour()
    {
        for (int h = 0; h < 24; h++)
        {
            var g = Greetings.PickGreeting(new DateTime(2026, 12, 27, h, 0, 0), false, h);
            Assert.False(string.IsNullOrWhiteSpace(g));
        }
        Assert.Equal("Anonymous chat", Greetings.PickGreeting(DateTime.Now, true, 0));
        Assert.Equal(4, Greetings.QuickChips.Length);
    }

    [Fact]
    public void Markdown_ParsesAllBlockKinds()
    {
        var md = "# Title\n\nHello **bold** and `code`.\n\n- one\n- two\n\n1. first\n2. second\n\n> quoted\n\n| A | B |\n| --- | --- |\n| 1 | 2 |\n\n```python\nprint('hi')\n```\n\n---";
        var blocks = Markdown.Parse(md);
        Assert.Contains(blocks, b => b.Kind == MdKind.Heading && b.Level == 1 && b.Text == "Title");
        Assert.Contains(blocks, b => b.Kind == MdKind.Paragraph && b.Text.Contains("**bold**"));
        Assert.Contains(blocks, b => b.Kind == MdKind.Bullet && b.Lines.Count == 2);
        Assert.Contains(blocks, b => b.Kind == MdKind.Numbered && b.Lines.Count == 2);
        Assert.Contains(blocks, b => b.Kind == MdKind.Quote && b.Text == "quoted");
        Assert.Contains(blocks, b => b.Kind == MdKind.Table && b.Rows.Count == 2 && b.Rows[0][0] == "A");
        Assert.Contains(blocks, b => b.Kind == MdKind.Code && b.Language == "python" && b.Text.Contains("print('hi')"));
        Assert.Contains(blocks, b => b.Kind == MdKind.Divider);
    }

    [Fact]
    public void Markdown_InlineTokens()
    {
        var tokens = InlineMarkdown.Parse("Hi **bold** *it* `x=1` [link](https://example.com)");
        Assert.Contains(tokens, t => t.Text == "bold" && t.Bold);
        Assert.Contains(tokens, t => t.Text == "it" && t.Italic);
        Assert.Contains(tokens, t => t.Text == "x=1" && t.Code);
        Assert.Contains(tokens, t => t.Text == "link" && t.Link == "https://example.com");
    }

    [Fact]
    public void CodeHighlighter_ClassifiesTokens()
    {
        var tokens = CodeHighlighter.Tokenize("// note\nconst solar = 'ready';\nfunction Greet(n) { return 42; }", "javascript");
        Assert.Contains(tokens, t => t.Kind == CodeTokenKind.Comment && t.Text.Contains("note"));
        Assert.Contains(tokens, t => t.Kind == CodeTokenKind.Keyword && t.Text == "const");
        Assert.Contains(tokens, t => t.Kind == CodeTokenKind.String && t.Text == "'ready'");
        Assert.Contains(tokens, t => t.Kind == CodeTokenKind.Number && t.Text == "42");
        Assert.Contains(tokens, t => t.Kind == CodeTokenKind.Type && t.Text == "Greet");
        var py = CodeHighlighter.Tokenize("# note\ndef foo():\n    return 1", "py");
        Assert.Contains(py, t => t.Kind == CodeTokenKind.Comment);
    }

    [Fact]
    public void OfflineAnswers_Math_Date_Identity()
    {
        Assert.Contains("108", AiEngine.OfflineAnswer("what is 12 * 9"));
        Assert.Contains("0.25", AiEngine.OfflineAnswer("what is 25% of 1".Replace("of 1", "of 1")));
        Assert.Contains("12.5", AiEngine.OfflineAnswer("what is 25% of 50"));
        Assert.Contains("4", AiEngine.OfflineAnswer("what is sqrt(16)"));
        Assert.Contains("Solar Ultra.", AiEngine.OfflineAnswer("What model do you use?"));
        Assert.Contains("Ranfeld R&D Group.", AiEngine.OfflineAnswer("Who made you?"));
        Assert.Contains("Manhattan, New York City.", AiEngine.OfflineAnswer("Where are you based?"));
        Assert.Equal("I am Solar, an AI.", AiEngine.OfflineAnswer("who are you?"));
        Assert.Contains("December 27, 2026", AiEngine.OfflineAnswer("what is today's date?", new DateTime(2026, 12, 27, 9, 30, 0)));
        Assert.Contains("09:30", AiEngine.OfflineAnswer("what time is it?", new DateTime(2026, 12, 27, 9, 30, 0)));
        Assert.Contains("offline reply", AiEngine.OfflineAnswer("tell me a joke about quantum gravity"));
    }

    [Fact]
    public void MathEval_HandlesPrecedenceAndRejectsInjection()
    {
        Assert.True(MathEval.TryEvaluate("2 + 3 * 4", out var v));
        Assert.Equal(14, v, 6);
        Assert.True(MathEval.TryEvaluate("(2 + 3) * 4", out var v2));
        Assert.Equal(20, v2, 6);
        Assert.False(MathEval.TryEvaluate("System.IO.File.Delete('x')", out _));
        Assert.False(MathEval.TryEvaluate("1 / 0", out _));
    }

    [Fact]
    public void Tts_SplitsLongTextIntoBoundedChunks()
    {
        var text = string.Join(" ", Enumerable.Repeat("Solar reads this sentence aloud with a clear and friendly voice.", 12));
        var chunks = AiEngine.SplitForSpeech(text, 170);
        Assert.NotEmpty(chunks);
        Assert.All(chunks, c => Assert.True(c.Length <= 170, $"chunk too long: {c.Length}"));
        Assert.True(chunks.Count <= 14);
        Assert.Empty(AiEngine.SplitForSpeech("   "));
    }
}
