// Solar for iOS 1.0.0 — genuine Solar icon pack renderer (Iconify Solar vectors, 24×24 viewBox).
// Linear icons stroke at 1.5/24 of the size; bold icons fill. Icons are drawn from the generated
// SolarIconData command streams (tool: tools/gen_icons.py).
import SwiftUI
import SolarCore

public enum SolarIcons {
    // Header + navigation
    public static let menu = "k-menu_2_linear"
    public static let penRound = "k-pen_new_round_linear"
    public static let pen = "k-pen_linear"
    public static let plus = "k-add_linear"
    public static let close = "k-close_linear"
    public static let check = "k-check_linear"
    public static let arrowUp = "k-arrow_up_linear"
    public static let arrowLeft = "k-arrow_left_linear"
    public static let chevronDown = "k-alt_arrow_down_linear"
    public static let stop = "k-stop_linear"
    public static let microphone = "k-microphone_linear"
    public static let microphoneOff = "k-microphone_off_linear"
    public static let copy = "k-copy_linear"
    public static let refresh = "k-refresh_linear"
    public static let volumeLoud = "k-volume_loud_linear"
    public static let soundwave = "k-soundwave_linear"
    public static let pin = "k-pin_linear"
    public static let trash = "k-trash_bin_trash_linear"
    public static let trashMinimal = "k-trash_bin_minimalistic_linear"
    public static let paperclip = "k-paperclip_linear"
    public static let camera = "k-camera_linear"
    public static let gallery = "k-gallery_linear"
    public static let magnifier = "k-magnifier_linear"
    public static let magnifierBold = "k-magnifier_bold"
    public static let globe = "k-globe_linear"
    public static let bookmark = "k-bookmark_linear"
    public static let bookmarkBold = "k-bookmark_bold"
    public static let archive = "k-archive_linear"
    public static let settings = "k-settings_linear"
    public static let settingsBold = "k-settings_bold"
    public static let info = "k-info_circle_linear"
    public static let shield = "k-shield_check_linear"
    public static let shieldLock = "k-shield_lock_linear"
    public static let lock = "k-lock_linear"
    public static let lockPassword = "k-lock_password_linear"
    public static let lockKeyhole = "k-lock_keyhole_linear"
    public static let history = "k-history_linear"
    public static let notes = "k-notes_linear"
    public static let chat = "k-chat_round_linear"
    public static let chatDots = "k-chat_round_dots_linear"
    public static let chatPlus = "k-chat_round_plus_linear"
    public static let devices = "k-devices_linear"
    public static let phone = "k-phone_linear"
    public static let download = "k-download_linear"
    public static let upload = "k-upload_linear"
    public static let folder = "k-folder_linear"
    public static let database = "k-database_linear"
    public static let help = "k-help_linear"
    public static let hand = "k-hand_linear"
    public static let plug = "k-plug_linear"
    public static let bell = "k-bell_linear"
    public static let wand = "k-magic_wand_3_linear"
    public static let wandBold = "k-magic_wand_3_bold"
    public static let palette = "k-palette_linear"
    public static let bolt = "k-bolt_linear"
    public static let sun = "k-sun_linear"
    public static let moon = "k-moon_linear"
    public static let calendar = "k-calendar_linear"
    public static let clock = "k-clock_circle_linear"
    public static let eye = "k-eye_linear"
    public static let filter = "k-filter_linear"
    public static let reply = "k-reply_linear"
    public static let share = "k-share_linear"
    public static let code = "k-code_linear"
    public static let document = "k-document_text_linear"
    public static let link = "k-link_linear"
    public static let letter = "k-letter_linear"
    public static let user = "k-user_linear"
    public static let ghost = "k-ghost_linear"
    public static let keyboard = "k-keyboard_linear"
    public static let calculator = "k-calculator_linear"
    public static let chart = "k-chart_2_linear"
    public static let chartBold = "k-chart_2_bold"
    public static let bag = "k-bag_linear"
    public static let wallet = "k-wallet_linear"
    public static let widget = "k-widget_linear"
    public static let slider = "k-slider_minimalistic_horizontal_linear"
    public static let tuning = "k-tuning_2_linear"
    public static let tree = "k-folder_linear"
    public static let play = "k-play_linear"
    public static let like = "k-like_linear"
    public static let dislike = "k-dislike_linear"
    public static let selected = "k-text_selection_linear"
    public static let logout = "k-logout_linear"

    // Tab bar (bold active · linear inactive)
    public static let tabChat = "k-tab_chat_linear"
    public static let tabChatBold = "k-tab_chat_bold"
    public static let tabNews = "k-tab_news_linear"
    public static let tabNewsBold = "k-tab_news_bold"
    public static let tabIdeas = "k-tab_ideas_linear"
    public static let tabIdeasBold = "k-tab_ideas_bold"
    public static let tabTasks = "k-tab_tasks_linear"
    public static let tabTasksBold = "k-tab_tasks_bold"
}

/// SwiftUI Shape drawing a Solar icon command stream from SolarIconData.
public struct SolarIconShape: Shape {
    public let name: String

    public init(_ name: String) {
        self.name = name
    }

    public func path(in rect: CGRect) -> Path {
        var path = Path()
        guard let stream = SolarIconData.icons[name], stream.count >= 3 else { return path }
        let side = min(rect.width, rect.height)
        let s = side / 24.0
        let ox = rect.minX + (rect.width - side) / 2
        let oy = rect.minY + (rect.height - side) / 2

        func pt(_ x: Double, _ y: Double) -> CGPoint {
            CGPoint(x: ox + CGFloat(x) * s, y: oy + CGFloat(y) * s)
        }

        var i = 0
        var start = CGPoint.zero
        while i < stream.count {
            let cmd = stream[i]
            i += 1
            switch cmd {
            case 0: // move
                guard i + 1 < stream.count else { i = stream.count; break }
                let p = pt(stream[i], stream[i + 1]); i += 2
                path.move(to: p)
                start = p
            case 1: // line
                guard i + 1 < stream.count else { i = stream.count; break }
                let p = pt(stream[i], stream[i + 1]); i += 2
                path.addLine(to: p)
            case 2: // cubic
                guard i + 5 < stream.count else { i = stream.count; break }
                let c1 = pt(stream[i], stream[i + 1])
                let c2 = pt(stream[i + 2], stream[i + 3])
                let p = pt(stream[i + 4], stream[i + 5]); i += 6
                path.addCurve(to: p, control1: c1, control2: c2)
            case 3: // close
                path.closeSubpath()
            default:
                i = stream.count
            }
        }
        return path
    }
}

/// One Solar icon. Bold variants fill by default; linear variants stroke with rounded caps.
public struct SolarIcon: View {
    public let name: String
    public var size: CGFloat
    public var tint: Color
    public var filled: Bool?

    public init(_ name: String, size: CGFloat = 24, tint: Color = .primary, filled: Bool? = nil) {
        self.name = name
        self.size = size
        self.tint = tint
        self.filled = filled
    }

    public var body: some View {
        let isFilled = filled ?? name.contains("_bold")
        Group {
            if isFilled {
                SolarIconShape(name)
                    .fill(tint)
            } else {
                SolarIconShape(name)
                    .stroke(tint, style: StrokeStyle(lineWidth: max(1.0, size * 1.5 / 24.0), lineCap: .round, lineJoin: .round))
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}
