using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>
/// Chat History panel — lives inside Settings (4.1.0): view every saved conversation and message,
/// rename chats, edit or delete individual messages, delete whole chats, and save/export a chat or
/// all chats as Markdown, JSON or TXT to the Documents folder. Nothing leaves this PC.
/// </summary>
public sealed class HistoryPanel : StackPanel
{
    private readonly SettingsView _host;
    private MainWindow Win => _host.Win;
    private Shell Sh => _host.Sh;

    private readonly TextBox _search;
    private readonly StackPanel _list = new() { Orientation = Orientation.Vertical, Spacing = 10 };
    private readonly TextBlock _count;
    private readonly TextBlock _status;
    private string _selectedId = "";

    public string? SelectedId => _selectedId.Length > 0 ? _selectedId : null;
    public string LastExportPath { get; private set; } = "";
    /// <summary>4.6.0 — true while the subtle shimmer skeleton rows are showing before the chat list paints.</summary>
    public bool ShowingSkeleton { get; private set; }

    public HistoryPanel(SettingsView host)
    {
        _host = host;
        Orientation = Orientation.Vertical;
        Spacing = 12;
        var p = Palette.Current;

        _count = Ui.T("", 12.5, p.Sub, wrap: false);
        _status = Ui.T("", 11.5, p.Blue, wrap: true);
        _status.IsVisible = false;

        _search = Ui.Input("Search chats and messages");
        _search.TextChanged += (_, _) => Render();
        // 4.6.0 — the search field spans the full page width (no fixed-width field in the corner).
        var searchShell = Ui.InputShell(Ui.Row(8, Ui.Icon("i-search", 15, p.Sub), _search), 17, 12, 3, p.Fill, p.Fill);
        searchShell.HorizontalAlignment = HorizontalAlignment.Stretch;
        Children.Add(searchShell);

        // Save all chats — Markdown / JSON / TXT
        var exportRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, VerticalAlignment = VerticalAlignment.Center };
        exportRow.Children.Add(Ui.Btn("Markdown", () => ExportAll("md"), icon: "i-download", bg: p.Fill, fg: p.Text, padX: 11, padY: 7, radius: 15, size: 11.5, iconSize: 14));
        exportRow.Children.Add(Ui.Btn("JSON", () => ExportAll("json"), icon: "i-download", bg: p.Fill, fg: p.Text, padX: 11, padY: 7, radius: 15, size: 11.5, iconSize: 14));
        exportRow.Children.Add(Ui.Btn("TXT", () => ExportAll("txt"), icon: "i-download", bg: p.Fill, fg: p.Text, padX: 11, padY: 7, radius: 15, size: 11.5, iconSize: 14));
        var saveAllRow = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        saveAllRow.Children.Add(Ui.Col(2,
            Ui.T("Save all chats", 13.5, p.Text, FontWeight.SemiBold, wrap: true),
            Ui.T("Export every saved conversation as Markdown, JSON or TXT to your Documents folder.", 11.5, p.Sub, wrap: true)));
        Grid.SetColumn(exportRow, 1);
        saveAllRow.Children.Add(exportRow);
        Children.Add(new Border { Background = p.Surface, CornerRadius = new CornerRadius(20), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(16, 12), Child = saveAllRow });

        Children.Add(_status);
        Children.Add(_count);
        Children.Add(_list);

