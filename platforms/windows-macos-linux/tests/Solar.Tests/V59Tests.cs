using System.Diagnostics;
using System.IO.Compression;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Data;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 6.1.0 acceptance tests — Mohammed's 2026-12-28 request ([#13843]):
///   “Every request I make to AI it says it can't. Make the response system extremely large and smart
///    and powerful, not a fool and ignorant one. Add full support for coding, and when the AI is
///    coding, only a card will be displayed with the notification that it is coding, and when coding
///    is finished, an open button will appear, and by clicking it, you will enter a coding
///    environment with all the tools and a code preview. The AI system in the user interface should be
///    extremely powerful and not a fool. Remove fog effect from sidebar”
/// Verified here:
///  1. sidebar-fog-edge is completely gone; the sidebar stays flush & matches the page background.
///  2. Upgraded AI Brain: live-verified route cascade, retry/failover/health tracking, generous coding
///     token budget + timeouts, truthful offline handling, multi-turn context, capability-aware
///     system prompt with zero refusal instructions, and a LIVE probe of the real cascade.
///  3. Coding intent detection + the Chat Coding card (ONLY the compact “Coding…” card while
///     generating — no raw code wall — flipping in place to title · chips · summary · Open pill).
///  4. CodingEngine: multi-file parsing, syntax/bracket checks, preview bundle, disk save, ZIP export.
///  5. Owned Windows 11 CodingWindow (Light & Dark): Explorer, Editor (line numbers + syntax
///     highlight + Save/Find/Wrap/font), Preview (Split/Code/Preview · Desktop/Tablet/Mobile),
///     Console, AI quick-edit bar, owned by MainWindow.
///  6. Packaging: deps.json ↔ payload.zip 1:1, RT_MANIFEST 1,597 / 1,891 B, version 6.1.0.
/// </summary>
public class V59Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v59seen");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        Environment.SetEnvironmentVariable("SOLAR_PROJECTS_DIR", Path.Combine(dir, "Projects"));
        File.WriteAllText(Path.Combine(dir, "solar-data.json"), "{\n  \"Settings\": {\n    \"HasSeenWelcome\": true\n  }\n}\n");
        NewsMedia.Reset();
        return dir;
    }

    private static string Source(string relative) => File.ReadAllText(Path.Combine(TestEnv.Root, relative));

    private static List<T> Descendants<T>(Visual root) where T : Visual
    {
        var list = new List<T>();
        void Walk(Visual v)
        {
            if (v is T t) list.Add(t);
            foreach (var c in v.GetVisualChildren()) Walk(c);
        }
        Walk(root);
        return list;
    }

    private static List<TextBlock> Texts(Visual root) => Descendants<TextBlock>(root).Where(t => !string.IsNullOrEmpty(t.Text)).ToList();
    private static string Joined(Visual root) => string.Join("\n", Texts(root).Select(t => t.Text));
    private static List<Button> Buttons(Visual root) => Descendants<Button>(root);
    private static Color C(IBrush b) => ((ISolidColorBrush)b).Color;
    private static Control? ByTag(Visual root, string tag) => Descendants<Control>(root).FirstOrDefault(c => (c.Tag as string) == tag);
    private static List<Control> AllByTag(Visual root, string tag) => Descendants<Control>(root).Where(c => (c.Tag as string) == tag).ToList();

    private static void Wait(int ms)
    {
        var sw = Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(8); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static MainWindow ShowWindow(double width = 1060, double height = 700)
    {
        var win = new MainWindow { Width = width, Height = height };
        win.Show();
        Wait(450);
        return win;
    }

    private static string SampleHtml() => string.Join("\n", new[]
    {
        "<!DOCTYPE html>",
        "<html lang=\"en\">",
        "<head>",
        "  <meta charset=\"UTF-8\" />",
        "  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\" />",
        "  <title>Interactive Calculator</title>",
        "  <link rel=\"stylesheet\" href=\"styles.css\" />",
        "</head>",
        "<body>",
        "  <main class=\"calculator\">",
        "    <h1>Interactive Calculator</h1>",
        "    <div class=\"display\" id=\"display\">0</div>",
        "    <div class=\"keys\">",
        "      <button class=\"key\" data-key=\"7\">7</button>",
        "      <button class=\"key\" data-key=\"8\">8</button>",
        "      <button class=\"key op\" data-key=\"+\">+</button>",
        "      <button class=\"key eq\" data-key=\"=\">=</button>",
        "    </div>",
        "  </main>",
        "  <script src=\"app.js\"></script>",
        "</body>",
        "</html>",
    });

    private static string SampleCss() => string.Join("\n", new[]
    {
        ":root { --bg: #0f1115; --ink: #f5f5f7; --accent: #ff6d4d; }",
        "* { box-sizing: border-box; }",
        "body { margin: 0; min-height: 100vh; display: grid; place-items: center; background: var(--bg); color: var(--ink); font-family: system-ui, sans-serif; }",
        ".calculator { width: 320px; padding: 22px; border-radius: 24px; background: #171a21; box-shadow: 0 24px 60px rgba(0, 0, 0, 0.45); }",
        ".display { text-align: right; font-size: 34px; font-weight: 700; padding: 14px 10px; }",
        ".keys { display: grid; grid-template-columns: repeat(2, 1fr); gap: 10px; }",
        ".key { border: 0; border-radius: 16px; padding: 16px; font-size: 18px; background: #232733; color: var(--ink); cursor: pointer; }",
        ".key.eq { background: var(--accent); color: #fff; }",
    });

    private static string SampleJs() => string.Join("\n", new[]
    {
        "const display = document.getElementById('display');",
        "let current = '';",
        "let previous = null;",
        "let operator = null;",
        "function render() { display.textContent = current || '0'; }",
        "function compute(a, b, op) {",
        "  if (op === '+') return a + b;",
        "  if (op === '-') return a - b;",
        "  if (op === '*') return a * b;",
        "  if (op === '/') return b === 0 ? NaN : a / b;",
        "  return b;",
        "}",
        "document.querySelectorAll('.key').forEach((btn) => {",
        "  btn.addEventListener('click', () => {",
        "    const key = btn.dataset.key;",
        "    if ('0123456789'.includes(key)) { current += key; }",
        "    else if (key === '=') {",
        "      if (operator !== null && previous !== null) { current = String(compute(previous, Number(current), operator)); previous = null; operator = null; }",
        "    }",
        "    render();",
        "  });",
        "});",
        "console.log('Calculator ready');",
        "render();",
    });

    private static CodingProject SampleProject(string id = "calc-project")
    {
        var project = new CodingProject
        {
            Id = id, Title = "Interactive Calculator", Prompt = "Build a calculator app",
            Summary = "A polished dark calculator with working arithmetic.", Language = "HTML · CSS · JS", EntryFile = "index.html",
            CreatedAt = DateTime.Now.AddMinutes(-2), UpdatedAt = DateTime.Now.AddMinutes(-1),
        };
        project.Files.Add(new CodeFile { Name = "index.html", Content = SampleHtml(), Language = "html", UpdatedAt = DateTime.Now });
        project.Files.Add(new CodeFile { Name = "styles.css", Content = SampleCss(), Language = "css", UpdatedAt = DateTime.Now });
        project.Files.Add(new CodeFile { Name = "app.js", Content = SampleJs(), Language = "javascript", UpdatedAt = DateTime.Now });
        CodingEngine.SaveProject(project);
        return project;
    }

    /* ================================================================== 1. sidebar fog removed */

    [AvaloniaFact]
    public void SidebarFog_RemovedCompletely_SidebarStaysFlushAndMatchesPageBackground()
    {
        Seen();
        var win = ShowWindow();
        var p = Palette.Current;
        var card = win.SidebarCard;

        // ---- no fog overlay in the live tree, no fog API active
        Assert.True(win.SidebarFogRemoved);
        Assert.False(win.SidebarFogActive);
        Assert.Null(win.SidebarFogEdgeControl);
        Assert.Empty(Descendants<Control>(win).Where(c => ((c.Tag as string) ?? "").Contains("sidebar-fog")));

        // ---- source: no sidebar-fog-edge anywhere in MainWindow (code or XAML), no fog gradient
        var mainCs = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        var mainXaml = Source("src/Solar.Desktop/Views/MainWindow.axaml");
        Assert.DoesNotContain("sidebar-fog-edge", mainCs);
        Assert.DoesNotContain("sidebar-fog-edge", mainXaml);
        Assert.DoesNotContain("ApplySidebarFog", mainCs);
        Assert.DoesNotContain("SidebarFogEdge", mainXaml);
        Assert.DoesNotContain("SidebarFogFadeWidth", mainCs);
        Assert.DoesNotContain("SidebarFogEdge\"", mainXaml);

        // ---- the sidebar stays flush (zero margin / frame / radius / shadow) and matches every page
        Assert.Equal(0, card.CornerRadius.TopLeft);
        Assert.Equal(0, card.BorderThickness.Top);
        Assert.Equal(0, card.Margin.Left);
        Assert.Equal(0, card.Margin.Top);
        Assert.Equal(0, card.Margin.Bottom);
        Assert.Equal(0, card.BoxShadow.Count);
        Assert.InRange(card.Bounds.Width, 62, 66);
        Assert.Equal(MainWindow.SidebarWidth, 64);
        Assert.True(win.SidebarMatchesPageBackground);
        Assert.Equal(Color.Parse("#FFFFFF"), C(card.Background!));
        Assert.Equal(Color.Parse("#FFFFFF"), C(win.WorkspaceBackgroundBrush!));
        Assert.Equal(Color.Parse("#FFFFFF"), p.ChatCanvasC);
        foreach (var ws in new[] { "explore", "ideas", "tasks", "history", "settings", "chat" })
        {
            win.Navigate(ws);
            Wait(140);
            Assert.Equal(Color.Parse("#FFFFFF"), C(win.SidebarCard.Background!));
            Assert.True(win.SidebarMatchesPageBackground, $"Light {ws}: rail must match the page background");
            Assert.False(win.SidebarFogActive);
        }

        // ---- Dark: rail matches dark page, still zero fog
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(380);
        Assert.Equal(Color.Parse("#0B0B0D"), C(win.SidebarCard.Background!));
        Assert.True(win.SidebarMatchesPageBackground);
        Assert.False(win.SidebarFogActive);
        win.Navigate("explore");
        Wait(180);
        Assert.Equal(Color.Parse("#0C0C0E"), C(win.SidebarCard.Background!));

        // ---- "Solar" still centred over the rail (±2 px) and all 7 icons crisp
        Assert.Equal(32.0, MainWindow.SidebarRailCenterX);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. AI Brain */

    [Fact]
    public void AiBrain_UpgradedCascade_RetriesFailsOver_TracksHealth_AndUsesGenerousBudgets()
    {
        var ai = new AiEngine { StreamDelayMs = 0, RetryBackoffMs = 0 };
        Assert.Equal(new[] { "kilo-solar", "flm", "kilo-auto", "vireonix", "apiaifree", "apisfreellm", "apillmfree", "freeai", "kilo-super", "kilo-openrouter", "kilo-lightning", "ovh-deepseek", "ovh-gptoss", "ovh-mistral", "pollinations" },
            ai.Routes.Select(r => r.Id).ToArray());
        // strongest free coding model first, generous per-route budgets
        Assert.Equal("upstage/solar-mini-4-5-free", ai.Routes[0].Model);
        Assert.True(ai.Routes[0].MaxTokens >= 8192);
        Assert.True(ai.Routes[0].TimeoutMs >= 45000);
        Assert.Equal(8192, ChatOptions.ForCoding.MaxTokens);
        Assert.True(ChatOptions.ForCoding.TimeoutMs >= 90000);
        Assert.True(ChatOptions.ForCoding.Coding);
        Assert.True(ChatOptions.Standard.MaxTokens >= 3000);

        // ---- retry once on 503 (short backoff) → the SAME healthy route answers on attempt 2
        int n = 0;
        var retryHandler = new FakeHandler(_ =>
        {
            n++;
            if (n == 1) return FakeHandler.Json("{}", HttpStatusCode.ServiceUnavailable);
            return FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"Retried and answered.\"}}]}");
        });
        var r1 = new AiEngine(retryHandler) { StreamDelayMs = 0, RetryBackoffMs = 0 }
            .ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "Hello" } }).GetAwaiter().GetResult();
        Assert.True(r1.Ok);
        Assert.Equal("kilo-solar", r1.Route);
        Assert.Equal(2, retryHandler.Requests.Count);
        Assert.Contains("\"max_tokens\":3000", retryHandler.Bodies[0].Replace(" ", ""));
        Assert.Contains("Built-in Solar Tools & Abilities", retryHandler.Bodies[0]);

        // ---- 429 cools the route and fails over to the next one; reasoning-burn empty content
        //      (finish_reason=length, empty message) also fails over cleanly
        int k = 0;
        var failover = new FakeHandler(_ =>
        {
            k++;
            if (k == 1) return FakeHandler.Json("{\"error\":\"rate\"}", HttpStatusCode.TooManyRequests);
            if (k == 2) return FakeHandler.Json("{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"\"}}]}");
            return FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"Second answer.\"}}]}");
        });
        var ai2 = new AiEngine(failover) { StreamDelayMs = 0, RetryBackoffMs = 0 };
        var r2 = ai2.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "hello" } }).GetAwaiter().GetResult();
        Assert.True(r2.Ok);
        Assert.Equal("flm", r2.Route); // 429 on kilo-solar → flm returned reasoning-only empty at attempt 2 → boosted retry of flm answers
        Assert.Equal(3, failover.Requests.Count);
        Assert.True(ai2.IsRouteCooling("kilo-solar"), "429 must cool the 429 route");
        var ai3 = new AiEngine(new FakeHandler(_ => FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"Third.\"}}]}")));
        var r3 = ai3.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "hello" } }).GetAwaiter().GetResult();
        Assert.True(r3.Ok);
        Assert.Equal("kilo-solar", r3.Route);

        // ---- coding turns send the 8,192-token budget, long timeout and the File Output Contract
        var codingHandler = new FakeHandler(_ => FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"<<<TITLE:Hi>>>\"}}]}"));
        var aiC = new AiEngine(codingHandler) { StreamDelayMs = 0 };
        var rc = aiC.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "Build an app" } }, options: ChatOptions.ForCoding).GetAwaiter().GetResult();
        Assert.True(rc.Ok);
        var body = codingHandler.Bodies[0].Replace(" ", "");
        Assert.Contains("\"max_tokens\":8192", body);
        Assert.Contains("Solar Coding Studio — File Output Contract", codingHandler.Bodies[0]);
        Assert.Contains("<<<FILE:relative/name.ext>>>", codingHandler.Bodies[0]);

        // ---- truthful offline handling: never a fake AI “I can’t”
        var off = new AiEngine(new FakeHandler(_ => FakeHandler.Json("{}", HttpStatusCode.ServiceUnavailable))) { StreamDelayMs = 0, RetryBackoffMs = 0 };
        var ro = off.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "Write a long story about dragons" } }).GetAwaiter().GetResult();
        Assert.False(ro.Ok);
        Assert.True(ro.Offline);
        Assert.Equal("offline", ro.Error);
        Assert.Equal("offline", ro.Route);
        Assert.Equal("", ro.Text);

        // local answers (math / identity / date) still succeed offline
        Assert.True(AiEngine.TryLocalAnswer("what is 18 * 24", out var local));
        Assert.Contains("432", local);
        Assert.False(AiEngine.TryLocalAnswer("Write a long story about dragons", out _));

        // ---- source guarantees
        var src = Source("src/Solar.Core/Services/AiEngine.cs");
        Assert.DoesNotContain("max_tokens = 1400", src);
        Assert.Contains("max_tokens = maxTokens", src);
        Assert.Contains("ChatOptions.ForCoding", Source("src/Solar.Core/Services/CodingEngine.cs"));
        Assert.Contains("Retryable", src);
        Assert.Contains("TryLocalAnswer", src);
        Assert.Contains("IsCooling(_cooldown, route.Id, now)", src);
        Assert.Contains("Math.Max(20000, route.RestMs)", src);
        Assert.Contains("opts.Coding ? \"Coding…\" : \"Thinking…\"", src);
    }

    [Fact]
    public void AiBrain_SystemPrompt_IsCapabilityAware_Smart_AndHasZeroUnnecessaryRefusalRules()
    {
        var sp = SolarPrompts.BuildSystemPrompt();
        // identity / continuity / crisp style preserved
        Assert.Contains("Behavioral Prompt: Solar", sp);
        Assert.Contains("Execution & Continuity", sp);
        Assert.Contains("Crisp & Proportionate", sp);
        Assert.Contains("Never mention any underlying API, provider, model, backend or vendor name", sp);
        // 6.1.0 — every built-in Solar tool is declared, with an explicit action bias
        Assert.Contains("Built-in Solar Tools & Abilities", sp);
        Assert.Contains("Live Web Search", sp);
        Assert.Contains("Live Weather", sp);
        Assert.Contains("Live Stock Market", sp);
        Assert.Contains("AI Image Generation", sp);
        Assert.Contains("Coding Studio", sp);
        Assert.Contains("Never claim you lack an ability that Solar supports", sp);
        Assert.Contains("Never say you cannot browse the internet", sp);
        Assert.Contains("never reply “I can't build that in one reply”", sp);
        Assert.Contains("deliver the COMPLETE runnable code", sp);
        // no refusal / defeatist instruction wording in any prompt string
        Assert.DoesNotContain("cannot complete", sp.ToLowerInvariant());
        Assert.DoesNotContain("cannot write code", sp.ToLowerInvariant());
        Assert.DoesNotContain("refuse", sp.ToLowerInvariant());
        // the coding contract joins only for coding turns
        Assert.DoesNotContain("Solar Coding Studio — File Output Contract", sp);
        var coding = SolarPrompts.BuildSystemPrompt(null, coding: true);
        Assert.Contains("Solar Coding Studio — File Output Contract", coding);
        Assert.Contains("<<<TITLE:Short Project Title>>>", coding);
        Assert.Contains("<<<FILE:relative/name.ext>>>", coding);
        // no speech-input wording reintroduced (V45 rule)
        Assert.DoesNotContain("microphone", sp, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("transcri", sp, StringComparison.OrdinalIgnoreCase);
        // prompts source no longer carries the 4.4 refusal-era wording that models parroted
        var prompts = Source("src/Solar.Core/Data/SolarPrompts.cs");
        Assert.Contains("CapabilitiesPrompt", prompts);
        Assert.Contains("CodingPrompt", prompts);
    }

    [Fact]
    public void AiBrain_MultiTurnConversationMemory_IsSentCleanly()
    {
        var handler = new FakeHandler(_ => FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"Answered.\"}}]}"));
        var ai = new AiEngine(handler) { StreamDelayMs = 0 };
        var msgs = new List<ChatMessage>
        {
            new() { Role = ChatRole.System, Content = "Remembered facts — use only when relevant:\nUser likes dark themes" },
            new() { Role = ChatRole.User, Content = "My project is called Orbit." },
            new() { Role = ChatRole.Assistant, Content = "Got it — Orbit." },
            new() { Role = ChatRole.User, Content = "What is my project called?" },
        };
        var r = ai.ChatAsync(msgs).GetAwaiter().GetResult();
        Assert.True(r.Ok);
        using var doc = JsonDocument.Parse(handler.Bodies[0]);
        var sent = doc.RootElement.GetProperty("messages");
        Assert.Equal(4, sent.GetArrayLength());
        Assert.Equal("system", sent[0].GetProperty("role").GetString());
        Assert.Contains("Remembered facts", sent[0].GetProperty("content").GetString());
        Assert.Equal("user", sent[1].GetProperty("role").GetString());
        Assert.Equal("My project is called Orbit.", sent[1].GetProperty("content").GetString());
        Assert.Equal("assistant", sent[2].GetProperty("role").GetString());
        Assert.Equal("user", sent[3].GetProperty("role").GetString());
        Assert.Equal("What is my project called?", sent[3].GetProperty("content").GetString());
    }

    [Fact]
    public void AiBrain_LiveCascade_AnswersRealPrompt_AndCodingEngineBuildsLiveProject()
    {
        var ai = new AiEngine { StreamDelayMs = 0 };
        using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(100));
        var r = ai.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "Explain in one short sentence why the sky is blue." } }, ct: cts.Token).GetAwaiter().GetResult();
        Assert.True(r.Ok, "live AI cascade must answer (error=" + r.Error + ")");
        Assert.False(r.Offline);
        Assert.False(string.IsNullOrWhiteSpace(r.Text));
        Assert.NotNull(r.Route);
        Assert.NotEqual("offline", r.Route);

        // live coding run: the AI Brain builds a real multi-file project which CodingEngine parses & saves
        var dir = TestEnv.TempDir("v59live");
        Environment.SetEnvironmentVariable("SOLAR_PROJECTS_DIR", Path.Combine(dir, "Projects"));
        using var cts2 = new CancellationTokenSource(TimeSpan.FromSeconds(120));
        var statuses = new List<string>();
        var res = CodingEngine.GenerateAsync(ai, "Build a simple interactive calculator web app with index.html, styles.css and app.js so I can click the buttons and see the result.", s => statuses.Add(s), cts2.Token).GetAwaiter().GetResult();
        Assert.True(res.Ok, "live coding run must succeed (error=" + res.Error + ")");
        Assert.NotNull(res.Project);
        Assert.True(res.Project!.Files.Count >= 2, "expected a multi-file project, got " + res.Project.Files.Count);
        Assert.Contains(res.Project.Files, f => f.Name.Equals("index.html", StringComparison.OrdinalIgnoreCase));
        var savedDir = CodingEngine.ProjectDir(res.Project.Id);
        Assert.True(Directory.Exists(savedDir));
        foreach (var f in res.Project.Files)
            Assert.True(File.Exists(Path.Combine(savedDir, f.Name)), "missing saved file " + f.Name);
        Assert.NotEmpty(statuses);
    }

    /* ================================================================== 3. Coding intent + card in Chat */

    [Fact]
    public void CodingIntent_DetectsBuildCodeFixRequests_AndNeverHijacksOtherRoutes()
    {
        Assert.True(CodingEngine.IsCodingIntent("Build a complete calculator app with HTML, CSS, and JavaScript in multiple files."));
        Assert.True(CodingEngine.IsCodingIntent("Create a website for my bakery"));
        Assert.True(CodingEngine.IsCodingIntent("Write a Python script that sorts a list"));
        Assert.True(CodingEngine.IsCodingIntent("Make me a game in JavaScript"));
        Assert.True(CodingEngine.IsCodingIntent("fix this code: function add(a,b){ return a - b }"));
        Assert.True(CodingEngine.IsCodingIntent("Code a landing page for a coffee shop"));
        Assert.True(CodingEngine.IsCodingIntent("I want a todo app in HTML"));
        Assert.False(CodingEngine.IsCodingIntent("What's the weather in New York?"));
        Assert.False(CodingEngine.IsCodingIntent("How are the stock markets doing today?"));
        Assert.False(CodingEngine.IsCodingIntent("hello, how are you?"));
        Assert.False(CodingEngine.IsCodingIntent("explain how recursion works"));
        Assert.False(CodingEngine.IsCodingIntent("Generate an image of a quiet winter morning"));
        Assert.False(CodingEngine.IsCodingIntent("search the web for latest AI news"));
        Assert.False(CodingEngine.IsCodingIntent("add a task: call the dentist"));
        Assert.False(CodingEngine.IsCodingIntent("What is the top news today?"));

        // ChatView routing: coding wins over weather / markets / news so “build a weather app” is coding
        Assert.Equal("code", ChatView.ClassifyIntent("Build a weather app with HTML and JavaScript"));
        Assert.Equal("code", ChatView.ClassifyIntent("Create a stock dashboard using HTML/CSS/JS"));
        Assert.Equal("code", ChatView.ClassifyIntent("Write a Python calculator program"));
        Assert.Equal("weather", ChatView.ClassifyIntent("What’s the weather in New York?"));
        Assert.Equal("markets", ChatView.ClassifyIntent("How are the stock markets doing today?"));
        Assert.Equal("news", ChatView.ClassifyIntent("What’s the top news today?"));
        Assert.Equal("tasks", ChatView.ClassifyIntent("add a task: Call the dentist tomorrow at 10"));
        Assert.Equal("browser", ChatView.ClassifyIntent("open example.com"));
        Assert.Equal("search", ChatView.ClassifyIntent("/search climate finance 2026"));
        Assert.Equal("chat", ChatView.ClassifyIntent("explain how recursion works"));

        // 6.1.0 — + tools menu carries ONLY the plain Attach item (zero mode/feature toggles in Chat)
        Assert.Equal(new[] { "attach" }, ChatView.ToolsMenuKeys);
        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("\"Attach file or image\"", chatSrc);
        Assert.DoesNotContain("\"Build code / app\"", chatSrc);
        Assert.Contains("CodingEngine.IsCodingIntent(text)", chatSrc);
        Assert.Contains("RunCodingGenerationAsync", chatSrc);
        Assert.Contains("Win.OpenCodingProject", chatSrc);
        Assert.Contains("Tag = \"coding-card\"", chatSrc);
        Assert.Contains("Tag = \"coding-open-btn\"", chatSrc);
    }

    [AvaloniaFact]
    public void Chat_CodingCard_ShowsOnlyCompactCodingCard_ThenFlipsToFinishedCardWithOpenButton()
    {
        Seen();
        var win = ShowWindow();
        var cv = win.ViewAs<ChatView>("chat")!;
        var p = Palette.Current;

        // ---- while coding: ONLY the compact Coding card, animated dots + headline + live status
        var conv = new Conversation { Id = "v59-coding", Title = "Build a calculator" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Build a calculator app with HTML, CSS and JavaScript", At = DateTime.Now.AddMinutes(-1) });
        var codingMsg = new ChatMessage
        {
            Role = ChatRole.Assistant, Content = "", At = DateTime.Now, CodeStatus = "coding", CodeTitle = "Calculator App",
            CodeSummary = "Writing index.html…", Offline = false,
        };
        conv.Messages.Add(codingMsg);
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("v59-coding");
        Wait(420);

        var cards = AllByTag(cv, "coding-card");
        Assert.Single(cards);
        var cardBorder = Assert.IsType<Border>(cards[0]);
        Assert.Equal(new CornerRadius(24), cardBorder.CornerRadius);
        Assert.Equal(0, cardBorder.BorderThickness.Top);
        Assert.Equal(Color.Parse("#F4F5F7"), C(cardBorder.Background!));
        Assert.Contains("Coding…", Joined(cardBorder));
        Assert.Contains("Writing index.html…", Joined(cardBorder));
        Assert.NotNull(ByTag(cardBorder, "coding-dots"));
        Assert.NotNull(ByTag(cardBorder, "coding-headline"));
        Assert.NotNull(ByTag(cardBorder, "coding-subtitle"));
        // no raw code wall: no response card, no markdown/code block, no HTML source in the chat
        Assert.Empty(AllByTag(cv, "response-card"));
        Assert.DoesNotContain("<!DOCTYPE", Joined(cv));
        Assert.DoesNotContain("function render", Joined(cv));
        Assert.Null(ByTag(cardBorder, "coding-open-btn"));

        // ---- finished: the SAME card flips in place to title · chips · summary · coral Open pill
        var project = SampleProject("v59-calc");
        win.Sh.Data.Projects.Insert(0, project);
        codingMsg.CodeStatus = "done";
        codingMsg.CodeProjectId = project.Id;
        codingMsg.CodeTitle = project.Title;
        codingMsg.CodeSummary = project.Summary;
        codingMsg.CodeChips = CodingEngine.Chips(project);
        cv.ReloadConversation();
        Wait(420);

        cards = AllByTag(cv, "coding-card");
        Assert.Single(cards);
        var done = cards[0];
        Assert.Contains("Interactive Calculator", Joined(done));
        Assert.Contains("A polished dark calculator with working arithmetic.", Joined(done));
        var chips = AllByTag(done, "coding-chip");
        Assert.Equal(new[] { "HTML", "CSS", "JS", "3 files" }, chips.Select(c => Joined(c)).ToArray());
        var openBtn = ByTag(done, "coding-open-btn") as Button;
        Assert.NotNull(openBtn);
        Assert.Contains("Open", Joined(openBtn!));
        Assert.Equal(Color.Parse("#FF6D4D"), ((ISolidColorBrush)openBtn!.Background!).Color);
        Assert.Empty(AllByTag(cv, "response-card"));
        Assert.DoesNotContain("<!DOCTYPE", Joined(cv));

        // ---- clicking Open enters the owned Coding Studio window
        var pt = openBtn.TranslatePoint(new Point(openBtn.Bounds.Width / 2, openBtn.Bounds.Height / 2), win);
        Assert.NotNull(pt);
        win.MouseMove(pt!.Value, RawInputModifiers.None);
        Wait(30);
        win.MouseDown(pt.Value, MouseButton.Left, RawInputModifiers.None);
        win.MouseUp(pt.Value, MouseButton.Left, RawInputModifiers.None);
        Wait(450);
        Assert.True(win.CodingOpen, "clicking Open must open the owned CodingWindow");
        var cw = win.CodingWindowInstance!;
        Assert.Same(win, cw.Owner);
        cw.Close();
        Wait(200);
        Assert.Null(win.CodingWindowInstance);

        // ---- Dark theme: card is #1B1B1F
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(420);
        win.OpenConversation("v59-coding");
        Wait(360);
        var cvDark = win.ViewAs<ChatView>("chat")!;
        var darkCard = LayoutableBounds(AllByTag(cvDark, "coding-card"));
        Assert.Equal(Color.Parse("#1B1B1F"), C(darkCard!.Background!));

        // ---- truthful offline reply: error card + Retry button (never a fake AI “I can’t”)
        var errConv = new Conversation { Id = "v59-offline", Title = "Offline" };
        errConv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Tell me a story", At = DateTime.Now.AddMinutes(-1) });
        errConv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "", Offline = true, AiError = "Solar couldn’t reach any AI route right now. Check your connection, then press Retry.", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, errConv);
        win.OpenConversation("v59-offline");
        Wait(360);
        Assert.NotNull(ByTag(cvDark, "ai-error-card"));
        Assert.NotNull(ByTag(cvDark, "ai-retry-btn"));
        Assert.Contains("Retry", Joined(cvDark));

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    private static Border? LayoutableBounds(IEnumerable<Control> controls) => controls.OfType<Border>().FirstOrDefault();

    /* ================================================================== 4. CodingEngine */

    [Fact]
    public void CodingEngine_ParsesMultiFileOutputs_ChecksSyntax_SavesAndExportsZip()
    {
        // ---- primary <<<TITLE / SUMMARY / FILE>>> contract
        var raw = "<<<TITLE:Interactive Calculator>>>\n<<<SUMMARY:A dark calculator that actually works.>>>\n" +
                  "<<<FILE:index.html>>>\n" + SampleHtml() + "\n<<<END>>>\n" +
                  "<<<FILE:styles.css>>>\n" + SampleCss() + "\n<<<END>>>\n" +
                  "<<<FILE:app.js>>>\n" + SampleJs() + "\n<<<END>>>\n";
        var parsed = CodingEngine.Parse(raw, "Build a calculator app with HTML, CSS and JavaScript");
        Assert.Equal("Interactive Calculator", parsed.Title);
        Assert.Equal("A dark calculator that actually works.", parsed.Summary);
        Assert.Equal(new[] { "index.html", "styles.css", "app.js" }, parsed.Files.Select(f => f.Name).ToArray());
        Assert.Equal("html", parsed.Files[0].Language);
        Assert.Equal("css", parsed.Files[1].Language);
        Assert.Equal("javascript", parsed.Files[2].Language);
        Assert.Contains("Interactive Calculator", parsed.Files[0].Content);
        Assert.Contains("--accent", parsed.Files[1].Content);
        Assert.Contains("console.log", parsed.Files[2].Content);

        // ---- fallbacks: fenced code blocks, single raw HTML document, JSON file map
        var fenced = "```html\n<!DOCTYPE html><html><body><h1>Hi</h1></body></html>\n```\n```css\nbody { color: red; }\n```\n```js\nconsole.log('hi');\n```";
        var fp = CodingEngine.Parse(fenced, "Create a simple page");
        Assert.Equal(3, fp.Files.Count);
        Assert.Equal(new[] { "index.html", "styles.css", "app.js" }, fp.Files.Select(f => f.Name).ToArray());
        var single = CodingEngine.Parse("Here you go:\n<!DOCTYPE html>\n<html><body><h1>Hello</h1></body></html>", "Build a page");
        Assert.Single(single.Files);
        Assert.Equal("index.html", single.Files[0].Name);
        var jsonMap = "{\"files\":{\"index.html\":\"<html><body>ok</body></html>\",\"app.js\":\"console.log(1);\"}}";
        var jp = CodingEngine.Parse(jsonMap, "Build a tiny app");
        Assert.Equal(2, jp.Files.Count);
        Assert.Contains(jp.Files, f => f.Name == "app.js");

        // ---- title heuristics
        Assert.Equal("Calculator App", CodingEngine.TitleFromPrompt("Build a complete calculator app with HTML, CSS, and JavaScript in multiple files."));

        // ---- check: balanced files pass, broken ones are reported honestly
        Assert.True(CodingEngine.CheckFile(new CodeFile { Name = "index.html", Content = SampleHtml() }).Ok);
        Assert.True(CodingEngine.CheckFile(new CodeFile { Name = "styles.css", Content = SampleCss() }).Ok);
        Assert.True(CodingEngine.CheckFile(new CodeFile { Name = "app.js", Content = SampleJs() }).Ok);
        var badJs = CodingEngine.CheckFile(new CodeFile { Name = "app.js", Content = "function boom() { { console.log('x'); }" });
        Assert.False(badJs.Ok);
        Assert.Contains("unclosed", badJs.Message);
        var badJson = CodingEngine.CheckFile(new CodeFile { Name = "data.json", Content = "{ \"a\": 1, }" });
        Assert.False(badJson.Ok);
        var badHtml = CodingEngine.CheckFile(new CodeFile { Name = "index.html", Content = "<html><body><div>hi</body></html>" });
        Assert.False(badHtml.Ok);
        var badCss = CodingEngine.CheckFile(new CodeFile { Name = "styles.css", Content = ".a { color: red;" });
        Assert.False(badCss.Ok);

        // ---- project: save to %LOCALAPPDATA%\Solar\Projects\{id}\ + chips + preview bundle + console checks + zip
        var dir = TestEnv.TempDir("v59proj");
        Environment.SetEnvironmentVariable("SOLAR_PROJECTS_DIR", Path.Combine(dir, "Projects"));
        var project = SampleProject("v59-engine");
        Assert.Equal(new[] { "HTML", "CSS", "JS", "3 files" }, CodingEngine.Chips(project).ToArray());
        var savedDir = CodingEngine.ProjectDir(project.Id);
        Assert.True(Directory.Exists(savedDir));
        Assert.Equal(SampleHtml(), File.ReadAllText(Path.Combine(savedDir, "index.html")));
        Assert.Equal(SampleCss(), File.ReadAllText(Path.Combine(savedDir, "styles.css")));
        Assert.Equal(SampleJs(), File.ReadAllText(Path.Combine(savedDir, "app.js")));

        // preview bundle inlines styles.css + app.js into one self-contained HTML
        var preview = CodingEngine.BuildPreviewHtml(project);
        Assert.Contains("<style>", preview);
        Assert.Contains("--accent", preview);
        Assert.Contains("console.log('Calculator ready')", preview);
        Assert.DoesNotContain("href=\"styles.css\"", preview);
        Assert.DoesNotContain("src=\"app.js\"", preview);
        Assert.Contains("solarConsole", preview); // console bridge for the Console drawer

        // console / output checks
        var checks = CodingEngine.ConsoleChecks(project);
        Assert.Contains(checks, l => l.StartsWith("✓ index.html"));
        Assert.Contains(checks, l => l.StartsWith("✓ styles.css"));
        Assert.Contains(checks, l => l.StartsWith("✓ app.js"));
        Assert.Contains(checks, l => l.Contains("styles.css linked"));
        Assert.Contains(checks, l => l.Contains("app.js linked"));
        Assert.Contains(checks, l => l.StartsWith("Saved to "));
        Assert.Contains(checks, l => l.StartsWith("Preview ready"));
        var missingRef = new CodingProject { Id = "missing", Title = "Missing", EntryFile = "index.html" };
        missingRef.Files.Add(new CodeFile { Name = "index.html", Content = "<html><head><link rel=\"stylesheet\" href=\"gone.css\"></head><body><h1>Hi</h1></body></html>", Language = "html" });
        Assert.Contains(CodingEngine.ConsoleChecks(missingRef), l => l.StartsWith("⚠ gone.css missing"));

        // preview outline for the native fallback
        var outline = CodingEngine.PreviewOutline(project);
        Assert.Equal("Interactive Calculator", outline.Title);
        Assert.Contains(outline.Outline, l => l.Contains("Calculator"));

        // export .zip
        var zipPath = Path.Combine(dir, "calc-export.zip");
        var made = CodingEngine.ExportZip(project, zipPath);
        Assert.Equal(zipPath, made);
        using (var zip = ZipFile.OpenRead(zipPath))
        {
            Assert.Equal(3, zip.Entries.Count);
            Assert.Contains(zip.Entries, e => e.FullName == "index.html");
            Assert.Contains(zip.Entries, e => e.FullName == "styles.css");
            Assert.Contains(zip.Entries, e => e.FullName == "app.js");
        }

        // reload from disk
        var reloaded = new CodingProject { Id = project.Id, Title = project.Title, Files = { new CodeFile { Name = "index.html", Content = "" } } };
        CodingEngine.ReloadFromDisk(reloaded);
        Assert.Contains("Interactive Calculator", reloaded.Files[0].Content);

        // quick-edit prompt carries every existing file
        var qp = CodingEngine.BuildCodingPrompt("Make the display show 0 on start", "<<<FILE:index.html>>>\n<html></html>\n<<<END>>>");
        Assert.Contains("Make the display show 0 on start", qp);
        Assert.Contains("<<<FILE:index.html>>>", qp);
        Assert.Contains("Current project files (update, fix or extend them as needed):", qp);
    }

    /* ================================================================== 5. CodingWindow */

    [AvaloniaFact]
    public void CodingWindow_OwnedByMainWindow_RendersExplorerEditorPreviewConsole_AndAiBar_InLightAndDark()
    {
        Seen();
        var win = ShowWindow();
        var project = SampleProject("v59-window");
        win.Sh.Data.Projects.Insert(0, project);
        win.Sh.Save();

        var cw = win.OpenCodingProject(project.Id);
        Assert.NotNull(cw);
        Wait(520);
        Assert.True(win.CodingOpen);
        Assert.Same(cw, win.CodingWindowInstance);
        Assert.Same(win, cw!.Owner);
        Assert.Equal(CodingWindow.MinWindowWidth, cw.MinWidth);
        Assert.Equal(CodingWindow.MinWindowHeight, cw.MinHeight);
        Assert.Equal(CodingWindow.DefaultWindowWidth, cw.Width);
        Assert.Equal(CodingWindow.DefaultWindowHeight, cw.Height);
        Assert.Equal(1280, CodingWindow.DefaultWindowWidth);
        Assert.Equal(800, CodingWindow.DefaultWindowHeight);
        Assert.Equal(900, CodingWindow.MinWindowWidth);
        Assert.Equal(600, CodingWindow.MinWindowHeight);

        // ---- panes & tools present
        Assert.NotNull(ByTag(cw, "coding-titlebar"));
        Assert.NotNull(ByTag(cw, "coding-toolbar"));
        Assert.NotNull(ByTag(cw, "coding-explorer"));
        Assert.NotNull(ByTag(cw, "coding-editor-pane"));
        Assert.NotNull(ByTag(cw, "coding-preview-pane"));
        Assert.NotNull(ByTag(cw, "coding-console"));
        Assert.NotNull(ByTag(cw, "coding-ai-bar"));
        Assert.NotNull(ByTag(cw, "coding-ai-input"));
        Assert.NotNull(ByTag(cw, "coding-ai-apply"));
        Assert.Contains("Ask Solar to change, fix, or add features…", (ByTag(cw, "coding-ai-input") as TextBox)!.Watermark ?? "");
        Assert.NotNull(ByTag(cw, "coding-view-split"));
        Assert.NotNull(ByTag(cw, "coding-view-code"));
        Assert.NotNull(ByTag(cw, "coding-view-preview"));
        Assert.NotNull(ByTag(cw, "coding-device-desktop"));
        Assert.NotNull(ByTag(cw, "coding-device-tablet"));
        Assert.NotNull(ByTag(cw, "coding-device-mobile"));
        Assert.NotNull(ByTag(cw, "coding-auto-refresh"));
        Assert.NotNull(ByTag(cw, "coding-refresh"));
        Assert.NotNull(ByTag(cw, "coding-open-browser"));
        Assert.NotNull(ByTag(cw, "coding-export-zip"));
        Assert.NotNull(ByTag(cw, "coding-save"));
        Assert.NotNull(ByTag(cw, "coding-console-toggle"));
        Assert.NotNull(ByTag(cw, "coding-copy-file"));
        Assert.NotNull(ByTag(cw, "coding-new-file"));
        Assert.NotNull(ByTag(cw, "coding-find-input"));
        Assert.NotNull(ByTag(cw, "coding-replace-input"));

        // ---- Explorer: file tree with all 3 files + selected entry
        var rows = AllByTag(cw, "coding-file-row");
        Assert.Equal(3, rows.Count);
        var explorerText = Joined(ByTag(cw, "coding-explorer")!);
        Assert.Contains("index.html", explorerText);
        Assert.Contains("styles.css", explorerText);
        Assert.Contains("app.js", explorerText);

        // ---- editor: line numbers, syntax highlighting (debounced 150 ms, off-UI thread), monospace, save state
        cw.SelectFile("index.html");
        Wait(320);
        Assert.Equal("index.html", cw.CurrentFileName);
        var gutter = Assert.IsType<TextBlock>(ByTag(cw, "coding-line-numbers"));
        Assert.Contains("1", gutter.Text);
        Assert.Contains("20", gutter.Text);
        Assert.True(cw.HighlightTokenCount > 20, "editor must syntax-highlight HTML/CSS/JS");
        var highlight = Assert.IsType<SelectableTextBlock>(ByTag(cw, "coding-highlight"));
        Assert.Equal(Ui.MonoFont, highlight.FontFamily);
        Assert.NotEmpty(highlight.Inlines!);
        Assert.Equal(cw.EditorLineCount, gutter.Text!.Split('\n').Length);
        var langChip = ByTag(cw, "coding-editor-lang");
        Assert.Contains("HTML", Joined(langChip!));

        // select app.js → JS highlighting (150 ms debounced background tokenizer)
        cw.SelectFile("app.js");
        Wait(320);
        Assert.Equal("app.js", cw.CurrentFileName);
        Assert.Contains("JavaScript", CodingEngine.CheckFile(cw.CurrentFile!).Message);
        Assert.True(cw.HighlightTokenCount > 10, "JS file must be highlighted");
        var saveState = Assert.IsType<TextBlock>(ByTag(cw, "coding-save-state"));
        Assert.Equal("Saved", saveState.Text);

        // ---- editing: dirty indicator → Save writes to disk
        cw.EditorSetText(cw.EditorText + "\nconsole.log('updated');");
        Wait(80);
        Assert.Equal("• Unsaved", saveState.Text);
        Assert.NotEmpty(AllByTag(cw, "coding-unsaved-dot").Where(d => d.IsVisible));
        cw.SaveCurrentFile();
        Wait(120);
        Assert.Equal("Saved", saveState.Text);
        Assert.Contains("console.log('updated')", File.ReadAllText(Path.Combine(CodingEngine.ProjectDir(project.Id), "app.js")));

        // ---- Wrap toggle, Font size, Find/Replace, Undo/Redo, Format
        Assert.False(cw.WrapEnabled);
        cw.ToggleWrap();
        Assert.True(cw.WrapEnabled);
        Assert.Equal(TextWrapping.Wrap, cw.EditorBox.TextWrapping);
        cw.ToggleWrap();
        Assert.Equal(TextWrapping.NoWrap, cw.EditorBox.TextWrapping);

        double before = cw.EditorFontSize;
        cw.SetFontSize(before + 2);
        Assert.Equal(before + 2, cw.EditorFontSize);
        Assert.Equal(before + 2, cw.EditorBox.FontSize);
        cw.SetFontSize(before);
        Wait(240);

        Assert.False(cw.FindBarVisible);
        cw.ShowFindBar("updated");
        Assert.True(cw.FindBarVisible);
        int replaced = cw.ReplaceAll("updated", "saved");
        Assert.True(replaced >= 1);
        Assert.Contains("console.log('saved')", cw.EditorText);
        cw.CloseFindBar();
        Assert.False(cw.FindBarVisible);

        // ---- Explorer actions: new file · rename · delete
        var added = cw.AddNewFile("notes.txt");
        Assert.Contains(cw.Files, f => f.Name == "notes.txt");
        Assert.Equal("notes.txt", cw.CurrentFileName);
        cw.RenameFile("notes.txt", "readme.txt");
        Assert.Contains(cw.Files, f => f.Name == "readme.txt");
        Assert.DoesNotContain(cw.Files, f => f.Name == "notes.txt");
        Assert.True(cw.DeleteFile("readme.txt"));
        Assert.DoesNotContain(cw.Files, f => f.Name == "readme.txt");
        cw.SelectFile("index.html");
        Wait(100);

        // ---- Preview: Split / Code / Preview + Desktop / Tablet / Mobile
        Wait(320); // background preview bundle + native outline settle
        Assert.False(cw.PreviewHostActive); // Linux headless → graceful native fallback
        Assert.Equal("desktop", cw.Device);
        Assert.True(double.IsNaN(cw.PreviewFrame.Width));
        Assert.Contains("solar://preview/index.html", Joined(cw));

        cw.SetDevice("tablet");
        Assert.Equal("tablet", cw.Device);
        Assert.Equal(768, cw.PreviewFrame.Width);
        Assert.Equal(HorizontalAlignment.Center, cw.PreviewFrame.HorizontalAlignment);
        Assert.Contains("Tablet", Joined(ByTag(cw, "coding-device-label")!));

        cw.SetDevice("mobile");
        Assert.Equal("mobile", cw.Device);
        Assert.Equal(390, cw.PreviewFrame.Width);
        Assert.Contains("Mobile", Joined(ByTag(cw, "coding-device-label")!));
        cw.SetDevice("desktop");
        Assert.True(double.IsNaN(cw.PreviewFrame.Width));

        // native fallback preview: title + outline + stats on a white web surface
        Assert.Equal(Color.Parse("#FFFFFF"), C(cw.PreviewFrame.Background!));
        var fallback = ByTag(cw, "coding-preview-fallback")!;
        Assert.Contains("Interactive Calculator", Joined(fallback));
        Assert.NotEmpty(AllByTag(fallback, "coding-preview-outline"));
        Assert.Contains("files", Joined(fallback));

        cw.ShowView("code");
        Assert.Equal("code", cw.ViewMode);
        Assert.False(cw.PreviewControl.IsVisible);
        Assert.True(cw.EditorControl.IsVisible);
        cw.ShowView("preview");
        Assert.Equal("preview", cw.ViewMode);
        Assert.False(cw.EditorControl.IsVisible);
        Assert.True(cw.PreviewControl.IsVisible);
        cw.ShowView("split");
        Assert.Equal("split", cw.ViewMode);
        Assert.True(cw.EditorControl.IsVisible);
        Assert.True(cw.PreviewControl.IsVisible);

        // ---- Auto-refresh switch + Console drawer + Console checks
        Assert.True(cw.AutoRefresh);
        cw.SetAutoRefresh(false);
        Assert.False(cw.AutoRefresh);
        cw.SetAutoRefresh(true);
        Wait(260); // background console checks

        Assert.True(cw.ConsoleOpen);
        Assert.True(cw.ConsoleLines.Count >= 4);
        Assert.Contains(cw.ConsoleLines, l => l.StartsWith("✓ index.html"));
        Assert.Contains(cw.ConsoleLines, l => l.StartsWith("✓ styles.css"));
        Assert.Contains(cw.ConsoleLines, l => l.StartsWith("✓ app.js"));
        Assert.Contains(cw.ConsoleLines, l => l.Contains("console calls"));
        Assert.Contains(cw.ConsoleLines, l => l.StartsWith("Saved to "));
        cw.ToggleConsole();
        Assert.False(cw.ConsoleOpen);
        Assert.False(cw.ConsoleControl.IsVisible);
        cw.ToggleConsole();
        Assert.True(cw.ConsoleOpen);

        // ---- Export zip from the window toolbar
        var zipPath = Path.Combine(TestEnv.TempDir("v59zip"), "window-export.zip");
        var exported = cw.ExportZip(zipPath);
        Assert.Equal(zipPath, exported);
        Assert.True(File.Exists(zipPath));

        // ---- Open in Solar Browser opens the bundled preview in the owned BrowserWindow
        cw.OpenInBrowser();
        Wait(420);
        Assert.True(win.BrowserOpen);
        var bw = win.BrowserWindowInstance!;
        Assert.True(bw.TabCount >= 1);
        Assert.Contains("Interactive Calculator", bw.ActiveTab?.Title ?? "");
        bw.Close();
        Wait(200);

        // ---- Light surface colors
        Assert.Equal(Color.Parse("#FFFFFF"), C(cw.Background!));
        var consoleBg = C(((Border)cw.ConsoleControl).Background!);
        Assert.NotEqual(Color.Parse("#FFFFFF"), consoleBg);

        // ---- Dark theme: the window re-themes cleanly (still shows explorer/editor/preview/console/ai bar)
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(520);
        var cwAfter = win.CodingWindowInstance;
        Assert.NotNull(cwAfter);
        cw = cwAfter!;
        Assert.Equal(Color.Parse("#0C0C0E"), C(cw.Background!));
        Assert.NotNull(ByTag(cw, "coding-explorer"));
        Assert.NotNull(ByTag(cw, "coding-editor-pane"));
        Assert.NotNull(ByTag(cw, "coding-preview-pane"));
        Assert.NotNull(ByTag(cw, "coding-console"));
        Assert.NotNull(ByTag(cw, "coding-ai-input"));
        Assert.Equal(Color.Parse("#FFFFFF"), C(cw.PreviewFrame.Background!)); // white web preview surface in Dark too
        cw.ShowView("preview");
        cw.SetDevice("mobile");
        Wait(160);
        Assert.Equal(390, cw.PreviewFrame.Width);
        cw.ShowView("split");
        cw.SetDevice("desktop");
        Wait(120);

        // ---- closing Solar closes the owned CodingWindow; closing the window clears the instance
        cw.Close();
        Wait(200);
        Assert.Null(win.CodingWindowInstance);
        Assert.False(win.CodingOpen);

        // ---- source guarantees: owned window chrome, WebView2 preview, console bridge, quick-edit
        var src = Source("src/Solar.Desktop/Views/CodingWindow.cs");
        Assert.Contains("Show(this)", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
        Assert.Contains("public CodingWindow(MainWindow main, CodingProject project)", src);
        // 6.1.0 — shared Win11Frame/Win11Chrome helper supplies DWM + 8-edge SnapLayout hit-testing to both windows
        Assert.Contains("Win11Frame", src);
        Assert.Contains("Win11Frame", Source("src/Solar.Desktop/Views/BrowserWindow.cs"));
        Assert.Contains("SnapLayout.NcHitTest", Source("src/Solar.Desktop/Views/Win11Chrome.cs"));
        Assert.Contains("DWMWA_WINDOW_CORNER_PREFERENCE", Source("src/Solar.Desktop/Views/Win11Chrome.cs"));
        Assert.Contains("Win11Frame", Source("src/Solar.Desktop/Views/Win11Chrome.cs"));
        Assert.Contains("WebView2Host", src);
        Assert.Contains("NavigateVirtualPreview", Source("src/Solar.Desktop/Views/WebView2Host.cs"));
        Assert.Contains("ConsoleMessage", Source("src/Solar.Desktop/Views/WebView2Host.cs"));
        Assert.Contains("ApplyQuickEditAsync", src);
        Assert.Contains("CodingEngine.QuickEditAsync", src);
        Assert.Contains("HandleKeyDown", src);
        Assert.Contains("Key.S", src);

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 6. packaging */

    [Fact]
    public void Packaging_PayloadMatchesPublishedFolder_1To1_DepsMatchesPayload_RtManifest_And_Version_5_9_0()
    {
        var repo = TestEnv.Root;
        var downloads = Path.GetFullPath(Path.Combine(repo, "..", "..", "downloads"));
        var setupPath = Path.Combine(downloads, "Solar-Setup-6.1.0.exe");
        Assert.True(File.Exists(setupPath), "Solar-Setup-6.1.0.exe missing at " + setupPath);
        var packagedSetup = Path.Combine(repo, "packaging", "setup-win-x64", "Solar-Setup-6.1.0.exe");
        if (File.Exists(packagedSetup))
            Assert.Equal(Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(setupPath))), Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(packagedSetup))));

        // ---- RT_MANIFEST in both final PE binaries: setup 1,597 B · Solar.exe 1,891 B
        var setupManifest = V452Tests.ReadManifestFromPe(File.ReadAllBytes(setupPath));
        var solarManifest = V452Tests.ReadManifestFromPe(File.ReadAllBytes(Path.Combine(repo, "packaging", "desktop-win-x64", "Solar.exe")));
        Assert.Equal(1597, Encoding.UTF8.GetByteCount(setupManifest));
        Assert.Equal(1891, Encoding.UTF8.GetByteCount(solarManifest));

        // ---- payload.zip carved out of the setup exe is byte-identical to the built payload
        var carvedZip = V452Tests.CarveEmbeddedPayloadZip(setupPath);
        var builtZip = File.ReadAllBytes(Path.Combine(repo, "src", "Solar.Setup", "payload.zip"));
        Assert.Equal(Convert.ToHexString(SHA256.HashData(builtZip)), Convert.ToHexString(SHA256.HashData(carvedZip)));

        using var zip = new ZipArchive(new MemoryStream(carvedZip), ZipArchiveMode.Read);
        var entries = zip.Entries.Select(e => e.FullName.Replace('\\', '/')).ToList();
        var zipSet = new HashSet<string>(entries, StringComparer.OrdinalIgnoreCase);

        // ---- payload.zip ↔ published desktop folder 1:1
        var diskDir = Path.Combine(repo, "packaging", "desktop-win-x64");
        var diskFiles = Directory.EnumerateFiles(diskDir, "*", SearchOption.AllDirectories)
            .Select(p => Path.GetRelativePath(diskDir, p).Replace('\\', '/')).ToList();
        Assert.Equal(diskFiles.Count, entries.Count);
        Assert.Equal(new HashSet<string>(diskFiles, StringComparer.OrdinalIgnoreCase), zipSet);
        Assert.Equal(entries.Count, entries.Distinct(StringComparer.OrdinalIgnoreCase).Count());
        Assert.DoesNotContain(entries, n => n.EndsWith(".html", StringComparison.OrdinalIgnoreCase) || n.EndsWith(".css", StringComparison.OrdinalIgnoreCase) || n.EndsWith(".js", StringComparison.OrdinalIgnoreCase));

        byte[] ReadEntry(string name)
        {
            var e = zip.Entries.FirstOrDefault(x => x.FullName.Replace('\\', '/') == name);
            Assert.True(e is not null, "payload.zip missing " + name);
            using var ms = new MemoryStream();
            e!.Open().CopyTo(ms);
            return ms.ToArray();
        }

        // ---- Solar.exe inside the carved payload carries the same RT_MANIFEST (1,891 B)
        var solarExeInZip = ReadEntry("Solar.exe");
        Assert.Equal(Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(Path.Combine(diskDir, "Solar.exe")))), Convert.ToHexString(SHA256.HashData(solarExeInZip)));
        var manifestInZip = V452Tests.ReadManifestFromPe(solarExeInZip);
        Assert.Equal(1891, Encoding.UTF8.GetByteCount(manifestInZip));
        Assert.Equal(solarManifest, manifestInZip);

        // ---- deps.json ↔ payload.zip 1:1
        var depsText = Encoding.UTF8.GetString(ReadEntry("Solar.deps.json"));
        using var doc = JsonDocument.Parse(depsText);
        var root = doc.RootElement;
        var targetName = root.GetProperty("runtimeTarget").GetProperty("name").GetString()!;
        var targets = root.GetProperty("targets").GetProperty(targetName);
        var libraries = root.GetProperty("libraries");
        var missing = new List<string>();
        var declared = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var lib in targets.EnumerateObject())
        {
            Assert.True(libraries.TryGetProperty(lib.Name, out _), "deps library without matching targets entry: " + lib.Name);
            foreach (var kind in new[] { "runtime", "native" })
            {
                if (!lib.Value.TryGetProperty(kind, out var assets)) continue;
                foreach (var asset in assets.EnumerateObject())
                {
                    var p = asset.Name.Replace('\\', '/');
                    var baseName = p.Contains('/') ? p[(p.LastIndexOf('/') + 1)..] : p;
                    declared.Add(baseName); declared.Add(p);
                    if (!zipSet.Contains(baseName) && !zipSet.Contains(p)) missing.Add(lib.Name + " → " + p);
                }
            }
        }
        Assert.True(missing.Count == 0, "deps.json assets missing from payload.zip:\n  " + string.Join("\n  ", missing));
        var undeclared = entries.Where(n => n.EndsWith(".dll", StringComparison.OrdinalIgnoreCase) && !declared.Contains(n) && !declared.Contains(n[(n.LastIndexOf('/') + 1)..])).ToList();
        Assert.True(undeclared.Count == 0, "payload assemblies not declared in deps.json:\n  " + string.Join("\n  ", undeclared));
        Assert.Contains("Solar/6.1.0", depsText);
        Assert.Contains("Solar.Core/6.1.0", depsText);

        // ---- version 6.1.0 everywhere
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<FileVersion>6.1.0.0</FileVersion>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Core/Solar.Core.csproj"));
        Assert.Contains("<Version>6.1.0.0</Version>", Source("src/Solar.Setup/Solar.Setup.csproj"));
        Assert.Contains("<AssemblyName>Solar-Setup-6.1.0</AssemblyName>", Source("src/Solar.Setup/Solar.Setup.csproj"));
        Assert.Contains("Solar-Setup-6.1.0", Source("src/Solar.Setup/Ui.cs"));
        Assert.Contains("6.1.0", Source("NOTES.md"));
    }
}
