// 43 wired Solar connectors (voice capture removed in 4.5.0).
using System.Collections.Generic;

namespace Solar.Core.Data;

public sealed record ConnectorDef(string Id, string Group, string Title, string Desc, bool Default);

public static class ConnectorsData
{
    public static readonly string[] Groups = {"Files & desktop", "Web & reader", "News & weather", "Voice & sound", "Notifications", "Privacy & security", "Chat & behavior", "Appearance & layout"};
    public static readonly ConnectorDef[] All = new ConnectorDef[]{
        new("files.open","Files & desktop","File inspection","Read and analyze files you choose or drop in Files & Vision",true),
        new("files.dropAnywhere","Files & desktop","Drop files anywhere","Dropping a file on any workspace opens it in Files & Vision",true),
        new("files.recent","Files & desktop","Recent files","Keep the names of recently inspected files on this PC",true),
        new("files.palette","Files & desktop","Image color palette","Show dominant colors and aspect ratio for images",true),
        new("files.visionCloud","Files & desktop","Cloud image vision","Describe attached photos with a vision model; off keeps everything local",true),
        new("files.exif","Files & desktop","Photo details","Read camera, lens, and capture date from photo metadata",true),
        new("files.zip","Files & desktop","Archive listings","List the entries inside .zip archives",true),
        new("clipboard.copy","Files & desktop","Clipboard copy","Copy messages, code, tables, and generated images in one click",true),
        new("browser.pageReader","Web & reader","Page reader","Open links and read pages in the background reader",true),
        new("browser.confirm","Web & reader","Ask before reading pages","Show an Allow once / Deny card before any page is fetched",true),
        new("browser.autoDismiss","Web & reader","Auto-dismiss overlays","Strip cookie banners, popups, and promo blocks from pages",true),
        new("browser.external","Web & reader","Open links in browser","Send links to your default browser when you choose Open in browser",true),
        new("reader.sources","Web & reader","Sources panel","Show the Sources list beside headlines, articles, and answers",true),
        new("reader.clean","Web & reader","Clean reading view","Extract just the article text; off shows the page text as-is",true),
        new("news.live","News & weather","Live news feeds","Fetch fresh headlines from public feeds when News or Chat opens",true),
        new("news.cache","News & weather","Offline news cache","Keep the last fetched headlines so News still reads without a connection",true),
        new("news.summaries","News & weather","Headline summaries","Show the short summary under each headline",true),
        new("weather.live","News & weather","Live weather","Fetch live conditions, hourly detail, and forecast for your place",true),
        new("weather.air","News & weather","Air quality","Show US AQI, PM2.5, PM10, and today’s UV index",true),
        new("voice.readAloud","Voice & sound","Read aloud","Allow the Read aloud button on replies (English)",true),
        new("voice.neural","Voice & sound","Natural neural voice","Use the natural English read-aloud voice; off falls back to the system voice",true),
        new("voice.autoSpeak","Voice & sound","Read replies aloud automatically","Off by default — press Read aloud on any message instead",false),
        new("sound.tasks","Voice & sound","Task sounds","Soft cues for buttons and tasks — off by default",false),
        new("sound.alerts","Voice & sound","Completion chime","A soft chime when a reply finishes",false),
        new("notifications.enabled","Notifications","Notifications","System notifications while Solar is in the background",true),
        new("notifications.replyAlerts","Notifications","Reply finished alerts","Notify when a reply completes while Solar is hidden",true),
        new("notifications.anonGeneric","Notifications","Anonymous reminder","Keep notification text generic while anonymous mode is on",true),
        new("appLock.enabled","Privacy & security","App lock","Ask for your 4-digit PIN when Solar opens or returns",false),
        new("appLock.lockOnResume","Privacy & security","Lock on return","Lock again after Solar sits in the background for a minute",true),
        new("saveHistory","Privacy & security","Save chat history","Store chats on this PC — turning off starts temporary chats",true),
        new("memory.enabled","Privacy & security","Memory","Remember your details and earlier conversations on this PC",true),
        new("memory.autoLearn","Privacy & security","Remember from chats","Save a short scrubbed summary after each chat",true),
        new("memory.scrubSecrets","Chat & behavior","Scrub secrets","Hide passwords, keys, card numbers, and IDs before anything is saved",true),
        new("chat.enterToSend","Chat & behavior","Enter to send","Enter sends the message; Shift+Enter adds a new line",true),
        new("chat.markdownTables","Chat & behavior","Markdown tables","Render pipe tables in replies as tables",true),
        new("chat.autoScroll","Chat & behavior","Auto-scroll","Follow new messages while a reply streams in",true),
        new("chat.showSources","Chat & behavior","Sources pill","Show the compact Sources pill with site icons under grounded replies",true),
        new("chat.toolTime","Chat & behavior","Current time","Tell Solar today’s date and time when it helps",true),
        new("ui.compact","Appearance & layout","Compact mode","Tighter spacing and rows across every workspace",false),
        new("ui.fog","Appearance & layout","Foggy headers","Translucent blurred headers and composer fade over scrolling content",true),
        new("ui.inspector","Appearance & layout","Details panel","Show the contextual right-hand inspector",true),
        new("ui.greetingRotation","Appearance & layout","Rotating greetings","Rotate the greeting while the empty chat sits idle",true),
        new("ui.animations","Appearance & layout","Visual effects & animation","Typing indicator, pose motion, and spring transitions",true),
    };
}