        // 4.6.0 — subtle shimmer rows during the brief load/refresh of the chat history.
        if (Sh.Data.Conversations.Count > 0) ShowSkeletonThenRender(); else Render();
    }

    /// <summary>4.6.0 — 4 shimmer placeholder rows shown for ~180 ms before the real chat list paints.</summary>
    private void ShowSkeletonThenRender()
    {
        var p = Palette.Current;
        ShowingSkeleton = true;
        _list.Children.Clear();
        for (int i = 0; i < 4; i++)
        {
            var row = new ShimmerBorder { Height = 58, CornerRadius = new CornerRadius(18), Background = p.Fill, BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Tag = "history-row-skeleton" };
            SolarAnimations.Shimmer(row, p.Fill, p.Fill2, 0.55, 1.0);
            _list.Children.Add(row);
        }
        Avalonia.Threading.DispatcherTimer.RunOnce(() => { try { ShowingSkeleton = false; Render(); } catch (Exception) { } }, TimeSpan.FromMilliseconds(180));
    }

    /* ------------------------------------------------------------------ public actions (UI + tests) */

    public bool Select(string chatId)
    {
        var c = ChatHistoryService.Find(Sh.Data.Conversations, chatId);
        if (c is null) return false;
        _selectedId = chatId;
        Render();
        return true;
    }

    public bool Rename(string chatId, string title)
    {
        var c = ChatHistoryService.Find(Sh.Data.Conversations, chatId);
        if (c is null || !ChatHistoryService.RenameConversation(c, title)) return false;
        Sh.Save();
        Win.RefreshSidebarOnly();
        Render();
        return true;
    }

    public bool EditMessage(string chatId, string messageId, string content)
    {
        var c = ChatHistoryService.Find(Sh.Data.Conversations, chatId);
        if (c is null || !ChatHistoryService.EditMessage(c, messageId, content)) return false;
        Sh.Save();
        Render();
        return true;
    }

    public bool DeleteMessage(string chatId, string messageId)
    {
        var c = ChatHistoryService.Find(Sh.Data.Conversations, chatId);
        if (c is null || !ChatHistoryService.DeleteMessage(c, messageId)) return false;
        Sh.Save();
        Render();
        return true;
    }

    public bool DeleteConversation(string chatId)
    {
        if (!ChatHistoryService.DeleteConversation(Sh.Data.Conversations, chatId)) return false;
        if (Sh.Data.ActiveChatId == chatId) Sh.Data.ActiveChatId = null;
        if (_selectedId == chatId) _selectedId = "";
        Sh.Save();
        Win.RefreshSidebarOnly();
        Render();
        return true;
    }

    public string ExportConversation(string chatId, string format, string? dir = null)
    {
        var c = ChatHistoryService.Find(Sh.Data.Conversations, chatId);
        if (c is null) { ShowStatus("That chat is no longer available.", error: true); return ""; }
        try
        {
            var path = ChatHistoryService.Export(c, format, dir ?? AppPaths.Documents);
            LastExportPath = path;
            ShowStatus("Saved to " + path);
            return path;
        }
        catch (Exception ex)
        {
            // 4.5.0 bug fix — a locked/unwritable Documents folder no longer throws out of the button.
            ShowStatus("Could not save this chat: " + ex.Message, error: true);
            return "";
        }
    }

    public string ExportAll(string format, string? dir = null)
    {
        if (Sh.Data.Conversations.Count == 0) { ShowStatus("No chats to save yet.", error: true); return ""; }
        try
        {
            var path = ChatHistoryService.ExportAll(Sh.Data.Conversations, format, dir ?? AppPaths.Documents);
            LastExportPath = path;
            ShowStatus($"Saved {Sh.Data.Conversations.Count} chats to {path}");
            return path;
        }
        catch (Exception ex)
        {
            ShowStatus("Could not save your chats: " + ex.Message, error: true);
            return "";
        }
    }

    private void ShowStatus(string text, bool error = false)
    {
        _status.Text = text;
        _status.Foreground = error ? Palette.Current.CoralText : Palette.Current.Blue;
        _status.IsVisible = true;
    }

    /// <summary>4.5.0 — the last status message (tests / diagnostics).</summary>
    public string LastStatus => _status.Text ?? "";

    /* ------------------------------------------------------------------ rendering */

    private void Render()
    {
        ShowingSkeleton = false;
        var p = Palette.Current;
        _list.Children.Clear();
        var q = (_search.Text ?? "").Trim();
        IEnumerable<Conversation> chats = Sh.Data.Conversations.OrderByDescending(c => c.Pinned).ThenByDescending(c => c.UpdatedAt);
        if (q.Length > 0)
            chats = chats.Where(c => (c.Title ?? "").Contains(q, StringComparison.OrdinalIgnoreCase) || c.Messages.Any(m => (m.Content ?? "").Contains(q, StringComparison.OrdinalIgnoreCase)));
        var list = chats.ToList();
        int totalMessages = Sh.Data.Conversations.Sum(c => c.Messages.Count);
        _count.Text = Sh.Data.Conversations.Count == 0
            ? "No saved chats yet"
            : $"{Sh.Data.Conversations.Count} {(Sh.Data.Conversations.Count == 1 ? "chat" : "chats")} · {totalMessages} {(totalMessages == 1 ? "message" : "messages")} saved on this PC";

        if (Sh.Data.Conversations.Count == 0)
        {
            var empty = Ui.T("No saved chats yet. Start a conversation in Chat and it will appear here — ready to edit, delete or save.", 12.5, p.Faint);
            empty.Margin = new Thickness(4, 8);
            _list.Children.Add(empty);
            return;
        }
        if (list.Count == 0)
        {
            var none = Ui.T("No chats match your search.", 12.5, p.Faint);
            none.Margin = new Thickness(4, 8);
            _list.Children.Add(none);
            return;
        }
        bool selectedVisible = list.Any(c => c.Id == _selectedId);
        if (!selectedVisible) _selectedId = list[0].Id;

        int index = 0;
        foreach (var chat in list)
        {
            var card = BuildChatCard(chat);
            _list.Children.Add(card);
            SolarAnimations.FadeRise(card, Math.Min(180, index * 30), 8, 240);
            index++;
        }
    }

    private Control BuildChatCard(Conversation chat)
    {
        var p = Palette.Current;
        bool selected = chat.Id == _selectedId;
        var col = Ui.Col(8);

        var head = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        var ic = new Border { Width = 34, Height = 34, CornerRadius = new CornerRadius(12), Background = p.CoralSoft, Child = Ui.Icon("i-chat", 17, p.CoralText), VerticalAlignment = VerticalAlignment.Center };
        head.Children.Add(ic);
        var texts = Ui.Col(2,
            Ui.T(string.IsNullOrWhiteSpace(chat.Title) ? "New chat" : chat.Title, 13.5, p.Text, FontWeight.SemiBold, wrap: true),
            Ui.T($"{chat.Messages.Count} {(chat.Messages.Count == 1 ? "message" : "messages")} · updated {TextUtil.TimeAgo(chat.UpdatedAt)}", 11, p.Faint, wrap: false));
        texts.Margin = new Thickness(11, 0, 8, 0);
        texts.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(texts, 1); head.Children.Add(texts);

        var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 2, VerticalAlignment = VerticalAlignment.Center };
        var id = chat.Id;
        actions.Children.Add(Ui.IconBtn("i-pen", () => Win.PromptModal("Rename chat", chat.Title, name => Rename(id, name)), 30, "Rename chat", p.Transparent, p.Sub, 15));
        actions.Children.Add(Ui.IconBtn("i-trash", () => Win.ConfirmModal("Delete this chat?", $"“{chat.Title}” and its {chat.Messages.Count} messages will be removed from this PC.", "Delete", () => DeleteConversation(id)), 30, "Delete chat", p.Transparent, p.Sub, 15));
        Grid.SetColumn(actions, 2); head.Children.Add(actions);

        var headHost = new Border
        {
            Background = selected ? p.Fill : p.Transparent, CornerRadius = new CornerRadius(14), Padding = new Thickness(6),
            Child = head, Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand),
        };
        headHost.PointerPressed += (_, e) =>
        {
            if (e.Source is Visual v && v.FindAncestorOfType<Button>() is not null) return;
            _selectedId = selected ? "" : id;
            Render();
        };
        col.Children.Add(headHost);

        if (selected)
        {
            col.Children.Add(Ui.Divider(0.7));

            // per-chat save row: Markdown · JSON · TXT
            var saveRow = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
            var saveLabel = Ui.Row(6, Ui.Icon("i-download", 14, p.Sub), Ui.T($"Save this chat ({chat.Messages.Count} messages)", 11.5, p.Sub, FontWeight.Medium, wrap: false));
            saveLabel.VerticalAlignment = VerticalAlignment.Center;
            saveRow.Children.Add(saveLabel);
            var fmtRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 5 };
            fmtRow.Children.Add(Ui.Btn("Markdown", () => ExportConversation(id, "md"), bg: p.Fill, fg: p.Text, padX: 10, padY: 5, radius: 13, size: 11, icon: null));
            fmtRow.Children.Add(Ui.Btn("JSON", () => ExportConversation(id, "json"), bg: p.Fill, fg: p.Text, padX: 10, padY: 5, radius: 13, size: 11));
            fmtRow.Children.Add(Ui.Btn("TXT", () => ExportConversation(id, "txt"), bg: p.Fill, fg: p.Text, padX: 10, padY: 5, radius: 13, size: 11));
            Grid.SetColumn(fmtRow, 1); saveRow.Children.Add(fmtRow);
            col.Children.Add(saveRow);

            if (chat.Messages.Count == 0)
            {
                col.Children.Add(Ui.T("This chat has no messages.", 12, p.Faint));
            }
            else
            {
                foreach (var msg in chat.Messages)
                    col.Children.Add(BuildMessageRow(chat, msg));
            }
        }
        return new Border
        {
            Background = selected ? p.Surface : p.Card, CornerRadius = new CornerRadius(20), BorderBrush = p.Transparent,
            BorderThickness = new Thickness(0), Padding = new Thickness(14, 12), Child = col,
        };
    }

    private Control BuildMessageRow(Conversation chat, ChatMessage msg)
    {
        var p = Palette.Current;
        var chatId = chat.Id;
        var msgId = msg.Id;
        var row = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        var isUser = msg.Role == ChatRole.User;
        var roleLabel = Ui.T(ChatHistoryService.RoleLabel(msg.Role), 11, isUser ? p.CoralText : p.Text, FontWeight.SemiBold, wrap: false);
        var timeLabel = Ui.T(msg.At.ToString("MMM d, h:mm tt"), 10.5, p.Faint, wrap: false);
        var content = new TextBlock
        {
            Text = string.IsNullOrEmpty(msg.Content) ? "(empty)" : msg.Content, FontSize = 12.5, FontFamily = Ui.BodyFont,
            Foreground = p.Text, TextWrapping = TextWrapping.Wrap, LineHeight = 18.5, MaxLines = 6, TextTrimming = TextTrimming.CharacterEllipsis,
        };
        var texts = Ui.Col(3, Ui.Row(6, roleLabel, timeLabel), content);
        texts.Margin = new Thickness(0, 0, 8, 0);
        Grid.SetColumn(texts, 0);
        row.Children.Add(texts);

        var btns = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 2, VerticalAlignment = VerticalAlignment.Top };
        btns.Children.Add(Ui.IconBtn("i-pen", () => Win.PromptModal("Edit message", msg.Content, value => EditMessage(chatId, msgId, value)), 28, "Edit message", p.Fill, p.Sub, 14));
        btns.Children.Add(Ui.IconBtn("i-trash", () => Win.ConfirmModal("Delete this message?", "This message will be removed from the chat on this PC.", "Delete", () => DeleteMessage(chatId, msgId)), 28, "Delete message", p.Fill, p.Sub, 14));
        Grid.SetColumn(btns, 1);
        row.Children.Add(btns);

        return new Border
        {
            Background = p.Fill, CornerRadius = new CornerRadius(14), Padding = new Thickness(11, 8), Child = row,
        };
    }
}
